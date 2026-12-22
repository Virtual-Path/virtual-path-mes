"""产量预测模型模块

同 prediction_model：ML 运行时惰性导入；无模型时显式抛 ModelNotAvailableError，
不再返回编造的 1000.0 产量。
"""
import os
import pickle
import logging
from typing import Dict, List, Optional

import numpy as np

from src.models.errors import ModelNotAvailableError

logger = logging.getLogger(__name__)


class ProductionPredictor:
    """产量预测器，使用 XGBoost 或 ONNX 模型进行回归预测"""

    FEATURE_NAMES = [
        "avg_quantity_7d",
        "trend_slope",
        "oee_value",
        "planned_quantity",
        "order_count",
        "downtime_hours",
        "efficiency_ratio",
        "seasonality_factor",
    ]

    MODEL_NAME = "output_predict"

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
        return (self._is_onnx and self.onnx_session is not None) or self.model is not None

    @property
    def backend(self) -> str:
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
            self.load_error = "未配置模型路径 (model.production.onnx_path)"
            logger.error("%s 模型不可用: %s", self.MODEL_NAME, self.load_error)
            return
        resolved = self._resolve_path(path)
        if os.path.exists(resolved):
            try:
                self._load_onnx(resolved)
                logger.info("ONNX 模型加载成功: %s", resolved)
                return
            except Exception as e:  # noqa: BLE001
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
                except Exception as e:  # noqa: BLE001
                    self.load_error = f"Pickle 模型加载失败({pkl_path}): {e}"
                    logger.exception("Pickle 模型加载失败: %s", pkl_path)
        else:
            logger.warning(
                "ONNX 模型不可用，已禁用 Pickle 回退: %s（如需启用请显式设置 AI_ALLOW_PICKLE_MODEL=true）",
                resolved,
            )
        if not self.load_error:
            self.load_error = f"模型文件不存在: {resolved}"
        logger.error("%s 模型加载失败: %s（预测接口将返回 503，不会返回任何编造结果）",
                     self.MODEL_NAME, self.load_error)

    def _load_onnx(self, path: str):
        try:
            import onnxruntime as ort
        except ImportError as e:
            raise RuntimeError(f"onnxruntime 未安装: {e}") from e
        self.onnx_session = ort.InferenceSession(path)
        self._is_onnx = True

    def train(self, X: np.ndarray, y: np.ndarray, **kwargs):
        """训练产量预测模型

        Args:
            X: 特征数据
            y: 标签数据
            **kwargs: XGBoost 训练参数
        """
        try:
            import xgboost as xgb
        except ImportError as e:
            raise RuntimeError(f"xgboost 未安装: {e}") from e
        dtrain = xgb.DMatrix(X, label=y)
        params = {
            "objective": "reg:squarederror",
            "eval_metric": "rmse",
            "max_depth": 6,
            "learning_rate": 0.05,
            "subsample": 0.8,
            "colsample_bytree": 0.8,
        }
        params.update(kwargs)
        self.model = xgb.train(params, dtrain, num_boost_round=100)
        self._is_onnx = False

    def _require_model(self):
        if not self.is_loaded:
            raise ModelNotAvailableError(self.MODEL_NAME, self.load_error or "模型未加载")

    def predict(self, features: List[float]) -> tuple:
        """预测产量

        Args:
            features: 特征列表

        Returns:
            元组 (预测值, 下界, 上界)

        Raises:
            ModelNotAvailableError: 无可用模型时抛出，**绝不**返回编造的 1000.0。
        """
        self._require_model()
        x = np.array(features, dtype=np.float32).reshape(1, -1)

        if self._is_onnx and self.onnx_session:
            input_name = self.onnx_session.get_inputs()[0].name
            result = self.onnx_session.run(None, {input_name: x})
            pred_arr = np.asarray(result[0], dtype=float).reshape(-1)
            predicted = float(pred_arr[0]) if pred_arr.size else 0.0
            if len(result) > 1:
                unc_arr = np.asarray(result[1], dtype=float).reshape(-1)
                uncertainty = float(unc_arr[0]) if unc_arr.size else abs(predicted * 0.1)
            else:
                uncertainty = abs(predicted * 0.1)
        else:
            # sklearn XGBRegressor 接受 numpy 数组；只有原生 Booster 才需要 DMatrix
            try:
                import xgboost as xgb
                is_raw_booster = isinstance(self.model, xgb.Booster)
            except Exception:
                is_raw_booster = False
            if is_raw_booster:
                import xgboost as xgb
                predicted = float(np.asarray(self.model.predict(xgb.DMatrix(x))).reshape(-1)[0])
            else:
                predicted = float(np.asarray(self.model.predict(x)).reshape(-1)[0])
            uncertainty = abs(predicted * 0.1)

        return predicted, max(0.0, predicted - uncertainty), predicted + uncertainty

    def batch_predict(self, features_list: List[List[float]]) -> np.ndarray:
        """批量预测产量

        Args:
            features_list: 特征列表的列表

        Returns:
            预测结果数组
        """
        self._require_model()
        x = np.array(features_list, dtype=np.float32)
        if self._is_onnx and self.onnx_session:
            input_name = self.onnx_session.get_inputs()[0].name
            result = self.onnx_session.run(None, {input_name: x})[0]
            return np.asarray(result, dtype=float).reshape(-1)
        try:
            import xgboost as xgb
            is_raw_booster = isinstance(self.model, xgb.Booster)
        except Exception:
            is_raw_booster = False
        if is_raw_booster:
            import xgboost as xgb
            return np.asarray(self.model.predict(xgb.DMatrix(x)), dtype=float).reshape(-1)
        return np.asarray(self.model.predict(x), dtype=float).reshape(-1)