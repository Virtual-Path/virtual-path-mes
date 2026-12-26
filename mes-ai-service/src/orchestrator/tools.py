"""编排器工具注册表 — 暴露给 LLM function-calling 的仿真/校验工具。

工具列表（8 个）：
  get_scenario       读取已存储场景
  validate_scenario  Schema 闸门 + sim 草稿/已存规则校验（或对 base 应用 patch 后校验）
  propose_scenario   仅做 Schema 校验，不写 sim
  propose_patch      仅做 JSON Patch 应用 + Schema 校验，不写 sim
  run_simulation     在 sim 上创建并运行仿真（提交 + 可选轮询）
  get_run_kpis       查询运行状态与 KPI
  compare_runs       多次运行对比
  create_snapshot    为场景创建快照

约定：
  - ``invoke(name, args)`` 直接调用处理器，sim 异常（SimUnavailable/SimNotFound/...）向上抛出，
    供编排工作流区分「服务不可用（503）」与「校验失败」。
  - ``execute(name, args)`` 为 LLM function-calling 入口，永不抛异常，统一返回
    ``{"success": bool, ...}``；编排器本身不走 ``execute``。
"""
from __future__ import annotations

import copy
import logging
from typing import Any, Callable, Dict, List, Optional

from src.orchestrator.errors import (
    OrchestratorError,
    PatchRejected,
    SimError,
    SimNotFound,
    SimRequestError,
    SimUnavailable,
    SimValidationFailed,
    ToolNotFound,
)
from src.orchestrator.schema_gate import SchemaGate
from src.orchestrator.sim_client import SimClient

logger = logging.getLogger(__name__)

TOOL_DEFINITIONS: List[Dict[str, Any]] = [
    {
        "type": "function",
        "function": {
            "name": "get_scenario",
            "description": "读取仿真服务中已存储的 Scenario v1 场景配置。",
            "parameters": {
                "type": "object",
                "properties": {
                    "scenarioId": {"type": "string", "description": "场景 ID，例如 scn_machining_cell"},
                },
                "required": ["scenarioId"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "validate_scenario",
            "description": (
                "校验场景：先过 Scenario v1 JSON Schema 闸门，再调用 sim 草稿规则校验（POST /api/v1/validate）；"
                "也可传入已存 scenarioId 或对 base 场景应用 JSON Patch（仅 add/replace/remove）后校验。"
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "scenario": {"type": "object", "description": "待校验的完整 Scenario v1 对象"},
                    "scenarioId": {"type": "string", "description": "已存储场景 ID（校验存储版本或作为 patch 的 base）"},
                    "patch": {
                        "type": "array",
                        "description": "RFC 6902 JSON Patch（仅 add/replace/remove）",
                        "items": {"type": "object"},
                    },
                },
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "propose_scenario",
            "description": "提交一份完整 Scenario v1 候选配置并执行 Schema 校验（只校验，不写入仿真服务）。",
            "parameters": {
                "type": "object",
                "properties": {
                    "scenario": {"type": "object", "description": "候选 Scenario v1 对象"},
                },
                "required": ["scenario"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "propose_patch",
            "description": (
                "对基础场景（base 或已存 scenarioId）应用 JSON Patch（仅 add/replace/remove）并执行 Schema 校验；"
                "只校验，不写入仿真服务。"
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "patch": {
                        "type": "array",
                        "description": "RFC 6902 JSON Patch 操作数组",
                        "items": {"type": "object"},
                    },
                    "scenarioId": {"type": "string", "description": "基础场景 ID"},
                    "base": {"type": "object", "description": "基础场景对象（与 scenarioId 二选一）"},
                },
                "required": ["patch"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "run_simulation",
            "description": "为已存储场景提交仿真运行并返回 runId、状态与 KPI。",
            "parameters": {
                "type": "object",
                "properties": {
                    "scenarioId": {"type": "string", "description": "场景 ID"},
                    "seeds": {
                        "type": "array",
                        "items": {"type": "integer", "minimum": 0},
                        "description": "随机种子列表（可选）",
                    },
                    "detail": {"type": "string", "enum": ["minimal", "standard", "full"]},
                },
                "required": ["scenarioId"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_run_kpis",
            "description": "按 runId 查询仿真运行状态与 KPI。",
            "parameters": {
                "type": "object",
                "properties": {
                    "runId": {"type": "string", "description": "仿真运行 ID"},
                },
                "required": ["runId"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "compare_runs",
            "description": "对比多次仿真运行的 KPI（POST /api/v1/comparisons）。",
            "parameters": {
                "type": "object",
                "properties": {
                    "runIds": {
                        "type": "array",
                        "items": {"type": "string"},
                        "minItems": 1,
                        "description": "要对比的运行 ID 列表",
                    },
                },
                "required": ["runIds"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "create_snapshot",
            "description": "为场景创建快照（可关联一次仿真运行）。",
            "parameters": {
                "type": "object",
                "properties": {
                    "scenarioId": {"type": "string", "description": "场景 ID"},
                    "label": {"type": "string", "description": "快照标签"},
                    "runIds": {
                        "type": "array",
                        "items": {"type": "string"},
                        "description": "关联的运行 ID 列表（可选）",
                    },
                },
                "required": ["scenarioId", "label"],
            },
        },
    },
]


def _require_str(args: Dict[str, Any], key: str) -> str:
    value = args.get(key)
    if not isinstance(value, str) or not value.strip():
        raise ValueError(f"缺少字符串参数 {key}")
    return value.strip()


def _optional_run_ids(args: Dict[str, Any]) -> Optional[List[str]]:
    raw = args.get("runIds")
    if raw is None:
        return None
    if not isinstance(raw, list) or not all(isinstance(item, str) and item.strip() for item in raw):
        raise ValueError("runIds 必须是字符串数组")
    return [item.strip() for item in raw]


class OrchestratorToolRegistry:
    """编排器工具注册表（LLM tool schema + 同步处理器）。"""

    def __init__(self, sim: SimClient, gate: Optional[SchemaGate] = None):
        self.sim = sim
        self.gate = gate or SchemaGate()
        self._handlers: Dict[str, Callable[[Dict[str, Any]], Dict[str, Any]]] = {
            "get_scenario": self._get_scenario,
            "validate_scenario": self._validate_scenario,
            "propose_scenario": self._propose_scenario,
            "propose_patch": self._propose_patch,
            "run_simulation": self._run_simulation,
            "get_run_kpis": self._get_run_kpis,
            "compare_runs": self._compare_runs,
            "create_snapshot": self._create_snapshot,
        }

    # ---------- introspection ----------

    def definitions(self) -> List[Dict[str, Any]]:
        """OpenAI function-calling 风格的工具 schema（深拷贝，防外部修改）。"""
        return copy.deepcopy(TOOL_DEFINITIONS)

    def names(self) -> List[str]:
        return list(self._handlers)

    def has_tool(self, name: str) -> bool:
        return name in self._handlers

    # ---------- entry points ----------

    def invoke(self, name: str, args: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
        """调用处理器并让异常向上抛出（编排工作流使用）。"""
        handler = self._handlers.get(name)
        if handler is None:
            raise ToolNotFound(f"未知工具: {name}")
        return handler(dict(args or {}))

    def execute(self, name: str, args: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
        """LLM function-calling 入口：捕获全部异常并规范化返回 ``{success: bool, ...}``。"""
        try:
            result = self.invoke(name, args)
            if isinstance(result, dict):
                result.setdefault("success", True)
                return result
            return {"success": True, "result": result}
        except ToolNotFound as exc:
            return {"success": False, "error": str(exc), "errorType": "tool_not_found"}
        except SimNotFound as exc:
            return {"success": False, "error": str(exc), "errorType": "not_found"}
        except SimValidationFailed as exc:
            return {
                "success": False,
                "error": str(exc),
                "errorType": "validation_failed",
                "violations": list(exc.violations),
            }
        except SimUnavailable as exc:
            return {"success": False, "error": str(exc), "errorType": "unavailable"}
        except SimRequestError as exc:
            return {"success": False, "error": str(exc), "errorType": "sim_request_error"}
        except SimError as exc:
            return {"success": False, "error": str(exc), "errorType": "sim_error"}
        except PatchRejected as exc:
            return {
                "success": False,
                "error": str(exc),
                "errorType": "patch_rejected",
                "patchErrors": list(exc.errors),
            }
        except (ValueError, OrchestratorError) as exc:
            return {"success": False, "error": str(exc), "errorType": "invalid_arguments"}
        except Exception:  # pragma: no cover - 防御性兜底
            logger.exception("编排器工具 %s 执行异常", name)
            return {"success": False, "error": "工具执行失败", "errorType": "internal_error"}

    # ---------- handlers ----------

    def _get_scenario(self, args: Dict[str, Any]) -> Dict[str, Any]:
        scenario_id = _require_str(args, "scenarioId")
        return {"success": True, "scenario": self.sim.get_scenario(scenario_id)}

    def _validate_scenario(self, args: Dict[str, Any]) -> Dict[str, Any]:
        scenario = args.get("scenario")
        scenario_id = args.get("scenarioId")
        patch = args.get("patch")

        if patch is not None:
            if scenario is not None:
                if not isinstance(scenario, dict):
                    return {
                        "success": True,
                        "valid": False,
                        "violations": [],
                        "schemaErrors": [{"path": "$", "message": "scenario 必须是 JSON 对象"}],
                        "patchErrors": [],
                        "source": "patch",
                    }
                base = scenario
            else:
                if not isinstance(scenario_id, str) or not scenario_id.strip():
                    return {
                        "success": True,
                        "valid": False,
                        "violations": [],
                        "schemaErrors": [],
                        "patchErrors": ["应用 patch 时必须提供 scenario 或 scenarioId"],
                        "source": "patch",
                    }
                base = self.sim.get_scenario(scenario_id.strip())
            patched, schema_errors, patch_errors = self.gate.validate_patch(base, patch)
            if patch_errors:
                return {
                    "success": True,
                    "valid": False,
                    "violations": [],
                    "schemaErrors": [],
                    "patchErrors": patch_errors,
                    "source": "patch",
                }
            if schema_errors:
                return {
                    "success": True,
                    "valid": False,
                    "violations": [],
                    "schemaErrors": schema_errors,
                    "patchErrors": [],
                    "source": "patch",
                }
            return self._validate_draft_with_sim(patched) | {"source": "patch", "patchedScenario": patched}

        if scenario is not None:
            if not isinstance(scenario, dict):
                return {
                    "success": True,
                    "valid": False,
                    "violations": [],
                    "schemaErrors": [{"path": "$", "message": "scenario 必须是 JSON 对象"}],
                    "patchErrors": [],
                    "source": "draft",
                }
            return self._validate_draft_with_sim(scenario)

        if isinstance(scenario_id, str) and scenario_id.strip():
            result = self.sim.validate_stored(scenario_id.strip(), raise_on_invalid=False)
            return {
                "success": True,
                "valid": bool(result.get("valid")),
                "violations": list(result.get("violations") or []),
                "schemaErrors": [],
                "patchErrors": [],
                "source": "stored",
                "validation": result,
            }
        raise ValueError("validate_scenario 需要 scenario、scenarioId 或 patch")

    def _validate_draft_with_sim(self, scenario: Dict[str, Any]) -> Dict[str, Any]:
        schema_errors = self.gate.validate_scenario(scenario)
        if schema_errors:
            return {
                "success": True,
                "valid": False,
                "violations": [],
                "schemaErrors": schema_errors,
                "patchErrors": [],
                "source": "draft",
            }
        result = self.sim.validate_draft(scenario, raise_on_invalid=False)
        return {
            "success": True,
            "valid": bool(result.get("valid")),
            "violations": list(result.get("violations") or []),
            "schemaErrors": [],
            "patchErrors": [],
            "source": "draft",
            "validation": result,
        }

    def _propose_scenario(self, args: Dict[str, Any]) -> Dict[str, Any]:
        scenario = args.get("scenario")
        if not isinstance(scenario, dict):
            errors = [{"path": "$", "message": "scenario 必须是 JSON 对象"}]
        else:
            errors = self.gate.validate_scenario(scenario)
        return {
            "success": True,
            "valid": not errors,
            "schemaErrors": errors,
            "patchErrors": [],
            "scenario": scenario,
        }

    def _propose_patch(self, args: Dict[str, Any]) -> Dict[str, Any]:
        patch = args.get("patch")
        base = args.get("base")
        scenario_id = args.get("scenarioId")
        if base is None:
            if not isinstance(scenario_id, str) or not scenario_id.strip():
                return {
                    "success": True,
                    "valid": False,
                    "schemaErrors": [],
                    "patchErrors": ["propose_patch 需要 base 或 scenarioId"],
                    "patchedScenario": None,
                }
            base = self.sim.get_scenario(scenario_id.strip())
        elif not isinstance(base, dict):
            return {
                "success": True,
                "valid": False,
                "schemaErrors": [],
                "patchErrors": ["base 必须是 JSON 对象"],
                "patchedScenario": None,
            }
        patched, schema_errors, patch_errors = self.gate.validate_patch(base, patch)
        return {
            "success": True,
            "valid": patched is not None and not schema_errors and not patch_errors,
            "schemaErrors": schema_errors,
            "patchErrors": patch_errors,
            "patchedScenario": patched,
            "baseScenarioId": scenario_id.strip() if isinstance(scenario_id, str) else None,
        }

    def _run_simulation(self, args: Dict[str, Any]) -> Dict[str, Any]:
        scenario_id = _require_str(args, "scenarioId")
        seeds = args.get("seeds")
        if seeds is not None:
            if not isinstance(seeds, list) or any(
                isinstance(s, bool) or not isinstance(s, int) or s < 0 for s in seeds
            ):
                raise ValueError("seeds 必须是非负整数数组")
        detail = args.get("detail")
        if detail is not None and detail not in ("minimal", "standard", "full"):
            raise ValueError("detail 必须是 minimal / standard / full 之一")
        run = self.sim.run_simulation(scenario_id, seeds=seeds, detail=detail)
        return {
            "success": True,
            "run": run,
            "runId": run.get("runId"),
            "status": run.get("status"),
            "kpis": run.get("kpis") if isinstance(run.get("kpis"), dict) else {},
        }

    def _get_run_kpis(self, args: Dict[str, Any]) -> Dict[str, Any]:
        run_id = _require_str(args, "runId")
        run = self.sim.get_run(run_id)
        return {
            "success": True,
            "runId": run.get("runId", run_id),
            "status": run.get("status"),
            "kpis": run.get("kpis") if isinstance(run.get("kpis"), dict) else {},
            "run": run,
        }

    def _compare_runs(self, args: Dict[str, Any]) -> Dict[str, Any]:
        raw = args.get("runIds")
        if not isinstance(raw, list) or not raw or not all(isinstance(item, str) and item.strip() for item in raw):
            raise ValueError("runIds 必须是非空字符串数组")
        comparison = self.sim.compare_runs([item.strip() for item in raw])
        return {"success": True, "comparison": comparison}

    def _create_snapshot(self, args: Dict[str, Any]) -> Dict[str, Any]:
        scenario_id = _require_str(args, "scenarioId")
        label = _require_str(args, "label")
        run_ids = _optional_run_ids(args)
        snapshot = self.sim.create_snapshot(scenario_id, label, run_ids=run_ids)
        return {"success": True, "snapshot": snapshot}
