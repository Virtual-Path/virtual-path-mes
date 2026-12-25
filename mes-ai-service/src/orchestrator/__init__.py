"""AI 方案编排器（M4）— Scenario v1 编排、校验、仿真、评分与轨迹持久化。

模块划分：
  - ``errors``      异常体系（映射到路由层 HTTP 状态码）
  - ``schema_gate`` Scenario v1 JSON Schema 闸门 + RFC 6902 JSON Patch 安全应用
  - ``sim_client``  仿真服务（virtual-path-sim）HTTP 客户端
  - ``scoring``     确定性 KPI 评分与排序
  - ``tools``       LLM function-calling 工具注册表
  - ``store``       运行记录（内存）与轨迹文件持久化
  - ``orchestrator`` ``ScenarioOrchestrator`` 编排工作流
"""
from src.orchestrator.errors import (
    JsonOutputError,
    LLMUnavailable,
    OrchestratorError,
    PatchRejected,
    SchemaContractError,
    SimError,
    SimNotFound,
    SimRequestError,
    SimUnavailable,
    SimValidationFailed,
    ToolNotFound,
)

__all__ = [
    "JsonOutputError",
    "LLMUnavailable",
    "OrchestratorError",
    "PatchRejected",
    "SchemaContractError",
    "SimError",
    "SimNotFound",
    "SimRequestError",
    "SimUnavailable",
    "SimValidationFailed",
    "ToolNotFound",
]
