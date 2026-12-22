"""质量预测模型模块

注意：lightgbm / onnxruntime 采用**惰性导入**（只在真正训练/加载时 import），
保证 `import src.models` 不会因为缺少 ML 运行时而让整个服务无法启动。
"""
import os
import pickle
import logging
from typing import Dict, Optional

import numpy as np

from src.models.errors import ModelNotAvailableError

logger = logging.getLogger(__name__)


# ---------------------------------------------------------------------------
# 工艺参数合格区间 —— 全项目唯一权威来源（single source of truth）
#
#   * train_models.generate_quality_data() 用它生成训练标签
#   * QualityPredictorService.analyze_factors() 用它解释模型输出
#
# 历史上两处各自硬编码（模型 45-65°C，解释器 75-85°C），导致模型对标称参数
# 判 FAIL 的同时又报告"各项参数均在正常范围内"。现在统一从这里读取。
# ---------------------------------------------------------------------------
QUALITY_BANDS: Dict[str, Dict[str, float]] = {
    # 标称工艺窗口：与 API 示例/测试夹具（80/50/10）及前端模拟器默认工况对齐
    "temperature": {"low": 75.0, "high": 85.0},
    "pressure": {"low": 8.0, "high": 12.0},
    "speed": {"low": 40.0, "high": 60.0},
    "vibration": {"low": 0.0, "high": 0.8},
}

#: 每个 band 参数的中文标签与单位（用于生成可读的 factor 描述）
QUALITY_BAND_LABELS: Dict[str, str] = {
    "temperature": "温度(°C)",
    "pressure": "压力(MPa)",
    "speed": "速度",
    "vibration": "振动值(mm/s)",
}


class QualityPredictor:
    """产品质量预测器，使用 LightGBM 或 ONNX 模型进行二分类预测"""

    FEATURE_NAMES = [
        "temperature",
        "pressure",
        "speed",
        "vibration",
        "runtime_hours",
        "humidity",
        "current",
        "power_consumption",
    ]

    MODEL_NAME = "quality_predict"

    def __init__(self, onnx_path: Optional[str] = None):
        self.model = None
        self.onnx_session = None
        self.onnx_path = onnx_path
        self._is_onnx = False
        self.load_error: Optional[str] = None
        self._try_load(onnx_path)

    # ---------- 状态 ----------

    @property
    def is_loaded(self) -> bool:
        """是否有可用的真实模型。False 时任何 predict 都必须显式失败。"""
        return (self._is_onnx and self.onnx_session is not None) or self.model is not None

    @property
    def backend(self) -> str:
        """真实推理后端: onnx / pickle / none"""
        if self._is_onnx and self.onnx_session is not None:
            return "onnx"
        if self.model is not None:
            return "pickle"
        return "none"

    def _resolve_path(self, path: str) -> str:
        """相对路径基于 mes-ai-service 根目录解析，避免依赖进程工作目录"""
        if os.path.isabs(path):
            return path
        base = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
        return os.path.normpath(os.path.join(base, path))

    def _try_load(self, path: Optional[str]):
        if not path:
            self.load_error = "未配置模型路径 (model.quality.onnx_path)"
            logger.error("%s 模型不可用: %s", self.MODEL_NAME, self.load_error)
            return
        resolved = self._resolve_path(path)
        if os.path.exists(resolved):
            try:
                self._load_onnx(resolved)
                logger.info("ONNX 模型加载成功: %s", resolved)
                return
            except Exception as e:  # noqa: BLE001 - 记录完整异常，便于定位损坏模型
                self.load_error = f"ONNX 模型加载失败({resolved}): {e}"
                logger.exception("ONNX 模型加载失败: %s", resolved)
        else:
            logger.warning("ONNX 模型文件不存在: %s，尝试 Pickle", resolved)
        if os.environ.get("AI_ALLOW_PICKLE_MODEL", "").strip().lower() in ("1", "true", "yes", "on"):
            pkl_path = resolved.replace(".onnx", ".pkl")
            if os.path.exists(pkl_path):
                try:
                    with open(pkl_path, "rb") as f:
                        self.model = pickle.load(f)
                    logger.warning("已按 AI_ALLOW_PICKLE_MODEL 显式配置加载 Pickle 模型: %s", pkl_path)
                    return
                except Exception as e:  # noqa: BLE001 - 不再静默吞掉
                    self.load_error = f"Pickle 模型加载失败({pkl_path}): {e}"
                    logger.exception("Pickle 模型加载失败: %s", pkl_path)
        else:
            logger.warning(
                "ONNX 模型不可用，已禁用 Pickle 回退: %s（如需启用请显式设置 AI_ALLOW_PICKLE_MODEL=true）",
                resolved,
            )
        if not self.load_error:
            self.load_error = f"模型文件不存在: {resolved}"
        # 没有真实模型 —— 保持 is_loaded=False，predict 会显式抛 503，绝不伪造概率
        logger.error("%s 模型加载失败: %s（预测接口将返回 503，不会返回任何编造结果）",
                     self.MODEL_NAME, self.load_error)

    def _load_onnx(self, path: str):
        try:
            import onnxruntime as ort
        except ImportError as e:
            raise RuntimeError(f"onnxruntime 未安装: {e}") from e
        self.onnx_session = ort.InferenceSession(path)
        self._is_onnx = True

    # ---------- 训练 / 推理 ----------

    def train(self, X: np.ndarray, y: np.ndarray, **kwargs):
        """训练质量预测模型

        Args:
            X: 特征数据
            y: 标签数据
            **kwargs: LightGBM 训练参数
        """
        try:
            import lightgbm as lgb
        except ImportError as e:
            raise RuntimeError(f"lightgbm 未安装: {e}") from e
        dtrain = lgb.Dataset(X, label=y)
        params = {
            "objective": "binary",
            "metric": ["auc", "binary_logloss"],
            "boosting_type": "gbdt",
            "num_leaves": 31,
            "learning_rate": 0.05,
            "feature_fraction": 0.8,
            "bagging_fraction": 0.8,
            "bagging_freq": 5,
            "verbose": -1,
        }
        params.update(kwargs)
        self.model = lgb.train(
            params, dtrain, num_boost_round=100, valid_sets=[dtrain]
        )
        self._is_onnx = False

    def predict_proba(self, features: Dict[str, float]) -> np.ndarray:
        """预测产品合格的概率

        Args:
            features: 特征字典

        Returns:
            概率数组 [fail_probability, pass_probability]

        Raises:
            ModelNotAvailableError: 没有加载到任何真实模型时抛出，**绝不**返回编造概率。
        """
        if not self.is_loaded:
            raise ModelNotAvailableError(self.MODEL_NAME, self.load_error or "模型未加载")

        x = np.array(
            [features.get(name, 0.0) for name in self.FEATURE_NAMES],
            dtype=np.float32,
        ).reshape(1, -1)

        if self._is_onnx and self.onnx_session:
            input_name = self.onnx_session.get_inputs()[0].name
            outputs = self.onnx_session.run(None, {input_name: x})
            # 输出可能是 [label, probabilities] 或 [label, dict]，统一解析正类概率
            prob_out = outputs[-1]
            row = prob_out[0] if isinstance(prob_out, (list, tuple)) else prob_out
            if isinstance(row, dict):
                prob_pass = float(row.get(1, row.get("1", 0.5)))
            else:
                proba = np.asarray(row, dtype=float).reshape(-1)
                if proba.size > 1:
                    # onnxmltools 二分类：列顺序 [class0_prob, class1_prob]，class1=PASS
                    prob_pass = float(proba[1])
                elif proba.size == 1 and 0.0 <= float(proba[0]) <= 1.0 and float(proba[0]) not in (0.0, 1.0):
                    prob_pass = float(proba[0])
                else:
                    # 单个整数标签：按标签映射为概率
                    prob_pass = 1.0 if int(proba[0]) == 1 else 0.0
            prob_pass = min(1.0, max(0.0, prob_pass))
            prob_fail = 1.0 - prob_pass
            return np.array([prob_fail, prob_pass])

        # sklearn 分类器（LGBMClassifier）必须调用 predict_proba 得到概率；
        # 只有原生 Booster 的 predict 才直接返回正类概率，避免把 0/1 类别标签当概率。
        if hasattr(self.model, "predict_proba"):
            proba_row = self.model.predict_proba(x)[0]
            proba_arr = np.asarray(proba_row, dtype=float).reshape(-1)
            if proba_arr.size >= 2:
                return np.array([proba_arr[0], proba_arr[1]])
            prob_pass = float(proba_arr[0])
            return np.array([1.0 - prob_pass, prob_pass])

        proba = self.model.predict(x)[0]
        if isinstance(proba, np.ndarray) and len(proba) > 1:
            return proba
        prob_pass = float(proba)
        return np.array([1.0 - prob_pass, prob_pass])

    def predict(self, features: Dict[str, float]) -> str:
        """预测产品质量结果

        Args:
            features: 特征字典

        Returns:
            预测结果 "PASSED" 或 "FAILED"
        """
        proba = self.predict_proba(features)
        return "PASSED" if proba[1] >= 0.5 else "FAILED"