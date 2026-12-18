"""质量预测服务模块"""
import json
import hashlib
import uuid
from typing import Dict, List, Any, Optional
from datetime import datetime, timezone

from src.models.errors import ModelNotAvailableError
from src.models.prediction_model import (
    QUALITY_BANDS,
    QUALITY_BAND_LABELS,
    QualityPredictor,
)
from src.services.redis_store import redis_store

import logging

logger = logging.getLogger(__name__)

#: 模型输入中本次请求无法提供、缺省按训练分布中位数填充的特征。
#: 当这 4 个带区间参数全部合格但模型仍判 FAIL 时，用它解释偏差来源。
_OPAQUE_FEATURES = ("humidity", "vibration", "runtime_hours", "current", "power_consumption")


class QualityPredictorService:
    """质量预测服务，负责特征工程、模型推理和结果解析"""

    #: 真正进入模型的特征顺序 —— 与 QualityPredictor.FEATURE_NAMES 一致
    FEATURE_COLUMNS = [
        "temperature", "pressure", "speed", "vibration",
        "runtime_hours", "humidity", "current", "power_consumption",
    ]

    #: 原材料牌号（完整 token 匹配）。历史上与单字母等级码混在一个字典里，
    #: 再配合 `raw_material.upper()[:1]` 取首字母，导致所有塑料都变成 "P" → 编码恒为 0。
    MATERIAL_ENCODING = {
        "PET": 0, "PP": 1, "PVC": 2, "PE": 3, "ABS": 4,
        "PA": 5, "PC": 6, "PS": 7, "POM": 8, "TPU": 9,
    }
    #: 独立的单字母等级码命名空间，避免与塑料牌号键冲突
    GRADE_ENCODING = {"A": 0, "B": 1, "C": 2, "D": 3, "E": 4}
    #: 未知原材料的哨兵值（与已知牌号区分开）
    UNKNOWN_MATERIAL = -1

    def __init__(self, config: dict):
        """初始化质量预测服务

        Args:
            config: 配置字典
        """
        self.config = config
        self.model = QualityPredictor(
            config.get("model", {}).get("quality", {}).get("onnx_path")
        )
        self.model_version = config.get("model", {}).get("quality", {}).get("version", "1.0.0")

    @property
    def model_loaded(self) -> bool:
        return self.model.is_loaded

    # ---------- 缓存（复用全局 redis_store 单例，带显式超时） ----------

    def _cache_key(self, data_hash: str) -> str:
        """生成缓存键"""
        return f"quality_predict:{data_hash}"

    def _get_cache(self, key: str) -> Optional[Dict]:
        """从缓存获取数据"""
        raw = redis_store.get(key)
        if not raw:
            return None
        try:
            return json.loads(raw)
        except Exception as e:
            logger.debug("质量预测缓存解析失败: %s", e)
            return None

    def _set_cache(self, key: str, value: Dict, ttl: int = 300):
        """设置缓存"""
        redis_store.set_json(key, ttl, value)

    # ---------- 特征工程 ----------

    def engineer_features(
        self,
        temperature: float,
        speed: float,
        pressure: float,
        humidity: Optional[float] = None,
        vibration: Optional[float] = None,
        raw_material: Optional[str] = None,
    ) -> Dict[str, float]:
        """特征工程

        Args:
            temperature: 温度
            speed: 速度
            pressure: 压力
            humidity: 湿度
            vibration: 振动值
            raw_material: 原材料类型

        Returns:
            特征字典（只包含真正进入模型的特征 + 展示用的材料编码）
        """
        features: Dict[str, float] = {}

        features["temperature"] = float(temperature)
        features["pressure"] = float(pressure)
        features["speed"] = float(speed)
        # 模型输入缺省值（对应训练分布中位：运行时长 8h / 电流 12A / 功耗 300W）
        features["humidity"] = float(humidity) if humidity is not None else 50.0
        features["vibration"] = float(vibration) if vibration is not None else 0.5
        features["runtime_hours"] = 8.0
        features["current"] = 12.0
        features["power_consumption"] = 300.0

        # 材料编码（当前不在模型特征列表内，仅用于结果回显/排查）
        features["material_encoded"] = self._encode_material(raw_material)
        features["material_PET"] = 1.0 if self._token(raw_material) == "PET" else 0.0
        features["material_PP"] = 1.0 if self._token(raw_material) == "PP" else 0.0
        features["material_PVC"] = 1.0 if self._token(raw_material) == "PVC" else 0.0

        return features

    @staticmethod
    def _token(raw_material: Optional[str]) -> str:
        return (raw_material or "").strip().upper()

    def _encode_material(self, raw_material: Optional[str]) -> float:
        """原材料编码 —— 先按完整 token 匹配塑料牌号，再回退到单字母等级码。

        绝不使用 ``token[:1]``（那会让 PET/PP/PVC/PE/ABS 全部塌缩成 "P" → 0）。
        """
        token = self._token(raw_material)
        if not token:
            return 0.0
        if token in self.MATERIAL_ENCODING:
            return float(self.MATERIAL_ENCODING[token])
        if token in self.GRADE_ENCODING:
            return float(self.GRADE_ENCODING[token])
        if len(token) == 1:
            return float(self.GRADE_ENCODING.get(token, self.UNKNOWN_MATERIAL))
        return float(self.UNKNOWN_MATERIAL)

    # ---------- 因素分析（阈值来自模型唯一权威定义） ----------

    def analyze_factors(
        self, features: Dict[str, float], probability: float, prediction: Optional[str] = None
    ) -> List[Dict[str, Any]]:
        """分析影响预测的关键因素。

        判定区间直接读取 :data:`QUALITY_BANDS` —— 与模型训练标签完全一致，
        不再出现「模型判 FAIL，但报告『各项参数均在正常范围内』」的自相矛盾。

        Args:
            features: 特征字典
            probability: 合格概率
            prediction: 模型判定结果 PASS/FAIL（用于一致性守卫）

        Returns:
            因素列表
        """
        factors: List[Dict[str, Any]] = []

        for name, band in QUALITY_BANDS.items():
            raw_value = features.get(name)
            if raw_value is None:
                continue
            try:
                value = float(raw_value)
            except (TypeError, ValueError):
                continue

            low, high = band["low"], band["high"]
            label = QUALITY_BAND_LABELS.get(name, name)
            span = f"{low:g}~{high:g}"

            if value > high:
                # 以区间宽度为基准归一化偏离度，避免低区间参数被放大
                rel = (value - high) / (high - low if high > low else abs(high) or 1.0)
                factors.append({
                    "factor": name,
                    "value": value,
                    "impact": -round(min(0.35, 0.05 + 0.15 * rel), 3),
                    "description": f"{label}偏高（合格区间 {span}），可能导致产品变形或固化异常",
                })
            elif low > 0 and value < low:
                rel = (low - value) / (low - high if low > high else abs(low) or 1.0)
                factors.append({
                    "factor": name,
                    "value": value,
                    "impact": -round(min(0.35, 0.05 + 0.12 * rel), 3),
                    "description": f"{label}偏低（合格区间 {span}），可能固化不完全或成型不稳定",
                })

        verdict = prediction or ("PASS" if probability >= 0.5 else "FAIL")

        if not factors:
            if verdict == "FAIL":
                # 一致性守卫：带区间的 4 个参数都合格时绝不能报告 all_normal，
                # 否则会和 FAIL 判定直接矛盾。
                factors.append({
                    "factor": "model_residual",
                    "value": round(float(probability), 4),
                    "impact": -0.1,
                    "description": (
                        "温度/压力/速度/振动均在合格区间内，但模型仍判定为不合格："
                        f"偏差来自本次请求未提供的模型输入（{'、'.join(_OPAQUE_FEATURES)}，"
                        "缺省按训练分布中位数填充），建议核对设备实时遥测与实际运行时长/负载"
                    ),
                })
            else:
                factors.append({
                    "factor": "all_normal",
                    "value": 0.0,
                    "impact": 0.05,
                    "description": "各项参数均在正常范围内",
                })

        return factors[:5]

    # ---------- 预测 ----------

    def predict(
        self,
        work_order_id: int,
        product_name: str,
        device_code: str,
        temperature: float,
        speed: float,
        pressure: float,
        raw_material: Optional[str] = None,
        humidity: Optional[float] = None,
        vibration: Optional[float] = None,
    ) -> Dict[str, Any]:
        """质量预测推理

        Args:
            work_order_id: 工单ID
            product_name: 产品名称
            device_code: 设备编码
            temperature: 温度
            speed: 速度
            pressure: 压力
            raw_material: 原材料
            humidity: 湿度
            vibration: 振动值

        Returns:
            预测结果字典

        Raises:
            ModelNotAvailableError: 模型未加载时抛出（调用方转 503），
                绝不再返回编造的 probability=0.7 / PASS。
        """
        if not self.model_loaded:
            raise ModelNotAvailableError(
                QualityPredictor.MODEL_NAME, self.model.load_error or "模型未加载"
            )

        features = self.engineer_features(
            temperature, speed, pressure, humidity, vibration, raw_material
        )

        # 缓存键必须包含工单/设备维度：否则不同工单只要参数相同就会复用彼此的
        # prediction_id 与 timestamp。
        cache_payload = {
            "features": features,
            "work_order_id": work_order_id,
            "device_code": device_code,
            "product_name": product_name,
        }
        data_hash = hashlib.md5(
            json.dumps(cache_payload, sort_keys=True, default=str).encode()
        ).hexdigest()
        cache_key = self._cache_key(data_hash)

        cached = self._get_cache(cache_key)
        if cached:
            # 缓存只存概率/判定/因素等稳定字段；每次响应都重新生成 ID 与时间戳
            cached = dict(cached)
            cached["prediction_id"] = str(uuid.uuid4())
            cached["timestamp"] = datetime.now(timezone.utc)
            return cached

        proba = self.model.predict_proba(features)
        prob_pass = float(proba[1])
        confidence = float(max(proba))
        prediction = "PASS" if prob_pass >= 0.5 else "FAIL"

        result = {
            "prediction_id": str(uuid.uuid4()),
            "probability": round(prob_pass, 4),
            "prediction": prediction,
            "confidence": round(confidence, 4),
            "factors": self.analyze_factors(features, prob_pass, prediction),
            "model_version": self.model_version,
            "model_backend": self.model.backend,
            "timestamp": datetime.now(timezone.utc),
        }

        self._set_cache(cache_key, result)
        return result

    def batch_predict(self, requests: List[Dict]) -> List[Dict[str, Any]]:
        """批量预测

        Args:
            requests: 请求列表

        Returns:
            预测结果列表

        Raises:
            ModelNotAvailableError: 任一模型不可用时抛出
        """
        if not self.model_loaded:
            raise ModelNotAvailableError(
                QualityPredictor.MODEL_NAME, self.model.load_error or "模型未加载"
            )
        return [
            self.predict(
                work_order_id=req.get("work_order_id", 0),
                product_name=req.get("product_name", ""),
                device_code=req.get("device_code", ""),
                temperature=req.get("temperature", 80.0),
                speed=req.get("speed", 50.0),
                pressure=req.get("pressure", 10.0),
                raw_material=req.get("raw_material"),
                humidity=req.get("humidity"),
                vibration=req.get("vibration"),
            )
            for req in requests
        ]

    def get_model_info(self) -> Dict[str, Any]:
        """获取模型信息"""
        return {
            "model_name": "quality_predictor",
            "model_type": "binary_classification",
            "version": self.model_version,
            "features": list(self.FEATURE_COLUMNS),
            "quality_bands": {k: dict(v) for k, v in QUALITY_BANDS.items()},
            "status": "loaded" if self.model_loaded else "not_loaded",
            "backend": self.model.backend,
            "load_error": self.model.load_error,
        }