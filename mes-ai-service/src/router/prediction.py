"""预测路由模块"""
import asyncio
from fastapi import APIRouter, Depends, HTTPException
from datetime import datetime, timezone
from typing import List
import logging
import yaml
import os

from src.models.errors import ModelNotAvailableError
from src.security import require_permission
from src.schemas.prediction import (
    QualityPredictionRequest,
    QualityPredictionResponse,
    BatchPredictionRequest,
    BatchPredictionResponse,
    ModelInfoResponse,
    DeviceFaultPredictionRequest,
    DeviceFaultPredictionResponse,
    ProcessParamRecommendationRequest,
    ProcessParamRecommendationResponse,
    AnomalyDetectionRequest,
    AnomalyDetectionResponse,
)
from src.services.quality_predictor import QualityPredictorService

logger = logging.getLogger(__name__)

config_path = os.path.join(os.path.dirname(__file__), "..", "..", "config.yaml")
try:
    with open(config_path, "r", encoding="utf-8") as f:
        config = yaml.safe_load(f)
except Exception:
    config = {"model": {"quality": {"version": "1.0.0"}}}

quality_service = QualityPredictorService(config)

router = APIRouter(prefix="/api/v1/predict", tags=["预测"])


def _require_model() -> None:
    """没有真实模型时返回 503 —— 绝不返回编造的 PASS/概率。"""
    if not quality_service.model_loaded:
        raise HTTPException(
            status_code=503,
            detail=(
                "质量预测模型不可用（未加载到模型文件），已拒绝返回任何预测结果。"
                "请联系管理员检查模型文件与配置。"
            ),
        )


@router.post(
    "/quality",
    response_model=QualityPredictionResponse,
    dependencies=[Depends(require_permission("quality:view"))],
    summary="Quality prediction",
    description="Predicts product pass/fail probability with an ONNX quality model. Returns HTTP 503 when no model is loaded. Requires `quality:view`.",
    responses={200: {"description": "Quality prediction result", "content": {"application/json": {"example": {
        "prediction_id": "pred-001", "probability": 0.93, "prediction": "PASS",
        "confidence": 0.91, "factors": [{"factor": "temperature", "value": 80, "impact": 0.08}],
        "model_version": "1.0.0", "timestamp": "2026-12-22T00:00:00Z",
    }}}}},
)
async def predict_quality(request: QualityPredictionRequest):
    """质量预测接口

    根据工单信息、工艺参数、设备状态预测产品合格概率

    Args:
        request: 质量预测请求

    Returns:
        质量预测响应

    Raises:
        HTTPException: 503 模型不可用
    """
    _require_model()
    try:
        # ONNX/LightGBM 推理是同步 CPU 工作，放线程池避免阻塞事件循环
        result = await asyncio.to_thread(
            quality_service.predict,
            work_order_id=request.work_order_id,
            product_name=request.product_name,
            device_code=request.device_code,
            temperature=request.temperature,
            speed=request.speed,
            pressure=request.pressure,
            raw_material=request.raw_material,
            humidity=request.humidity,
            vibration=request.vibration,
        )
        return QualityPredictionResponse(**result)
    except ModelNotAvailableError as e:
        raise HTTPException(status_code=503, detail="预测模型暂不可用，请稍后重试")
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"质量预测失败: {e}")
        raise HTTPException(status_code=500, detail="预测失败，请稍后重试")


@router.post(
    "/batch",
    response_model=BatchPredictionResponse,
    dependencies=[Depends(require_permission("quality:view"))],
    summary="Batch quality prediction",
    description="Predicts quality for up to 200 work orders in one request. Requires `quality:view`.",
    responses={200: {"description": "Batch prediction result", "content": {"application/json": {"example": {
        "results": [{"prediction_id": "pred-001", "probability": 0.93, "prediction": "PASS", "confidence": 0.91, "factors": [], "model_version": "1.0.0", "timestamp": "2026-12-22T00:00:00Z"}],
        "total_count": 1, "success_count": 1,
    }}}}},
)
async def batch_predict(request: BatchPredictionRequest):
    """批量预测接口

    批量预测多个工单的质量结果

    Args:
        request: 批量预测请求

    Returns:
        批量预测响应

    Raises:
        HTTPException: 503 模型不可用
    """
    _require_model()
    try:
        requests = [
            {
                "work_order_id": req.work_order_id,
                "product_name": req.product_name,
                "device_code": req.device_code,
                "temperature": req.temperature,
                "speed": req.speed,
                "pressure": req.pressure,
                "raw_material": req.raw_material,
                "humidity": req.humidity,
                "vibration": req.vibration,
            }
            for req in request.predictions
        ]
        results = await asyncio.to_thread(quality_service.batch_predict, requests)

        return BatchPredictionResponse(
            results=[QualityPredictionResponse(**r) for r in results],
            total_count=len(results),
            success_count=len(results),
        )
    except ModelNotAvailableError as e:
        raise HTTPException(status_code=503, detail="预测模型暂不可用，请稍后重试")
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"批量预测失败: {e}")
        raise HTTPException(status_code=500, detail="批量预测失败，请稍后重试")


@router.get(
    "/model/info",
    response_model=ModelInfoResponse,
    summary="Quality model information",
    description="Returns metadata for the loaded quality prediction model. Authentication required.",
    responses={200: {"description": "Model metadata", "content": {"application/json": {"example": {
        "model_name": "quality_predict", "model_type": "onnx", "version": "1.0.0",
        "features": ["temperature", "pressure", "speed"], "accuracy": None, "last_trained": None, "status": "loaded",
    }}}}},
)
async def get_model_info():
    """获取模型信息接口

    Returns:
        模型信息响应
    """
    try:
        info = await asyncio.to_thread(quality_service.get_model_info)
        return ModelInfoResponse(
            model_name=info["model_name"],
            model_type=info["model_type"],
            version=info["version"],
            features=info["features"],
            accuracy=None,
            last_trained=None,
            status=info["status"],
        )
    except Exception as e:
        logger.error(f"获取模型信息失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")


@router.post(
    "/device/fault",
    response_model=DeviceFaultPredictionResponse,
    dependencies=[Depends(require_permission("device:view"))],
    summary="Device fault risk prediction",
    description="Threshold-based device fault risk assessment over recent telemetry history. Requires `device:view`.",
    responses={200: {"description": "Fault prediction result", "content": {"application/json": {"example": {
        "device_code": "DEV-001", "fault_probability": 0.25, "prediction": "NORMAL",
        "confidence": 0.87, "risk_factors": [], "model_version": "1.0.0", "timestamp": "2026-12-22T00:00:00Z",
    }}}}},
)
async def predict_device_fault(request: DeviceFaultPredictionRequest):
    """设备故障预测接口
    
    根据设备历史运行数据预测未来N小时故障概率
    
    Args:
        request: 设备故障预测请求
        
    Returns:
        设备故障预测响应
    """
    try:
        history = request.history_data
        if not history:
            raise HTTPException(status_code=400, detail="历史数据不能为空")
        
        import numpy as np
        temps = [h.get("temperature", 80) for h in history]
        speeds = [h.get("speed", 50) for h in history]
        
        temp_mean = np.mean(temps)
        temp_std = np.std(temps) if len(temps) > 1 else 0
        speed_mean = np.mean(speeds)
        
        fault_prob = 0.1
        risk_factors = []
        
        if temp_mean > 85:
            fault_prob += 0.2
            risk_factors.append({
                "factor": "temperature_high",
                "value": temp_mean,
                "impact": 0.2,
                "description": "温度持续偏高"
            })
        
        if temp_std > 10:
            fault_prob += 0.15
            risk_factors.append({
                "factor": "temperature_volatile",
                "value": temp_std,
                "impact": 0.15,
                "description": "温度波动大"
            })
        
        if speed_mean > 60:
            fault_prob += 0.1
            risk_factors.append({
                "factor": "speed_high",
                "value": speed_mean,
                "impact": 0.1,
                "description": "运行速度偏高"
            })
        
        if not risk_factors:
            risk_factors.append({
                "factor": "normal",
                "value": 0.0,
                "impact": 0.0,
                "description": "设备运行正常"
            })
        
        fault_prob = min(fault_prob, 0.99)
        
        prediction = "FAULT" if fault_prob > 0.5 else "NORMAL" if fault_prob < 0.3 else "WARNING"
        
        return DeviceFaultPredictionResponse(
            device_code=request.device_code,
            fault_probability=round(fault_prob, 4),
            prediction=prediction,
            confidence=round(1.0 - fault_prob * 0.5, 4),
            risk_factors=risk_factors,
            model_version="1.0.0",
            timestamp=datetime.now(timezone.utc),
        )
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"设备故障预测失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")


@router.post(
    "/process/recommend",
    response_model=ProcessParamRecommendationResponse,
    dependencies=[Depends(require_permission("process:view"))],
    summary="Process parameter recommendation",
    description="Rule-based process parameter recommendation by product type and material properties. Requires `process:view`.",
    responses={200: {"description": "Recommended parameters", "content": {"application/json": {"example": {
        "product_type": "PET Bottle", "recommended_params": {"temperature": 75.0, "speed": 55.0, "pressure": 8.0},
        "confidence": 0.85, "model_version": "1.0.0", "timestamp": "2026-12-22T00:00:00Z",
    }}}}},
)
async def recommend_process_params(request: ProcessParamRecommendationRequest):
    """工艺参数推荐接口
    
    根据产品类型和材料特性推荐最佳工艺参数
    
    Args:
        request: 工艺参数推荐请求
        
    Returns:
        工艺参数推荐响应
    """
    try:
        product_type = request.product_type
        material_props = request.material_properties or {}
        
        params = {
            "temperature": 80.0,
            "speed": 50.0,
            "pressure": 10.0,
        }
        
        if "PET" in product_type.upper():
            params["temperature"] = 75.0
            params["speed"] = 55.0
            params["pressure"] = 8.0
        elif "PP" in product_type.upper():
            params["temperature"] = 85.0
            params["speed"] = 45.0
            params["pressure"] = 12.0
        elif "PVC" in product_type.upper():
            params["temperature"] = 70.0
            params["speed"] = 40.0
            params["pressure"] = 15.0
        
        if "density" in material_props:
            if material_props["density"] > 1.0:
                params["pressure"] *= 1.1
        if "hardness" in material_props:
            if material_props["hardness"] > 80:
                params["temperature"] *= 1.05
        
        return ProcessParamRecommendationResponse(
            product_type=product_type,
            recommended_params=params,
            confidence=0.85,
            model_version="1.0.0",
            timestamp=datetime.now(timezone.utc),
        )
    except Exception as e:
        logger.error(f"工艺参数推荐失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")


@router.post(
    "/anomaly",
    response_model=AnomalyDetectionResponse,
    dependencies=[Depends(require_permission("device:view"))],
    summary="Sensor anomaly detection",
    description="Threshold-based anomaly detection over sensor readings. Requires `device:view`.",
    responses={200: {"description": "Anomaly detection result", "content": {"application/json": {"example": {
        "is_anomaly": True, "anomaly_type": "temperature_abnormal", "anomaly_score": 0.8,
        "details": [{"sensor": "temperature", "value": 110.0, "threshold": [60, 100], "deviation": 0.5}],
        "timestamp": "2026-12-22T00:00:00Z",
    }}}}},
)
async def detect_anomaly(request: AnomalyDetectionRequest):
    """异常检测接口
    
    对实时传感器数据进行异常检测
    
    Args:
        request: 异常检测请求
        
    Returns:
        异常检测响应
    """
    try:
        sensor_data = request.sensor_data
        
        thresholds = {
            "temperature": (60, 100),
            "speed": (30, 70),
            "pressure": (5, 15),
            "vibration": (0.0, 1.0),
        }
        
        is_anomaly = False
        anomaly_type = None
        anomaly_score = 0.0
        details = []
        
        for sensor, value in sensor_data.items():
            if sensor in thresholds:
                min_val, max_val = thresholds[sensor]
                if value < min_val or value > max_val:
                    is_anomaly = True
                    impact = abs(value - (min_val + max_val) / 2) / ((max_val - min_val) / 2)
                    anomaly_score = max(anomaly_score, min(impact, 1.0))
                    details.append({
                        "sensor": sensor,
                        "value": value,
                        "threshold": thresholds[sensor],
                        "deviation": round(impact, 4),
                    })
                    if not anomaly_type:
                        anomaly_type = f"{sensor}_abnormal"
        
        if not details:
            details.append({
                "sensor": "all",
                "value": 0.0,
                "threshold": (0, 0),
                "deviation": 0.0,
            })
        
        return AnomalyDetectionResponse(
            is_anomaly=is_anomaly,
            anomaly_type=anomaly_type,
            anomaly_score=round(anomaly_score, 4),
            details=details,
            timestamp=datetime.now(timezone.utc),
        )
    except Exception as e:
        logger.error(f"异常检测失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")
