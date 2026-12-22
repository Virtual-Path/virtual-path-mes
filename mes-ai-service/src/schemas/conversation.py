"""对话历史数据模型"""
from pydantic import BaseModel, Field
from typing import Optional, List, Dict, Any
from datetime import datetime


class MessageResponse(BaseModel):
    id: int
    role: str
    content: str
    steps: List[Dict[str, Any]] = Field(default_factory=list, max_length=50)
    created_at: str


class ConversationResponse(BaseModel):
    id: str
    user_id: str
    title: str
    created_at: str
    updated_at: str
    messages: List[MessageResponse] = Field(default_factory=list, max_length=5000)


class ConversationListItem(BaseModel):
    id: str
    title: str
    created_at: str
    updated_at: str


class ConversationListResponse(BaseModel):
    success: bool = True
    conversations: List[ConversationListItem]


class ConversationDetailResponse(BaseModel):
    success: bool = True
    conversation: ConversationResponse


class CreateConversationRequest(BaseModel):
    model_config = {"json_schema_extra": {"example": {"title": "Production review"}}}
    title: str = Field("新对话", min_length=1, max_length=100)


class CreateConversationResponse(BaseModel):
    success: bool = True
    conversation: ConversationListItem


class AddMessageRequest(BaseModel):
    model_config = {
        "json_schema_extra": {
            "example": {"role": "user", "content": "Summarize today's production", "auto_title": True}
        }
    }
    role: str = Field(..., pattern="^(user|assistant)$")
    # 之前 content 无上限，一条 10MB 消息就能撑爆请求与存储
    content: str = Field(..., min_length=1, max_length=20_000)
    steps: Optional[List[Dict[str, Any]]] = Field(None, max_length=50)
    auto_title: bool = Field(True, description="根据首条用户消息自动生成标题")


class AddMessageResponse(BaseModel):
    success: bool = True


class DeleteResponse(BaseModel):
    success: bool = True
