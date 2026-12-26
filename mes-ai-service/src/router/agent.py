"""Agent API 路由 — 智能生产助理"""

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field, field_validator
from typing import Optional, List, Dict, Any
from datetime import datetime, timezone
import logging
import yaml
import os

from src.security import current_user, require_permission, verify_token
from src.services.llm_service import get_llm_service
from src.services.knowledge_base import KnowledgeBase
from src.services.agent_service import AgentService
from src.services.conversation_store import (
    ConversationNotOwnedError,
    conversation_store,
)
from src.schemas.conversation import (
    ConversationListResponse, ConversationListItem,
    ConversationDetailResponse, ConversationResponse, MessageResponse,
    CreateConversationRequest, CreateConversationResponse,
    AddMessageRequest, AddMessageResponse, DeleteResponse,
)

logger = logging.getLogger(__name__)

config_path = os.path.join(os.path.dirname(__file__), "..", "..", "config.yaml")
try:
    with open(config_path, "r", encoding="utf-8") as f:
        config = yaml.safe_load(f)
except Exception:
    config = {"llm": {"model": "glm-4-flash"}}

# 进程级单例（此前与 llm.py / analysis.py 各自持有一个从不关闭的 httpx.Client）
llm_service = get_llm_service(config)
kb = KnowledgeBase()
agent_service = AgentService(llm_service, knowledge_base=kb)

router = APIRouter(
    prefix="/api/v1/agent",
    tags=["AI 生产助理"],
    dependencies=[Depends(require_permission("dashboard"))],
)

def get_user_id(payload: Dict[str, Any] = Depends(verify_token)) -> str:
    """从已校验的 JWT 提取调用者身份。

    客户端**不能**通过查询参数/请求体自选 user_id —— 那等于完全没有鉴权。
    """
    return current_user(payload)


#: 路由级依赖：user_id 只来自 token
UserId = Depends(get_user_id)

#: 请求体 context 的原始大小上限（防止超大负载 / 滥用）。
#: 页面上下文（设备/工单/排产看板摘要等）通常 2~6KB；真正注入提示词的内容由
#: AgentService 统一截断到 MAX_CONTEXT_CHARS（2000 字符），因此这里只做粗粒度保护，
#: 不能沿用 2000 字符上限，否则正常页面上下文会直接 422 导致前端误报“AI 服务未连接”。
MAX_CONTEXT_REQUEST_CHARS = 20000


class AgentRequest(BaseModel):
    """Agent 请求模型"""
    model_config = {
        "json_schema_extra": {
            "example": {
                "message": "Check the health of DEV-001 and summarize any alarms",
                "history": [],
                "context": {"page": "device"},
            }
        }
    }
    message: str = Field(..., description="用户消息", min_length=1, max_length=2000)
    history: Optional[List[Dict[str, str]]] = Field(
        None, max_length=50, description="对话历史")
    session_id: Optional[str] = Field(
        None, max_length=64, description="会话ID（用于保持上下文）")
    context: Optional[Dict[str, Any]] = Field(
        None, description="页面上下文（用户所在页面/筛选/数据摘要）—— 视为不可信数据")
    #: 兼容旧字段：客户端声明的已确认工具名；服务端不再以此作为放行依据
    confirmed_tools: Optional[List[str]] = Field(
        None, max_length=10, description="已弃用：请使用 confirmed_actions")
    #: 用户在 pending_confirmation 流程中显式确认的操作（含 confirmation_token）
    confirmed_actions: Optional[List[Dict[str, Any]]] = Field(
        None, max_length=10, description="用户已显式确认的变更操作列表")

    @field_validator("context")
    @classmethod
    def _limit_context(cls, v):
        if v is not None:
            try:
                import json
                if len(json.dumps(v, ensure_ascii=False, default=str)) > MAX_CONTEXT_REQUEST_CHARS:
                    raise ValueError(f"context 过大（最多 {MAX_CONTEXT_REQUEST_CHARS} 字符）")
            except ValueError:
                raise
            except Exception:
                raise ValueError("context 必须是可序列化的对象")
        return v


class AgentStep(BaseModel):
    """Agent 执行步骤"""
    tool: str = Field(..., description="调用的工具名称")
    args: Dict[str, Any] = Field(default_factory=dict, description="工具参数")
    result: Dict[str, Any] = Field(default_factory=dict, description="工具执行结果")


class AgentPlanStep(BaseModel):
    """执行计划步骤"""
    step: int = Field(default=0, description="步骤序号")
    tool: str = Field("", description="建议工具")
    args: Dict[str, Any] = Field(default_factory=dict, description="建议参数")
    purpose: str = Field("", description="步骤目的")


class AgentReport(BaseModel):
    """结构化交付报告"""
    summary: str = Field("", description="执行结果摘要")
    key_points: List[str] = Field(default_factory=list, description="关键结论")
    tables: List[Dict[str, Any]] = Field(default_factory=list, description="数据表格")
    recommendations: List[str] = Field(default_factory=list, description="处置建议")
    follow_ups: List[str] = Field(default_factory=list, description="后续追问")


class AgentResponse(BaseModel):
    """Agent 响应模型"""
    success: bool = Field(..., description="是否成功")
    content: Optional[str] = Field(None, description="回复内容")
    steps: List[AgentStep] = Field(default_factory=list, description="执行步骤")
    plan: List[AgentPlanStep] = Field(default_factory=list, description="执行计划")
    report: Optional[AgentReport] = Field(None, description="结构化交付报告")
    intent: Optional[str] = Field(None, description="识别到的任务意图")
    intent_label: Optional[str] = Field(None, description="意图中文名")
    session_id: Optional[str] = Field(None, description="会话ID")
    timestamp: datetime = Field(..., description="时间戳")
    #: 存在变更类操作等待用户确认时返回，供客户端走确认流程
    pending_confirmation: Optional[List[Dict[str, Any]]] = Field(
        None, description="等待人工确认的变更操作")


@router.post(
    "/run",
    response_model=AgentResponse,
    summary="Run the MES AI Agent",
    description="Runs the four-stage Agent pipeline (task understanding, tool orchestration, knowledge augmentation, report delivery). Mutating tools pause for human confirmation and require `confirmed_actions` with a valid confirmation token. Requires `dashboard`.",
    responses={200: {"description": "Agent execution result", "content": {"application/json": {"example": {
        "success": True,
        "content": "DEV-001 is online; temperature 45.2°C and no active alarms.",
        "steps": [{"tool": "get_device_digital_twin", "args": {"device_code": "DEV-001"}, "result": {"success": True}}],
        "plan": [], "report": None, "intent": "device_query", "intent_label": "设备查询",
        "session_id": "sess-001", "timestamp": "2026-12-22T00:00:00Z", "pending_confirmation": None,
    }}}}},
)
async def run_agent(request: AgentRequest, user_id: str = UserId):
    """执行 Agent 任务

    接收用户自然语言指令，自动编排工具调用并返回结果。
    支持多步推理、工具调用、知识库查询。

    Args:
        request: Agent 请求（消息 + 历史记录）

    Returns:
        Agent 响应（回复内容 + 执行步骤）
    """
    try:
        if not llm_service.is_available():
            return AgentResponse(
                success=False,
                content="大模型服务暂不可用，请配置智谱AI API Key（ZHIPU_API_KEY）",
                session_id=request.session_id,
                timestamp=datetime.now(timezone.utc),
            )
        result = await agent_service.run(
            message=request.message,
            history=request.history,
            session_id=request.session_id,
            context=request.context,
            confirmed_tools=request.confirmed_tools,
            confirmed_actions=request.confirmed_actions,
            user_id=user_id,
        )

        steps = [
            AgentStep(tool=s.get("tool", ""), args=s.get("args", {}), result=s.get("result", {}))
            for s in result.get("steps", [])
        ]

        plan = [
            AgentPlanStep(step=p.get("step", 0), tool=p.get("tool", ""),
                          args=p.get("args", {}), purpose=p.get("purpose", ""))
            for p in result.get("plan", [])
        ]

        report = None
        if result.get("report"):
            r = result["report"]
            report = AgentReport(
                summary=r.get("summary", ""),
                key_points=r.get("key_points", []),
                tables=r.get("tables", []),
                recommendations=r.get("recommendations", []),
                follow_ups=r.get("follow_ups", []),
            )

        return AgentResponse(
            success=result.get("success", False),
            content=result.get("content"),
            steps=steps,
            plan=plan,
            report=report,
            intent=result.get("intent"),
            intent_label=result.get("intent_label"),
            session_id=request.session_id,
            timestamp=datetime.now(timezone.utc),
            pending_confirmation=result.get("pending_confirmation"),
        )

    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"Agent 执行失败: {e}")
        raise HTTPException(status_code=500, detail="AI 服务内部错误，请稍后重试")


@router.get(
    "/kb/categories",
    summary="Knowledge base categories",
    description="Lists knowledge base categories and total document count. Requires `dashboard`.",
    responses={200: {"description": "Categories", "content": {"application/json": {"example": {
        "success": True, "categories": ["CNC", "Maintenance"], "total_docs": 1,
    }}}}},
)
async def get_kb_categories():
    """获取知识库分类列表"""
    return {
        "success": True,
        "categories": kb.get_all_categories(),
        "total_docs": len(kb.documents),
    }


class KbDocumentRequest(BaseModel):
    title: str = Field(..., min_length=1, max_length=120)
    category: str = Field("通用文档", min_length=1, max_length=50)
    content: str = Field(..., min_length=1, max_length=30000)


@router.get(
    "/kb/documents",
    summary="List knowledge base documents",
    description="Lists built-in and custom knowledge base documents. Requires `dashboard`.",
)
async def list_kb_documents():
    docs = kb.list_documents()
    return {"success": True, "documents": docs, "total": len(docs)}


@router.post(
    "/kb/documents",
    summary="Ingest a knowledge base document",
    description="Adds a custom document; long content is automatically split into searchable chunks. Requires `dashboard`.",
)
async def ingest_kb_document(request: KbDocumentRequest):
    import uuid
    content = request.content.strip()
    if not content:
        raise HTTPException(status_code=400, detail="文档内容不能为空")
    # Ingestion pipeline: split long content into ~1200 character chunks on paragraph boundaries.
    chunks: List[str] = []
    max_chunk = 1200
    current = ""
    for para in content.split("\n"):
        if len(current) + len(para) + 1 > max_chunk and current:
            chunks.append(current.strip())
            current = ""
        current = (current + "\n" + para).strip() if current else para
    if current.strip():
        chunks.append(current.strip())
    if not chunks:
        chunks = [content[:max_chunk]]
    base_id = "doc-custom-" + uuid.uuid4().hex[:12]
    added = []
    for idx, chunk in enumerate(chunks):
        title = request.title if len(chunks) == 1 else f"{request.title} ({idx + 1}/{len(chunks)})"
        doc = {
            "id": base_id if idx == 0 else f"{base_id}-{idx + 1}",
            "title": title,
            "category": request.category.strip() or "通用文档",
            "content": chunk,
        }
        kb.add_document(doc, persist=True)
        added.append({"id": doc["id"], "title": title})
    try:
        from src.services.audit_store import write_audit_event
        write_audit_event("ai.kb.ingest", "SUCCESS", resource_type="kb_document", resource_id=base_id,
                          detail={"title": request.title, "category": request.category, "chunks": len(added)})
    except Exception:
        pass
    return {"success": True, "document_id": base_id, "chunks": len(added), "documents": added}


@router.delete(
    "/kb/documents/{doc_id}",
    summary="Delete a custom knowledge base document",
    description="Deletes a custom document (built-in documents cannot be deleted). Requires `dashboard`.",
)
async def delete_kb_document(doc_id: str):
    if not doc_id.startswith("doc-custom-"):
        raise HTTPException(status_code=400, detail="内置知识库文档不可删除")
    candidates = [doc_id] + [d.get("id") for d in kb.documents
                             if str(d.get("id", "")).startswith(doc_id + "-")]
    removed = 0
    for cid in candidates:
        if cid and kb.remove_document(cid):
            removed += 1
    if removed == 0:
        raise HTTPException(status_code=404, detail="知识库文档不存在")
    try:
        from src.services.audit_store import write_audit_event
        write_audit_event("ai.kb.delete", "SUCCESS", resource_type="kb_document", resource_id=doc_id,
                          detail={"chunks_removed": removed})
    except Exception:
        pass
    return {"success": True, "removed": removed}


@router.post(
    "/kb/search",
    summary="Search the knowledge base",
    description="TF-IDF knowledge base search (1-200 character query). Requires `dashboard`.",
    responses={200: {"description": "Search results", "content": {"application/json": {"example": {
        "success": True, "results": [{"title": "CNC Maintenance", "content": "Check spindle temperature..."}],
    }}}}},
)
async def search_kb(query: str, top_k: int = 3):
    """搜索知识库

    Args:
        query: 搜索关键词
        top_k: 返回结果数量

    Returns:
        匹配的知识库文档
    """
    if not query or len(query) > 200:
        raise HTTPException(status_code=400, detail="query 长度必须在 1~200 字符之间")
    top_k = max(1, min(top_k, 20))
    return kb.search(query, top_k=top_k)


@router.get(
    "/tools",
    summary="List Agent tools",
    description="Lists available MES tools and whether each requires human confirmation. Requires `dashboard`.",
    responses={200: {"description": "Tool list", "content": {"application/json": {"example": {
        "success": True,
        "tools": [{"name": "list_devices", "description": "List devices", "requires_confirmation": False}],
    }}}}},
)
async def list_tools():
    """获取所有可用工具列表（含是否需要人工确认）"""
    from src.services.tools import is_mutating_tool, TOOL_DEFINITIONS
    return {
        "success": True,
        "tools": [
            {
                "name": t["function"]["name"],
                "description": t["function"]["description"],
                "requires_confirmation": is_mutating_tool(t["function"]["name"]),
            }
            for t in TOOL_DEFINITIONS
        ],
    }


# ========== 对话历史 CRUD ==========
# 所有 user_id 均来自已校验的 JWT；不再从查询参数读取。

@router.post(
    "/conversations",
    response_model=CreateConversationResponse,
    summary="Create conversation",
    description="Creates an AI conversation owned by the JWT user. Requires `dashboard`.",
    responses={200: {"description": "Created conversation", "content": {"application/json": {"example": {
        "success": True,
        "conversation": {"id": "conv-001", "title": "Production review", "created_at": "2026-12-22T00:00:00", "updated_at": "2026-12-22T00:00:00"},
    }}}}},
)
async def create_conversation(req: CreateConversationRequest, user_id: str = UserId):
    conv = await conversation_store.create_conversation(user_id=user_id, title=req.title)
    return CreateConversationResponse(
        conversation=ConversationListItem(
            id=conv["id"], title=conv["title"],
            created_at=conv["created_at"], updated_at=conv["updated_at"],
        )
    )


@router.get(
    "/conversations",
    response_model=ConversationListResponse,
    summary="List conversations",
    description="Lists the JWT user's conversations. Requires `dashboard`.",
    responses={200: {"description": "Conversation list", "content": {"application/json": {"example": {
        "success": True, "conversations": [{"id": "conv-001", "title": "Production review", "created_at": "2026-12-22T00:00:00", "updated_at": "2026-12-22T00:00:00"}],
    }}}}},
)
async def list_conversations(user_id: str = UserId):
    convs = await conversation_store.list_conversations(user_id=user_id)
    return ConversationListResponse(conversations=[
        ConversationListItem(id=c["id"], title=c["title"], created_at=c["created_at"], updated_at=c["updated_at"])
        for c in convs
    ])


@router.get(
    "/conversations/{conv_id}",
    response_model=ConversationDetailResponse,
    summary="Get conversation details",
    description="Returns a conversation with messages; other users' conversations return 404. Requires `dashboard`.",
    responses={200: {"description": "Conversation detail", "content": {"application/json": {"example": {
        "success": True,
        "conversation": {"id": "conv-001", "user_id": "1", "title": "Production review", "created_at": "2026-12-22T00:00:00", "updated_at": "2026-12-22T00:00:00", "messages": []},
    }}}}},
)
async def get_conversation(conv_id: str, user_id: str = UserId):
    # 归属过滤在 SQL 里完成；他人对话一律 404（不泄露资源是否存在）
    conv = await conversation_store.get_conversation(conv_id, user_id=user_id)
    if not conv:
        raise HTTPException(status_code=404, detail="对话不存在")
    return ConversationDetailResponse(conversation=ConversationResponse(
        id=conv["id"], user_id=conv.get("user_id", user_id),
        title=conv["title"], created_at=conv["created_at"], updated_at=conv["updated_at"],
        messages=[MessageResponse(
            id=m["id"], role=m["role"], content=m["content"],
            steps=m.get("steps", []) or [], created_at=m["created_at"],
        ) for m in conv.get("messages", [])],
    ))


@router.post(
    "/conversations/{conv_id}/messages",
    response_model=AddMessageResponse,
    summary="Add conversation message",
    description="Appends a message to an owned conversation and optionally auto-titles it. Requires `dashboard`.",
    responses={200: {"description": "Message saved", "content": {"application/json": {"example": {"success": True}}}}},
)
async def add_message(conv_id: str, req: AddMessageRequest, user_id: str = UserId):
    conv = await conversation_store.get_conversation(conv_id, user_id=user_id)
    if not conv:
        # 他人对话 → 404，与"不存在"不可区分
        raise HTTPException(status_code=404, detail="对话不存在")
    try:
        await conversation_store.add_message(
            conv_id, req.role, req.content, req.steps, user_id=user_id
        )
    except ConversationNotOwnedError:
        raise HTTPException(status_code=404, detail="对话不存在")
    if req.auto_title and req.role == "user" and (not conv.get("messages")):
        title = req.content[:30] + ("..." if len(req.content) > 30 else "")
        await conversation_store.update_title(conv_id, title, user_id=user_id)
    return AddMessageResponse()


@router.delete(
    "/conversations/{conv_id}",
    response_model=DeleteResponse,
    summary="Delete conversation",
    description="Logically deletes an owned conversation and its messages. Requires `dashboard`.",
    responses={200: {"description": "Conversation deleted", "content": {"application/json": {"example": {"success": True}}}}},
)
async def delete_conversation(conv_id: str, user_id: str = UserId):
    deleted = await conversation_store.delete_conversation(conv_id, user_id=user_id)
    if not deleted:
        raise HTTPException(status_code=404, detail="对话不存在")
    return DeleteResponse()


# ========== 分析历史 ==========

class SaveAnalysisRequest(BaseModel):
    model_config = {
        "json_schema_extra": {
            "example": {
                "device_code": "DEV-001",
                "device_name": "CNC A1",
                "analysis_type": "spc",
                "result_data": {"capability": {"cpk": 1.21}},
            }
        }
    }
    device_code: str = Field("", max_length=64)
    device_name: str = Field("", max_length=128)
    analysis_type: str = Field(..., pattern="^(spc|energy|capacity|llm)$")
    result_data: dict = Field(default_factory=dict)

    @field_validator("result_data")
    @classmethod
    def _limit_result_data(cls, v):
        import json
        if len(json.dumps(v, ensure_ascii=False, default=str)) > 50_000:
            raise ValueError("result_data 过大（最多 50000 字符）")
        return v

class AnalysisItem(BaseModel):
    id: int
    device_code: str
    device_name: str
    analysis_type: str
    result_data: Any
    created_at: str

class AnalysisListResponse(BaseModel):
    success: bool = True
    analyses: list[AnalysisItem]


@router.post(
    "/analysis",
    summary="Save analysis history",
    description="Saves an analysis result for the JWT user. Requires `dashboard`.",
    responses={200: {"description": "Saved record id", "content": {"application/json": {"example": {"success": True, "id": 1}}}}},
)
async def save_analysis(req: SaveAnalysisRequest, user_id: str = UserId):
    # user_id 一律取自 JWT —— 请求体里的 user_id 字段已移除
    analysis_id = await conversation_store.save_analysis(
        user_id=user_id, device_code=req.device_code,
        device_name=req.device_name, analysis_type=req.analysis_type,
        result_data=req.result_data,
    )
    return {"success": True, "id": analysis_id}


@router.get(
    "/analysis",
    response_model=AnalysisListResponse,
    summary="List analysis history",
    description="Lists the JWT user's analysis history, optionally filtered by type and device. Requires `dashboard`.",
    responses={200: {"description": "Analysis history", "content": {"application/json": {"example": {
        "success": True,
        "analyses": [{"id": 1, "device_code": "DEV-001", "device_name": "CNC A1", "analysis_type": "spc", "result_data": {}, "created_at": "2026-12-22T00:00:00"}],
    }}}}},
)
async def list_analyses(user_id: str = UserId, type: Optional[str] = None, device_code: Optional[str] = None):
    rows = await conversation_store.list_analyses(user_id=user_id, analysis_type=type, device_code=device_code)
    return AnalysisListResponse(analyses=[AnalysisItem(**r) for r in rows])


@router.delete(
    "/analysis/{analysis_id}",
    response_model=DeleteResponse,
    summary="Delete analysis history",
    description="Deletes an owned analysis history record. Requires `dashboard`.",
    responses={200: {"description": "Analysis deleted", "content": {"application/json": {"example": {"success": True}}}}},
)
async def delete_analysis(analysis_id: int, user_id: str = UserId):
    deleted = await conversation_store.delete_analysis(analysis_id=analysis_id, user_id=user_id)
    if not deleted:
        # 归属检查失败 → 404，不区分"不存在"与"非本人"
        raise HTTPException(status_code=404, detail="分析记录不存在")
    return DeleteResponse()