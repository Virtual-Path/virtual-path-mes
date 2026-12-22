"""AI-assisted validation endpoint for basic-data edit forms."""
from __future__ import annotations

import asyncio
import json
import logging
import os
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

import yaml
from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field, field_validator

from src.security import current_user, require_permission, verify_token
from src.services.form_check import ENTITY_TYPES, build_llm_prompt, check_form
from src.services.llm_service import get_llm_service

logger = logging.getLogger(__name__)

config_path = os.path.join(os.path.dirname(__file__), "..", "..", "config.yaml")
try:
    with open(config_path, "r", encoding="utf-8") as f:
        config = yaml.safe_load(f) or {}
except Exception:
    config = {"llm": {"model": "glm-4-flash"}}

llm_service = get_llm_service(config)
router = APIRouter(
    prefix="/api/v1/form-check",
    tags=["AI 表单检查"],
    dependencies=[Depends(require_permission("basic:view"))],
)

MAX_PAYLOAD_CHARS = 6000


class FormCheckIssue(BaseModel):
    field: str
    level: str = Field(..., description="error / warning / info")
    message: str
    suggestion: Optional[str] = None


class FormCheckRequest(BaseModel):
    entity_type: str = Field(..., min_length=1, max_length=40)
    data: Dict[str, Any] = Field(default_factory=dict)
    context: Optional[Dict[str, Any]] = None
    locale: str = Field("zh-CN", max_length=16)
    use_ai_review: bool = Field(True, description="是否在规则检查后追加 LLM 综合建议")

    @field_validator("entity_type")
    @classmethod
    def _supported_entity(cls, value: str) -> str:
        normalized = str(value or "").strip()
        if normalized not in ENTITY_TYPES:
            raise ValueError(f"unsupported entity_type: {normalized}")
        return normalized

    @field_validator("locale")
    @classmethod
    def _normalize_locale(cls, value: str) -> str:
        normalized = str(value or "zh-CN").strip()
        return "en-US" if normalized.lower().startswith("en") else "zh-CN"

    @field_validator("data", "context")
    @classmethod
    def _limit_payload_size(cls, value: Optional[Dict[str, Any]]) -> Optional[Dict[str, Any]]:
        if value is None:
            return value
        try:
            serialized = json.dumps(value, ensure_ascii=False, default=str)
        except (TypeError, ValueError) as exc:
            raise ValueError("payload must be JSON serializable") from exc
        if len(serialized) > MAX_PAYLOAD_CHARS:
            raise ValueError(f"payload exceeds {MAX_PAYLOAD_CHARS} characters")
        return value


class FormCheckResponse(BaseModel):
    success: bool = True
    entity_type: str
    score: int
    status: str
    summary: str
    issues: List[FormCheckIssue] = Field(default_factory=list)
    llm_used: bool = False
    ai_review: Optional[str] = None
    timestamp: datetime


@router.post("/run", response_model=FormCheckResponse)
async def run_form_check(request: FormCheckRequest, payload: Dict[str, Any] = Depends(verify_token)):
    """Run deterministic checks and, when configured, an LLM review."""
    user_id = current_user(payload)
    data = request.data or {}
    context = request.context or {}
    try:
        result = check_form(request.entity_type, data, context, request.locale)
    except ValueError as exc:
        # Should already be rejected by the pydantic validator; keep defense in depth.
        from fastapi import HTTPException
        raise HTTPException(status_code=422, detail=str(exc)) from exc

    ai_review: Optional[str] = None
    llm_used = False
    if request.use_ai_review and llm_service.is_available():
        prompt = build_llm_prompt(
            request.entity_type, data, context, result.get("issues", []), request.locale
        )
        try:
            chat_result = await asyncio.to_thread(llm_service.chat, prompt, None, None, user_id)
            content = chat_result.get("content") if isinstance(chat_result, dict) else None
            if isinstance(chat_result, dict) and chat_result.get("success") and content:
                ai_review = str(content).strip()[:1200]
                llm_used = True
        except Exception as exc:  # pragma: no cover - best-effort enrichment
            logger.warning("LLM form review failed: %s", exc)

    return FormCheckResponse(
        **result,
        llm_used=llm_used,
        ai_review=ai_review,
        timestamp=datetime.now(timezone.utc),
    )
