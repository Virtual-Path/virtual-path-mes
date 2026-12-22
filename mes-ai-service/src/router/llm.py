"""大模型路由模块"""
import asyncio
from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field, field_validator
from typing import Optional, List, Dict, Any
from datetime import datetime, timezone
import logging
import yaml
import os

from src.security import current_user, require_permission, verify_token
from src.services.llm_service import get_llm_service

logger = logging.getLogger(__name__)

config_path = os.path.join(os.path.dirname(__file__), "..", "..", "config.yaml")
try:
    with open(config_path, "r", encoding="utf-8") as f:
        config = yaml.safe_load(f)
except Exception:
    config = {"llm": {"model": "glm-4"}}

# 进程级单例（此前本模块、analysis.py、agent.py 各自 new 了一个 LLmService）
llm_service = get_llm_service(config)

router = APIRouter(prefix="/api/v1/llm", tags=["大模型"])


class ChatRequest(BaseModel):
    """对话请求模型"""
    model_config = {
        "json_schema_extra": {
            "example": {
                "message": "Analyze this morning's production status",
                "context": {"date": "2026-12-22"},
                "history": [],
            }
        }
    }
    message: str = Field(..., min_length=1, max_length=4000, description="用户消息")
    context: Optional[Dict[str, Any]] = Field(None, description="上下文数据")
    history: Optional[List[Dict[str, str]]] = Field(
        None, max_length=50, description="对话历史")

    @field_validator("history")
    @classmethod
    def _limit_history(cls, v):
        if v is None:
            return v
        for item in v:
            if not isinstance(item, dict):
                raise ValueError("history 条目必须是对象")
            content = item.get("content")
            if not isinstance(content, str) or len(content) > 4000:
                raise ValueError("history 单条内容不能超过 4000 字符")
        return v

    @field_validator("context")
    @classmethod
    def _limit_context(cls, v):
        if v is not None:
            import json
            if len(json.dumps(v, ensure_ascii=False, default=str)) > 4000:
                raise ValueError("context 过大（最多 4000 字符）")
        return v


class ChatResponse(BaseModel):
    """对话响应模型"""
    success: bool = Field(..., description="是否成功")
    content: Optional[str] = Field(None, description="回复内容")
    message: Optional[str] = Field(None, description="错误信息")
    model: Optional[str] = Field(None, description="使用的模型")
    usage: Optional[Dict[str, int]] = Field(None, description="token使用量")
    timestamp: datetime = Field(..., description="时间戳")


class AnalyzeRequest(BaseModel):
    """分析请求模型"""
    model_config = {
        "json_schema_extra": {
            "example": {
                "device": {"device_code": "DEV-001", "status": "ONLINE", "temperature": 48.5},
                "work_order": {"order_no": "WO-20260405001", "status": "IN_PRODUCTION"},
            }
        }
    }
    device: Optional[Dict[str, Any]] = Field(None, description="设备信息")
    work_order: Optional[Dict[str, Any]] = Field(None, description="工单信息")
    quality: Optional[Dict[str, Any]] = Field(None, description="质量预测")
    fault: Optional[Dict[str, Any]] = Field(None, description="故障预测")


class AnalyzeResponse(BaseModel):
    """分析响应模型"""
    success: bool = Field(..., description="是否成功")
    analysis: Optional[str] = Field(None, description="分析结果")
    message: Optional[str] = Field(None, description="错误信息")
    timestamp: datetime = Field(..., description="时间戳")


class RecommendRequest(BaseModel):
    """推荐请求模型"""
    model_config = {
        "json_schema_extra": {
            "example": {
                "product_type": "PET Bottle",
                "target_yield": 0.95,
                "material_properties": {"density": 1.2},
            }
        }
    }
    product_type: str = Field(..., min_length=1, max_length=200, description="产品类型")
    target_yield: float = Field(0.95, gt=0, le=1, description="目标良率")
    material_properties: Optional[Dict[str, float]] = Field(None, description="材料特性")


class RecommendResponse(BaseModel):
    """推荐响应模型"""
    success: bool = Field(..., description="是否成功")
    recommendation: Optional[str] = Field(None, description="推荐内容")
    message: Optional[str] = Field(None, description="错误信息")
    timestamp: datetime = Field(..., description="时间戳")


class ModelInfoResponse(BaseModel):
    """模型信息响应"""
    available: bool = Field(..., description="是否可用")
    model: str = Field(..., description="模型名称")
    provider: str = Field(..., description="提供商")
    capabilities: List[str] = Field(..., description="支持的能力")


@router.post(
    "/chat",
    response_model=ChatResponse,
    dependencies=[Depends(require_permission("dashboard"))],
    summary="LLM chat",
    description="General-purpose LLM chat with optional page context and history. Requires `dashboard`.",
    responses={200: {"description": "Chat response", "content": {"application/json": {"example": {
        "success": True, "content": "Production is running normally.", "message": None,
        "model": "glm-4-flash", "usage": {"total_tokens": 128}, "timestamp": "2026-12-22T00:00:00Z",
    }}}}},
)
async def chat(request: ChatRequest, payload: Dict[str, Any] = Depends(verify_token)):
    """通用对话接口

    与AI助手进行对话，可以传入上下文信息

    Args:
        request: 对话请求
        payload: 已校验的 JWT payload（用于按用户限流）

    Returns:
        对话响应
    """
    try:
        user_id = current_user(payload)
        # 同步 zhipuai SDK 放入线程池 —— 直接在事件循环里调用会阻塞整个服务
        result = await asyncio.to_thread(
            llm_service.chat,
            message=request.message,
            context=request.context,
            history=request.history,
            user_id=user_id,
        )
        return ChatResponse(**result, timestamp=datetime.now(timezone.utc))
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"对话失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")


@router.post(
    "/analyze",
    response_model=AnalyzeResponse,
    dependencies=[Depends(require_permission("dashboard"))],
    summary="LLM production data analysis",
    description="Analyzes supplied device/work-order/quality/fault data and returns recommendations. Requires `dashboard`.",
    responses={200: {"description": "Analysis response", "content": {"application/json": {"example": {
        "success": True, "analysis": "Temperature is within range; monitor spindle vibration.",
        "message": None, "timestamp": "2026-12-22T00:00:00Z",
    }}}}},
)
async def analyze(request: AnalyzeRequest, payload: Dict[str, Any] = Depends(verify_token)):
    """智能分析接口

    根据设备、质量、故障等数据进行智能分析

    Args:
        request: 分析请求
        payload: 已校验的 JWT payload

    Returns:
        分析响应
    """
    try:
        user_id = current_user(payload)
        if not llm_service.is_available():
            return AnalyzeResponse(
                success=False,
                message="大模型服务暂不可用，请配置智谱AI API Key",
                timestamp=datetime.now(timezone.utc),
            )
        
        context = {}
        if request.device:
            context["device"] = request.device
        if request.work_order:
            context["work_order"] = request.work_order
        if request.quality:
            context["quality"] = request.quality
        if request.fault:
            context["fault"] = request.fault
        
        prompt = "请分析以下数据并给出专业建议："
        result = await asyncio.to_thread(
            llm_service.chat, prompt, context=context, user_id=user_id
        )
        
        return AnalyzeResponse(
            success=result.get("success", False),
            analysis=result.get("content"),
            message=result.get("message"),
            timestamp=datetime.now(timezone.utc),
        )
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"分析失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")


@router.post(
    "/recommend",
    response_model=RecommendResponse,
    dependencies=[Depends(require_permission("process:view"))],
    summary="LLM process parameter recommendation",
    description="Recommends process parameters from product type, target yield and material properties. Requires `process:view`.",
    responses={200: {"description": "Recommendation response", "content": {"application/json": {"example": {
        "success": True, "recommendation": "Temperature 75°C, speed 55 m/min, pressure 8 MPa.",
        "message": None, "timestamp": "2026-12-22T00:00:00Z",
    }}}}},
)
async def recommend(request: RecommendRequest, payload: Dict[str, Any] = Depends(verify_token)):
    """工艺参数推荐接口

    根据产品类型和目标良率推荐最佳工艺参数

    Args:
        request: 推荐请求
        payload: 已校验的 JWT payload

    Returns:
        推荐响应
    """
    try:
        user_id = current_user(payload)
        if not llm_service.is_available():
            return RecommendResponse(
                success=False,
                message="大模型服务暂不可用，请配置智谱AI API Key",
                timestamp=datetime.now(timezone.utc),
            )
        
        result = await asyncio.to_thread(
            llm_service.recommend_process_params,
            product_type=request.product_type,
            target_yield=request.target_yield,
            user_id=user_id,
        )
        
        return RecommendResponse(
            success=True if result else False,
            recommendation=result,
            timestamp=datetime.now(timezone.utc),
        )
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"推荐失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")


@router.get(
    "/info",
    response_model=ModelInfoResponse,
    summary="LLM provider information",
    description="Returns LLM availability, model name, provider and capabilities. Authentication required.",
    responses={200: {"description": "LLM info", "content": {"application/json": {"example": {
        "available": True, "model": "glm-4-flash", "provider": "ZhipuAI",
        "capabilities": ["chat", "analysis", "recommendation"],
    }}}}},
)
async def get_model_info():
    """获取大模型信息"""
    try:
        info = llm_service.get_model_info()
        return ModelInfoResponse(**info)
    except Exception as e:
        logger.error(f"获取信息失败: {e}")
        raise HTTPException(status_code=500, detail="服务内部错误，请稍后重试")
