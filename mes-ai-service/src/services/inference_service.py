"""模型状态服务模块

只负责暴露**真实**的模型加载状态；不提供任何预测接口（质量/产量预测分别由
``QualityPredictorService`` 与 ``ProductionPredictor`` 承担），因此这里不再保留
无人调用的 ``predict_quality`` / ``predict_production`` / ``batch_predict_quality`` /
``trigger_retrain`` —— 尤其 ``trigger_retrain`` 原来只是把时间戳改成"现在"并返回
``{"status": "triggered"}``，属于凭空捏造的重训练成功。
"""
import logging
from datetime import datetime, timezone
from typing import Dict, Optional

from src.models.prediction_model import QUALITY_BANDS, QualityPredictor
from src.models.regression_model import ProductionPredictor

logger = logging.getLogger(__name__)


class InferenceService:
    """模型加载与状态汇总（只读）"""

    def __init__(self, config: dict):
        """初始化模型状态服务

        Args:
            config: 配置字典，包含 model 段
        """
        self.config = config
        model_cfg = (config or {}).get("model", {}) or {}
        quality_cfg = model_cfg.get("quality", {}) or {}
        production_cfg = model_cfg.get("production", {}) or {}
        self.quality_predictor = QualityPredictor(quality_cfg.get("onnx_path"))
        self.production_predictor = ProductionPredictor(production_cfg.get("onnx_path"))
        self._last_train_time: Optional[datetime] = None

    # ---------- 状态 ----------

    def get_quality_model_status(self) -> Dict:
        """获取质量模型状态（backend 反映真实推理后端）"""
        p = self.quality_predictor
        return {
            "loaded": p.is_loaded,
            "backend": p.backend,
            "type": f"{p.backend}_binary_classification" if p.is_loaded else "binary_classification",
            "features": list(QualityPredictor.FEATURE_NAMES),
            "quality_bands": {k: dict(v) for k, v in QUALITY_BANDS.items()},
            "load_error": p.load_error,
        }

    def get_production_model_status(self) -> Dict:
        """获取产量模型状态"""
        p = self.production_predictor
        return {
            "loaded": p.is_loaded,
            "backend": p.backend,
            "type": f"{p.backend}_regression" if p.is_loaded else "regression",
            "features": list(ProductionPredictor.FEATURE_NAMES),
            "load_error": p.load_error,
        }

    def get_last_trained(self) -> Optional[datetime]:
        """真实训练时间。

        训练发生在**离线脚本** ``train_models.py`` 中，进程内没有可靠的训练时刻，
        这里读模型文件的修改时间 —— 之前是 ``datetime.utcnow()``，每次调用都
        报告"刚刚训练过"。
        """
        if self._last_train_time is not None:
            return self._last_train_time
        import os
        from src.models.prediction_model import QualityPredictor as _QP

        for path in (self.quality_predictor.onnx_path, self.production_predictor.onnx_path):
            if not path:
                continue
            resolved = self.quality_predictor._resolve_path(path)  # noqa: SLF001 - 同包内复用路径解析
            try:
                if os.path.exists(resolved):
                    return datetime.fromtimestamp(os.path.getmtime(resolved), tz=timezone.utc)
            except OSError:
                continue
        return None