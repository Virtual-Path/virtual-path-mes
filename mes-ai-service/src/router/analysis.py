"""智能分析路由模块"""
from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field, field_validator
from typing import Optional, List, Dict, Any
from datetime import datetime, timezone
import asyncio
import logging
import yaml
import os

from src.security import require_permission
from src.services.analysis_service import create_analysis_services, AnalysisDataUnavailableError
from src.services.llm_service import get_llm_service

logger = logging.getLogger(__name__)

config_path = os.path.join(os.path.dirname(__file__), "..", "..", "config.yaml")
try:
    with open(config_path, "r", encoding="utf-8") as f:
        config = yaml.safe_load(f)
except Exception:
    config = {"llm": {"model": "glm-4-flash"}}

# 进程级单例（之前每个路由各自 new 一个 LLmService + 一个永不关闭的 httpx.Client）
llm_service = get_llm_service(config)
services = create_analysis_services(llm_service)

router = APIRouter(prefix="/api/v1/analysis", tags=["智能分析"])

#: 集合类字段的统一上限，防止单个请求塞爆内存
MAX_MEASUREMENTS = 10_000
MAX_ORDER_IDS = 500


class EnergyOptimizationRequest(BaseModel):
    """能耗优化请求"""
    device_code: str = Field(..., min_length=1, max_length=64, description="设备编码")
    current_params: Dict[str, float] = Field(..., description="当前参数")
    target_output: float = Field(..., gt=0, le=1e7, description="目标产量")
    time_period: Optional[str] = Field("DAILY", max_length=16, description="时间周期")

    @field_validator("current_params")
    @classmethod
    def _limit_params(cls, v):
        if len(v) > 64:
            raise ValueError("current_params 字段数过多（最多 64 项）")
        return v


class SPCAnalysisRequest(BaseModel):
    """SPC分析请求"""
    device_code: str = Field(..., min_length=1, max_length=64, description="设备编码")
    parameter: str = Field(..., min_length=1, max_length=64, description="参数名")
    # 无上限时 1e8 个测量点会直接把进程内存打满
    measurements: List[float] = Field(..., min_length=1, max_length=MAX_MEASUREMENTS,
                                      description="测量值列表")


class CapacityPredictionRequest(BaseModel):
    """产能预测请求"""
    production_line_id: str = Field(..., min_length=1, max_length=64, description="生产线ID")
    product_type: str = Field(..., min_length=1, max_length=64, description="产品类型")
    start_date: str = Field(..., min_length=1, max_length=32, description="开始日期")
    # 之前没有 ge/le：days_ahead=0 → ZeroDivisionError → 500；
    # days_ahead=10000000 → 在事件循环里分配上千万个 dict
    days_ahead: int = Field(7, ge=1, le=90, description="预测天数")
    #: 真实历史产量。缺省时服务返回 data_source="unavailable"，不再编造曲线。
    historical_outputs: Optional[List[float]] = Field(
        None, min_length=0, max_length=365, description="历史产量（按时间正序）")


class RootCauseAnalysisRequest(BaseModel):
    """根因分析请求"""
    quality_record_id: int = Field(..., ge=1, le=2**63 - 1, description="质量记录ID")
    include_similar_cases: Optional[bool] = Field(True, description="包含相似案例")
    #: 真实工艺参数历史序列。缺省时服务返回 data_source="unavailable"。
    parameters: Optional[Dict[str, List[float]]] = Field(
        None, description="工艺参数历史序列，形如 {'temperature': [...]}")
    max_series_points: int = Field(1000, ge=3, le=10_000, description="每条序列最大采样点数")

    @field_validator("parameters")
    @classmethod
    def _limit_parameter_series(cls, v):
        if v is None:
            return v
        if len(v) > 32:
            raise ValueError("parameters 参数种类过多（最多 32 项）")
        for key, values in v.items():
            if len(str(key)) > 64 or len(values) > 10_000:
                raise ValueError("parameters 单个参数序列过长（最多 10000 点）")
        return v


class DeliveryPredictionRequest(BaseModel):
    """交期预测请求"""
    order_ids: List[int] = Field(..., min_length=1, max_length=MAX_ORDER_IDS, description="工单ID列表")
    #: 真实历史交期（天）。缺省时服务返回 data_source="unavailable"，不再按 ID 编偏移。
    historical_lead_times: Optional[List[float]] = Field(
        None, min_length=0, max_length=365, description="历史交期（天）")


def _cap_series(d: Optional[Dict[str, Any]], limit: int) -> Dict[str, List[float]]:
    """裁剪参数序列长度，避免超大请求打满内存"""
    if not d:
        return {}
    return {str(k)[:64]: list(v)[:limit] for k, v in d.items() if isinstance(v, (list, tuple))}


@router.post("/energy/optimize", dependencies=[Depends(require_permission("device:view"))])
async def optimize_energy(request: EnergyOptimizationRequest):
    """能耗优化接口 — 企业级多维策略（真实遥测+参数/削峰填谷/待机/维护）"""
    try:
        result = await asyncio.to_thread(
            services["energy"].optimize,
            device_code=request.device_code,
            current_params=request.current_params,
            target_output=request.target_output,
            time_period=request.time_period,
        )
        return {"success": True, "data": result, "timestamp": datetime.now(timezone.utc)}
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"能耗优化失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")


@router.post("/spc/analyze", dependencies=[Depends(require_permission("process:view"))])
async def analyze_spc(request: SPCAnalysisRequest):
    """SPC统计过程控制分析"""
    try:
        result = await asyncio.to_thread(
            services["spc"].analyze,
            device_code=request.device_code,
            parameter=request.parameter,
            measurements=request.measurements,
        )
        return {"success": True, "data": result, "timestamp": datetime.now(timezone.utc)}
    except AnalysisDataUnavailableError as e:
        # 数据不足是业务失败 —— 不再包成 HTTP 200 {"success": true, "data": {"error": ...}}
        raise HTTPException(status_code=422, detail=str(e))
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"SPC分析失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")


@router.post("/capacity/predict", dependencies=[Depends(require_permission("planning:view"))])
async def predict_capacity(request: CapacityPredictionRequest):
    """产能预测"""
    try:
        result = await asyncio.to_thread(
            services["capacity"].predict,
            production_line_id=request.production_line_id,
            product_type=request.product_type,
            start_date=request.start_date,
            days_ahead=request.days_ahead,
            historical_outputs=request.historical_outputs,
        )
        return {"success": True, "data": result, "timestamp": datetime.now(timezone.utc)}
    except ValueError as e:
        raise HTTPException(status_code=422, detail=str(e))
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"产能预测失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")


@router.post("/root-cause/analyze", dependencies=[Depends(require_permission("quality:view"))])
async def analyze_root_cause(request: RootCauseAnalysisRequest):
    """质量根因分析"""
    try:
        result = await asyncio.to_thread(
            services["root_cause"].analyze,
            quality_record_id=request.quality_record_id,
            include_similar_cases=request.include_similar_cases,
            parameters=_cap_series(request.parameters, request.max_series_points),
        )
        return {"success": True, "data": result, "timestamp": datetime.now(timezone.utc)}
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"根因分析失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")


@router.post("/delivery/predict", dependencies=[Depends(require_permission("workorder:view"))])
async def predict_delivery(request: DeliveryPredictionRequest):
    """交期预测"""
    try:
        result = await asyncio.to_thread(
            services["delivery"].predict,
            order_ids=request.order_ids,
            historical_lead_times=request.historical_lead_times,
        )
        return {"success": True, "data": result, "timestamp": datetime.now(timezone.utc)}
    except ValueError as e:
        raise HTTPException(status_code=422, detail=str(e))
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"交期预测失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")
