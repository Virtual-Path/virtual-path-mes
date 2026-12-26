"""Predictive maintenance routes: anomaly detection and RUL estimation."""
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional
import logging
import os
import yaml

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field

from src.security import require_permission
from src.services.predictive_service import AnomalyDetector, RulEstimator

logger = logging.getLogger(__name__)

config_path = os.path.join(os.path.dirname(__file__), "..", "..", "config.yaml")
try:
    with open(config_path, "r", encoding="utf-8") as f:
        config = yaml.safe_load(f) or {}
except Exception:
    config = {}

predictive_cfg = config.get("predictive", {}) or {}
anomaly_detector = AnomalyDetector(
    z_threshold=float(predictive_cfg.get("anomaly_z_threshold", 3.0)),
    min_points=int(predictive_cfg.get("min_points", 6)),
)
rul_estimator = RulEstimator(
    min_points=int(predictive_cfg.get("rul_min_points", 5)),
    max_rul_hours=float(predictive_cfg.get("max_rul_hours", 24 * 365)),
)

router = APIRouter(prefix="/api/v1/predictive", tags=["预测性维护"])


class AnomalyRequest(BaseModel):
    device_code: str = Field(..., min_length=1, max_length=64)
    metric: str = Field("temperature", min_length=1, max_length=64)
    values: List[float] = Field(..., min_length=3, max_length=5000)
    labels: Optional[List[str]] = Field(None, max_length=5000)
    z_threshold: Optional[float] = Field(None, ge=1.0, le=20.0)


class RulRequest(BaseModel):
    device_code: str = Field(..., min_length=1, max_length=64)
    metric: str = Field("temperature", min_length=1, max_length=64)
    values: List[float] = Field(..., min_length=3, max_length=5000)
    timestamps_hours: Optional[List[float]] = Field(None, max_length=5000)
    failure_threshold: float = Field(..., gt=-1e9, lt=1e9)
    sample_interval_hours: float = Field(1.0, gt=0, le=24 * 30)


@router.post(
    "/anomaly",
    dependencies=[Depends(require_permission("device:view"))],
    summary="Detect telemetry anomalies",
    description="Robust MAD/z-score anomaly detection over a telemetry series with configurable thresholds. Requires `device:view`.",
)
async def detect_anomaly(request: AnomalyRequest):
    result = anomaly_detector.detect(request.values, labels=request.labels, z_threshold=request.z_threshold)
    return {
        "success": True,
        "device_code": request.device_code,
        "metric": request.metric,
        "data": result,
        "thresholds": {
            "z_threshold": result.get("threshold_z", request.z_threshold or anomaly_detector.z_threshold),
            "min_points": anomaly_detector.min_points,
        },
        "timestamp": datetime.now(timezone.utc),
    }


@router.post(
    "/rul",
    dependencies=[Depends(require_permission("device:view"))],
    summary="Estimate remaining useful life",
    description="Linear degradation trend projection to a failure threshold with configurable sample intervals. Requires `device:view`.",
)
async def estimate_rul(request: RulRequest):
    if request.timestamps_hours is not None and len(request.timestamps_hours) != len(request.values):
        raise HTTPException(status_code=400, detail="timestamps_hours 长度必须与 values 一致")
    result = rul_estimator.estimate(
        request.values,
        failure_threshold=request.failure_threshold,
        timestamps_hours=request.timestamps_hours,
        sample_interval_hours=request.sample_interval_hours,
    )
    return {
        "success": True,
        "device_code": request.device_code,
        "metric": request.metric,
        "data": result,
        "timestamp": datetime.now(timezone.utc),
    }
