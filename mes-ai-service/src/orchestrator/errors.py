"""编排器异常体系。

路由层按异常类型映射 HTTP 状态码：
  SimUnavailable       -> 503
  SimNotFound          -> 404
  SimValidationFailed  -> 422（携带 violations）
  SimRequestError      -> 502
  LLMUnavailable       -> 503
"""
from __future__ import annotations

from typing import Any, Dict, List, Optional


class OrchestratorError(RuntimeError):
    """编排器异常基类。``status_code`` 供路由层映射使用。"""

    status_code = 500

    def __init__(self, message: str, *, detail: Optional[str] = None):
        super().__init__(message)
        self.detail = detail or ""


class LLMUnavailable(OrchestratorError):
    """未配置可用的 LLM provider。"""

    status_code = 503


class JsonOutputError(OrchestratorError):
    """LLM 输出不是合法 JSON 或结构不符合约定。"""

    status_code = 422


class SchemaContractError(OrchestratorError):
    """Scenario v1 Schema 契约缺失或损坏。"""

    status_code = 500


class PatchRejected(OrchestratorError):
    """JSON Patch 结构非法、包含不允许的操作或路径无法应用。"""

    status_code = 422

    def __init__(self, message: str, *, errors: Optional[List[str]] = None):
        super().__init__(message)
        self.errors: List[str] = list(errors) if errors else [message]


class ToolNotFound(OrchestratorError):
    """调用了未注册的工具。"""

    status_code = 400


class SimError(OrchestratorError):
    """仿真服务调用失败基类。"""

    status_code = 502

    def __init__(
        self,
        message: str,
        *,
        detail: Optional[str] = None,
        upstream_status: Optional[int] = None,
    ):
        super().__init__(message, detail=detail)
        self.upstream_status = upstream_status


class SimUnavailable(SimError):
    """仿真服务不可达、超时、5xx 或返回非法响应 -> 503。"""

    status_code = 503


class SimNotFound(SimError):
    """仿真服务资源不存在 -> 404。"""

    status_code = 404

    def __init__(
        self,
        message: str,
        *,
        resource: str = "资源",
        resource_id: Optional[str] = None,
        detail: Optional[str] = None,
        upstream_status: Optional[int] = 404,
    ):
        super().__init__(message, detail=detail, upstream_status=upstream_status)
        self.resource = resource
        self.resource_id = resource_id


class SimValidationFailed(SimError):
    """场景被 sim 拒绝或规则校验未通过 -> 422，携带 violations。"""

    status_code = 422

    def __init__(
        self,
        message: str,
        *,
        violations: Optional[List[Dict[str, Any]]] = None,
        result: Optional[Dict[str, Any]] = None,
        detail: Optional[str] = None,
        upstream_status: Optional[int] = 422,
    ):
        super().__init__(message, detail=detail, upstream_status=upstream_status)
        self.violations: List[Dict[str, Any]] = list(violations or [])
        self.result = result


class SimRequestError(SimError):
    """其他 4xx（如 409 冲突）-> 502。"""

    status_code = 502
