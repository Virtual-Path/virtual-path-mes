"""ScenarioOrchestrator — M4 AI 方案编排工作流（同步实现，路由层在线程池中调用）。

工作流（一次 ``orchestrate``）：
  1. 读取基础方案（可选 ``base_scenario_id``）。
  2. 通过可插拔 LLM provider 产出候选：
       - 无基础方案：完整 Scenario v1 JSON；
       - 有基础方案：RFC 6902 JSON Patch（仅 add/replace/remove，应用到基础方案）。
     LLM 输出只当作配置数据解析，绝不执行任何生成代码。
  3. 每个候选循环校验 + 修复（共 1 次初始生成 + 最多 ``max_rounds`` 次 LLM 修复）：
       - Schema 闸门（``contracts/sim/schemas/scenario.v1.schema.json``）失败 -> Schema 错误反馈给 LLM；
       - 通过后调用 sim 草稿规则校验（``POST /api/v1/validate``）-> violations 反馈给 LLM。
  4. 生成 ``variants`` 个候选（第 1 个为主候选，其余为 LLM 变体；变体修复用尽仍无效时回退为
     主方案（或基础方案）的副本并换用不同随机种子）。
  5. 有效候选：写入 sim 场景（scenarioId 追加本次运行唯一后缀）→ 提交仿真 → 收集 KPI。
  6. 全部运行完成后调用 sim 对比（≥2 次运行），按 ``scoring`` 模块的确定性公式评分并排名。
  7. 产出推荐方案；可选在 sim 创建快照（标签 ``AI <goal>``）。
  8. 轨迹写入 ``data/orchestrator/runs/<runId>.json`` 并保留在内存供查询。
  9. 审批（独立接口 ``approve_run``）：在轨迹中写入 ``approved`` / ``approvedAt`` / ``approvedBy`` 并原子落盘。

Mock provider 行为（``LLM_PROVIDER=mock``，或测试中 ``LLmService({"llm": {"provider": "mock"}})``）：
  不调用网络，使用内置确定性生成器（基于仓库内的 Scenario v1 示例模板，按 goal 稳定派生
  scenarioId/name/description；变体按 ``1 + 0.1*variantIndex`` 缩放首个工位节拍时间；Patch 模式
  生成 name/description 的 replace/add 操作），相同输入始终得到相同候选，便于测试与演示。
"""
from __future__ import annotations

import copy
import hashlib
import json
import logging
import math
import re
import uuid
from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Any, Callable, Dict, List, Optional, Sequence

from src.orchestrator.errors import (
    JsonOutputError,
    LLMUnavailable,
    PatchRejected,
    SimError,
    SimValidationFailed,
)
from src.orchestrator.schema_gate import SchemaGate, format_schema_errors
from src.orchestrator.scoring import rank_candidates, score_candidates
from src.orchestrator.sim_client import SimClient
from src.orchestrator.store import RunStore, resolve_data_dir, summarize_record, trace_ref_for
from src.orchestrator.tools import OrchestratorToolRegistry

logger = logging.getLogger(__name__)

DEFAULT_SEEDS: List[int] = [101, 102, 103]
VARIANT_SEED_STRIDE = 1009
MAX_TRACE_TEXT = 400
MAX_VARIANTS = 5
MAX_ROUNDS = 5
TERMINAL_FAILED_STATUSES = frozenset({"FAILED", "ERROR", "CANCELLED", "CANCELED", "TIMEOUT"})

_STEP_RECORD = Callable[[str, str, Any, Any, bool, Optional[str]], None]


@dataclass
class _Outcome:
    """单个候选的生成/校验结果。"""

    scenario: Optional[Dict[str, Any]]
    valid: bool
    violations: List[Dict[str, Any]] = field(default_factory=list)
    schemaErrors: List[Dict[str, Any]] = field(default_factory=list)
    patchErrors: List[str] = field(default_factory=list)
    notes: List[str] = field(default_factory=list)
    fallback: bool = False


# ---------------------------------------------------------------------------
# 公共小工具
# ---------------------------------------------------------------------------


def _truncate(value: Any, limit: int = MAX_TRACE_TEXT) -> str:
    text = value if isinstance(value, str) else json.dumps(value, ensure_ascii=False, default=str)
    return text if len(text) <= limit else text[: limit - 1] + "…"


#: 原生 sim KpiAggregate 里的非标量负荷字段（逐工位明细 / 内核告警），不进候选 KPI 卡片
NON_SCALAR_KPI_KEYS = ("stations", "warnings")


def _compact_kpis(kpis: Any) -> Dict[str, Any]:
    """候选对外展示的 KPI 字典：保留全部标量指标，剔除 stations/warnings 明细。"""
    if not isinstance(kpis, dict):
        return {}
    return {key: value for key, value in kpis.items() if key not in NON_SCALAR_KPI_KEYS}


def _extract_json(text: Any) -> Any:
    """从 LLM 输出中提取第一个合法 JSON 值（容忍 ```json 代码块与前后说明文字）。"""
    if not isinstance(text, str) or not text.strip():
        raise JsonOutputError("LLM 输出为空")
    content = text.strip().lstrip("\ufeff")[:200_000]
    candidates: List[str] = [content]
    for match in re.finditer(r"```(?:json|JSON)?\s*(.*?)```", content, re.DOTALL):
        block = match.group(1).strip()
        if block:
            candidates.append(block)
    decoder = json.JSONDecoder()
    for candidate in candidates:
        try:
            return json.loads(candidate)
        except ValueError:
            pass
        for index, char in enumerate(candidate):
            if char not in "{[":
                continue
            try:
                value, _end = decoder.raw_decode(candidate[index:])
                return value
            except ValueError:
                continue
    raise JsonOutputError("LLM 输出不是合法 JSON（只允许输出 JSON 对象或数组）")


def _scale_number(value: float, factor: float) -> float:
    return round(float(value) * factor, 6)


def _scale_distribution(distribution: Any, factor: float) -> Any:
    """按比例缩放分布参数（保持 Scenario v1 约束：非负、stdDev>0）。"""
    if not isinstance(distribution, dict):
        return copy.deepcopy(distribution)
    dist = copy.deepcopy(distribution)
    kind = dist.get("dist")
    if kind == "constant":
        dist["value"] = _scale_number(dist.get("value", 0), factor)
    elif kind == "uniform":
        dist["min"] = _scale_number(dist.get("min", 0), factor)
        dist["max"] = _scale_number(dist.get("max", 0), factor)
    elif kind == "triangular":
        for key in ("min", "mode", "max"):
            dist[key] = _scale_number(dist.get(key, 0), factor)
    elif kind == "normal":
        dist["mean"] = _scale_number(dist.get("mean", 0), factor)
        if "stdDev" in dist:
            dist["stdDev"] = max(0.000001, _scale_number(dist["stdDev"], factor))
        for key in ("min", "max"):
            if key in dist and dist[key] is not None:
                dist[key] = _scale_number(dist[key], factor)
    elif kind == "lognormal":
        # 对数正态：均值参数平移 ln(factor) 等价于整体按 factor 缩放
        dist["mu"] = round(float(dist.get("mu", 0)) + math.log(factor), 6)
    elif kind == "exponential":
        dist["mean"] = max(0.000001, _scale_number(dist.get("mean", 1), factor))
    elif kind == "empirical":
        samples = dist.get("samples")
        if isinstance(samples, list):
            dist["samples"] = [_scale_number(sample, factor) for sample in samples]
    return dist


def _tweak_scenario_for_variant(scenario: Dict[str, Any], variant_index: int) -> Dict[str, Any]:
    """确定性地派生一个变体（mock 生成器/变体回退共用）：改 scenarioId/name/description 并缩放首个工位节拍。"""
    out = copy.deepcopy(scenario)
    scenario_id = str(out.get("scenarioId") or "scn_ai")
    out["scenarioId"] = f"{scenario_id}_v{variant_index + 1}"[:128]
    out["name"] = (str(out.get("name") or "AI 方案") + f" · 变体 {variant_index + 1}")[:200]
    note = f"（变体 {variant_index + 1}：确定性调整节拍与随机种子）"
    description = str(out.get("description") or "")
    if len(description) + len(note) <= 4000:
        out["description"] = description + note
    try:
        station = out["zones"][0]["lines"][0]["stations"][0]
        station["process"]["cycleTime"] = _scale_distribution(
            station["process"]["cycleTime"], 1.0 + 0.1 * variant_index
        )
    except (KeyError, IndexError, TypeError):
        pass
    return out


#: 内置的 Scenario v1 最小合法模板（契约示例文件不可用时的兜底）
_FALLBACK_TEMPLATE: Dict[str, Any] = {
    "schemaVersion": "1.0",
    "scenarioId": "scn_ai_demo",
    "name": "AI 演示方案",
    "description": "内置 Scenario v1 演示模板。",
    "units": {"length": "mm", "time": "s", "upAxis": "Y"},
    "zones": [
        {
            "id": "zone_1",
            "name": "演示车间",
            "lines": [
                {
                    "id": "line_1",
                    "name": "演示线",
                    "stations": [
                        {
                            "id": "st_10",
                            "name": "上料",
                            "modelId": "eq.conveyor.belt@1.0.0",
                            "transform": {"pos": [2000, 0, 3000], "rotY": 0},
                            "footprint": {"size": [2000, 800], "clearance": 500},
                            "process": {"cycleTime": {"dist": "constant", "value": 8}},
                        },
                        {
                            "id": "st_20",
                            "name": "加工",
                            "modelId": "eq.cnc.vmc850@1.2.0",
                            "transform": {"pos": [6000, 0, 3000], "rotY": 0},
                            "footprint": {"size": [2400, 2200], "clearance": 900},
                            "process": {
                                "cycleTime": {"dist": "triangular", "min": 50, "mode": 60, "max": 75}
                            },
                        },
                    ],
                }
            ],
        }
    ],
    "products": [{"id": "p_A", "name": "演示产品", "route": ["st_10", "st_20"]}],
    "orders": [{"id": "wo_1", "productId": "p_A", "qty": 60, "releaseAt": 0, "dueAt": 28800}],
    "shifts": [{"id": "shift_day", "name": "白班", "start": 0, "end": 28800}],
    "simulation": {"horizon": 28800, "warmup": 1800, "seeds": [101, 102, 103], "detail": "standard"},
}


class ScenarioOrchestrator:
    """AI 场景编排器：LLM 只产出配置 JSON / JSON Patch，校验与推演由 sim 确定性完成。"""

    def __init__(
        self,
        llm: Any,
        sim: SimClient,
        gate: Optional[SchemaGate] = None,
        registry: Optional[OrchestratorToolRegistry] = None,
        data_dir: Optional[str] = None,
        *,
        temperature: float = 0.2,
        max_output_tokens: int = 3072,
    ):
        self.llm = llm
        self.sim = sim
        self.gate = gate or SchemaGate()
        self.registry = registry or OrchestratorToolRegistry(sim, self.gate)
        self.store = RunStore(data_dir or resolve_data_dir())
        self.temperature = temperature
        self.max_output_tokens = max_output_tokens

    def close(self) -> None:
        """释放底层 sim HTTP 连接池。"""
        close = getattr(self.sim, "close", None)
        if callable(close):
            close()

    # ------------------------------------------------------------------
    # 查询接口
    # ------------------------------------------------------------------

    def list_runs(self) -> List[Dict[str, Any]]:
        return self.store.list_summaries()

    def get_run(self, run_id: str) -> Optional[Dict[str, Any]]:
        return self.store.get(run_id)

    def approve_run(self, run_id: str, approved_by: str = "unknown") -> Optional[Dict[str, Any]]:
        """审批通过指定运行：写入 ``approved`` / ``approvedAt`` / ``approvedBy`` 并原子落盘。

        返回更新后的运行摘要（``RunStore`` 摘要格式）；运行不存在或 runId 非法时返回 ``None``。
        重复审批幂等：保留首次审批人与时间，仍返回当前摘要。磁盘写入失败时 ``OSError`` 向上
        抛出，内存与磁盘都不会被标记为已审批。
        """
        record = self.store.get(run_id)
        if record is None:
            return None
        if not record.get("approved"):
            updated = copy.deepcopy(record)
            updated["approved"] = True
            updated["approvedAt"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
            updated["approvedBy"] = str(approved_by or "").strip()[:100] or "unknown"
            self.store.save(updated)
            record = updated
        return summarize_record(record)

    # ------------------------------------------------------------------
    # 编排主流程
    # ------------------------------------------------------------------

    def orchestrate(
        self,
        goal: str,
        base_scenario_id: Optional[str] = None,
        variants: int = 2,
        max_rounds: int = 3,
        seeds: Optional[Sequence[int]] = None,
        save_snapshot: bool = False,
        snapshot_label: Optional[str] = None,
    ) -> Dict[str, Any]:
        """执行一次完整编排并返回可序列化结果（同时落盘轨迹）。"""
        goal = (goal or "").strip()
        if not goal:
            raise ValueError("goal 不能为空")
        if isinstance(variants, bool) or not isinstance(variants, int) or not (1 <= variants <= MAX_VARIANTS):
            raise ValueError(f"variants 必须在 1~{MAX_VARIANTS} 之间")
        if isinstance(max_rounds, bool) or not isinstance(max_rounds, int) or not (1 <= max_rounds <= MAX_ROUNDS):
            raise ValueError(f"maxRounds 必须在 1~{MAX_ROUNDS} 之间")
        seed_list: Optional[List[int]] = None
        if seeds is not None:
            seed_list = []
            for value in seeds:
                if isinstance(value, bool) or not isinstance(value, int) or value < 0:
                    raise ValueError("seeds 必须是非负整数列表")
                seed_list.append(value)
            if not seed_list:
                raise ValueError("seeds 不能为空列表，或省略")
        if base_scenario_id is not None:
            base_scenario_id = str(base_scenario_id).strip() or None
        if not self._llm_available():
            raise LLMUnavailable(
                "大模型服务不可用：请配置 LLM_PROVIDER（zhipu/openai/ollama），或使用 LLM_PROVIDER=mock 进行演示"
            )

        run_id = f"orch-{uuid.uuid4().hex[:12]}"
        timestamp = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        trace_ref = trace_ref_for(run_id)
        steps: List[Dict[str, Any]] = []

        def record(
            step_name: str,
            tool: str,
            input_summary: Any,
            output_summary: Any,
            ok: bool = True,
            error: Optional[str] = None,
        ) -> None:
            entry: Dict[str, Any] = {
                "step": len(steps) + 1,
                "stepName": step_name,
                "tool": tool,
                "inputSummary": _truncate(input_summary),
                "outputSummary": _truncate(output_summary),
                "ok": bool(ok),
            }
            if error:
                entry["error"] = _truncate(str(error), MAX_TRACE_TEXT)
            steps.append(entry)

        # ---- 1. 读取基础方案 ----
        base_scenario: Optional[Dict[str, Any]] = None
        if base_scenario_id:
            result = self.registry.invoke("get_scenario", {"scenarioId": base_scenario_id})
            base_scenario = result["scenario"]
            record(
                "load_base_scenario",
                "get_scenario",
                {"scenarioId": base_scenario_id},
                f"scenarioId={base_scenario.get('scenarioId')}, name={base_scenario.get('name')}",
                True,
            )

        mode = "patch" if base_scenario is not None else "generate"
        primary_initial = "patch" if mode == "patch" else "generate"
        repair_task = "repair_patch" if mode == "patch" else "repair_generate"

        # ---- 2/3. 主候选 + 变体候选（生成 -> Schema -> sim 草稿校验 -> LLM 修复）----
        outcomes: List[_Outcome] = []
        primary_outcome = self._produce_candidate(
            index=0,
            total=variants,
            goal=goal,
            base=base_scenario,
            primary_scenario=None,
            primary_patch=None,
            initial_task=primary_initial,
            repair_task=repair_task,
            explicit_seeds=seed_list,
            max_rounds=max_rounds,
            record=record,
        )
        outcomes.append(primary_outcome)

        variant_initial = "variant_patch" if mode == "patch" else "variant_generate"
        for index in range(1, variants):
            outcome = self._produce_candidate(
                index=index,
                total=variants,
                goal=goal,
                base=base_scenario,
                primary_scenario=primary_outcome.scenario if primary_outcome.valid else None,
                primary_patch=None,
                initial_task=variant_initial,
                repair_task=repair_task,
                explicit_seeds=seed_list,
                max_rounds=max_rounds,
                record=record,
            )
            if not outcome.valid:
                fallback_source = (
                    primary_outcome.scenario if primary_outcome.valid else base_scenario
                )
                if fallback_source is not None:
                    fallback = self._fallback_candidate(
                        index=index, source=fallback_source, previous=outcome, record=record
                    )
                    if fallback is not None:
                        outcome = fallback
            outcomes.append(outcome)

        # ---- 4. 运行随机种子：主候选用基础种子，变体逐个偏移 1009 ----
        base_seeds: List[int]
        if seed_list is not None:
            base_seeds = list(seed_list)
        else:
            seed_source: Optional[Dict[str, Any]] = None
            if primary_outcome.scenario and isinstance(primary_outcome.scenario, dict):
                seed_source = primary_outcome.scenario
            elif base_scenario is not None:
                seed_source = base_scenario
            raw_seeds = None
            if seed_source is not None and isinstance(seed_source.get("simulation"), dict):
                raw_seeds = seed_source["simulation"].get("seeds")
            if (
                isinstance(raw_seeds, list)
                and raw_seeds
                and all(isinstance(s, int) and not isinstance(s, bool) and s >= 0 for s in raw_seeds)
            ):
                base_seeds = list(raw_seeds)
            else:
                base_seeds = list(DEFAULT_SEEDS)

        # ---- 5. 有效候选入库、仿真、收集 KPI ----
        candidate_records: List[Dict[str, Any]] = []
        scoring_kpis: List[Dict[str, Any]] = []
        for index, outcome in enumerate(outcomes):
            candidate_seeds = (
                list(base_seeds)
                if index == 0
                else [seed + VARIANT_SEED_STRIDE * index for seed in base_seeds]
            )
            proposed = outcome.scenario if isinstance(outcome.scenario, dict) else None
            full_kpis: Dict[str, Any] = {}
            candidate: Dict[str, Any] = {
                "index": index,
                "scenarioId": proposed.get("scenarioId") if proposed else None,
                "name": proposed.get("name") if proposed else None,
                "valid": bool(outcome.valid),
                "violations": list(outcome.violations),
                "runId": None,
                "kpis": {},
                "score": None,
                "rank": None,
                "seeds": candidate_seeds,
                "notes": list(outcome.notes),
                "fallback": bool(outcome.fallback),
            }
            if outcome.schemaErrors:
                candidate["schemaErrors"] = list(outcome.schemaErrors)
            if outcome.patchErrors:
                candidate["patchErrors"] = list(outcome.patchErrors)

            if outcome.valid and proposed is not None:
                stored = self._store_candidate(run_id, index, proposed, record)
                candidate["scenarioId"] = stored.get("scenarioId")
                candidate["name"] = stored.get("name", candidate["name"])
                sim_input = {"scenarioId": candidate["scenarioId"], "seeds": candidate_seeds}
                try:
                    run_result = self.registry.invoke(
                        "run_simulation",
                        {"scenarioId": candidate["scenarioId"], "seeds": candidate_seeds},
                    )
                except SimError as exc:
                    record(
                        f"run_simulation_candidate_{index + 1}",
                        "run_simulation",
                        sim_input,
                        "simulation call failed",
                        False,
                        str(exc),
                    )
                    raise
                run = run_result.get("run") if isinstance(run_result.get("run"), dict) else {}
                sim_run_id = run_result.get("runId") or run.get("runId")
                candidate["runId"] = sim_run_id
                status = str(run.get("status") or run_result.get("status") or "").upper()
                candidate["runStatus"] = status or None
                kpis = run_result.get("kpis") if isinstance(run_result.get("kpis"), dict) else {}
                record(
                    f"run_simulation_candidate_{index + 1}",
                    "run_simulation",
                    sim_input,
                    f"runId={sim_run_id}, status={status or 'UNKNOWN'}, kpiKeys={sorted(kpis)[:8]}",
                    True,
                )
                if not kpis and sim_run_id and status not in TERMINAL_FAILED_STATUSES:
                    kpi_input = {"runId": sim_run_id}
                    try:
                        kpi_result = self.registry.invoke("get_run_kpis", {"runId": sim_run_id})
                        kpis = (
                            kpi_result.get("kpis")
                            if isinstance(kpi_result.get("kpis"), dict)
                            else {}
                        )
                        record(
                            f"get_run_kpis_candidate_{index + 1}",
                            "get_run_kpis",
                            kpi_input,
                            f"runId={sim_run_id}, kpiKeys={sorted(kpis)[:8]}",
                            True,
                        )
                    except SimError as exc:
                        record(
                            f"get_run_kpis_candidate_{index + 1}",
                            "get_run_kpis",
                            kpi_input,
                            "failed to fetch KPIs",
                            False,
                            str(exc),
                        )
                        candidate["notes"].append(f"get_run_kpis failed: {exc}")
                full_kpis = kpis if isinstance(kpis, dict) else {}
                # 候选对外 KPI 只保留标量指标（stations/warnings 是运行明细，不是 KPI 卡片项）；
                # 评分仍使用完整聚合负载（需要 stations[].oee 推导 OEE、scrapUnits 推导报废率）。
                candidate["kpis"] = _compact_kpis(full_kpis)
                if status in TERMINAL_FAILED_STATUSES:
                    candidate["notes"].append(f"simulation finished with status {status}")
                elif not kpis:
                    candidate["notes"].append("simulation returned no KPI payload")
            candidate_records.append(candidate)
            scoring_kpis.append(full_kpis)

        # ---- 6. 对比运行（≥2 次运行时才调用 sim）----
        run_ids = [c["runId"] for c in candidate_records if c.get("runId")]
        comparison: Any = None
        comparison_error: Optional[str] = None
        if len(run_ids) >= 2:
            compare_input = {"runIds": list(run_ids)}
            try:
                compare_result = self.registry.invoke("compare_runs", {"runIds": run_ids})
                comparison = compare_result.get("comparison")
                record(
                    "compare_runs",
                    "compare_runs",
                    compare_input,
                    f"compared {len(run_ids)} run(s)",
                    True,
                )
            except SimError as exc:
                comparison_error = str(exc)
                record("compare_runs", "compare_runs", compare_input, "comparison failed", False, comparison_error)
        else:
            record(
                "compare_runs",
                "compare_runs",
                {"runIds": run_ids},
                "skipped: fewer than 2 simulated runs",
                True,
            )

        # ---- 7. 确定性评分、排名、推荐 ----
        valid_positions = [i for i, c in enumerate(candidate_records) if c["valid"]]
        recommended: Optional[Dict[str, Any]] = None
        if valid_positions:
            scores = score_candidates([scoring_kpis[i] for i in valid_positions])
            ranks = rank_candidates(scores)
            for position, score, rank in zip(valid_positions, scores, ranks):
                candidate_records[position]["score"] = score
                candidate_records[position]["rank"] = rank
            ranked = [candidate_records[i] for i in valid_positions]
            ranked.sort(key=lambda c: (c["rank"] if c["rank"] is not None else 10**9, c["index"]))
            recommended = copy.deepcopy(ranked[0])
            record(
                "score_candidates",
                "scoring",
                {"candidates": len(valid_positions)},
                (
                    f"scored={len(valid_positions)}, weights=throughput:0.35,onTime:0.25,oee:0.20,"
                    f"leadTime:0.10,scrap:0.10, recommended={recommended['scenarioId']} "
                    f"score={recommended['score']}"
                ),
                True,
            )
        else:
            record(
                "score_candidates",
                "scoring",
                {"candidates": 0},
                "no valid candidates to score",
                False,
                "all candidates failed schema/rule validation",
            )

        # ---- 8. 可选快照（标签 `AI <goal>`；失败不阻断，仅记录）----
        snapshot: Any = None
        snapshot_error: Optional[str] = None
        label = (snapshot_label or f"AI {goal}").strip()[:200] or "AI snapshot"
        if save_snapshot and recommended is not None:
            snapshot_run_ids = [recommended["runId"]] if recommended.get("runId") else None
            snap_input: Dict[str, Any] = {"scenarioId": recommended["scenarioId"], "label": label}
            if snapshot_run_ids:
                snap_input["runIds"] = snapshot_run_ids
            try:
                snap_result = self.registry.invoke(
                    "create_snapshot",
                    {
                        "scenarioId": recommended["scenarioId"],
                        "label": label,
                        "runIds": snapshot_run_ids,
                    },
                )
                snapshot = snap_result.get("snapshot")
                snapshot_id = snapshot.get("snapshotId") if isinstance(snapshot, dict) else None
                record("create_snapshot", "create_snapshot", snap_input, f"snapshotId={snapshot_id}", True)
            except SimError as exc:
                snapshot_error = str(exc)
                record("create_snapshot", "create_snapshot", snap_input, "snapshot creation failed", False, snapshot_error)
        elif save_snapshot:
            record(
                "create_snapshot",
                "create_snapshot",
                {"label": label},
                "skipped: no recommended scenario",
                False,
                "no valid candidate to snapshot",
            )

        # ---- 9. 轨迹持久化 ----
        record_doc: Dict[str, Any] = {
            "runId": run_id,
            "goal": goal,
            "baseScenarioId": base_scenario_id,
            "timestamp": timestamp,
            "llm": self._llm_metadata(),
            "params": {
                "variants": variants,
                "maxRounds": max_rounds,
                "seeds": list(seed_list) if seed_list is not None else None,
                "saveSnapshot": bool(save_snapshot),
            },
            "steps": steps,
            "candidates": candidate_records,
            "comparison": comparison,
            "recommended": recommended,
            "recommendedScenarioId": recommended["scenarioId"] if recommended else None,
            "recommendedRunId": recommended["runId"] if recommended else None,
            "snapshot": snapshot,
            "approved": False,
            "approvedAt": None,
            "approvedBy": None,
            "traceRef": trace_ref,
        }
        if comparison_error:
            record_doc["comparisonError"] = comparison_error
        if snapshot_error:
            record_doc["snapshotError"] = snapshot_error

        record("persist_trace", "trace_store", {"runId": run_id}, trace_ref, True)
        try:
            self.store.save(record_doc)
        except OSError as exc:
            logger.error("编排轨迹写入失败（保留在内存中）: %s", exc)
            record_doc["traceError"] = str(exc)
            steps[-1]["ok"] = False
            steps[-1]["error"] = _truncate(str(exc), MAX_TRACE_TEXT)
            steps[-1]["outputSummary"] = "failed to persist trace; kept in memory only"
            self.store.remember(record_doc)

        return record_doc

    # ------------------------------------------------------------------
    # 候选项生成与修复
    # ------------------------------------------------------------------

    def _produce_candidate(
        self,
        *,
        index: int,
        total: int,
        goal: str,
        base: Optional[Dict[str, Any]],
        primary_scenario: Optional[Dict[str, Any]],
        primary_patch: Optional[List[Any]],
        initial_task: str,
        repair_task: str,
        explicit_seeds: Optional[List[int]],
        max_rounds: int,
        record: _STEP_RECORD,
    ) -> _Outcome:
        patch_mode = initial_task in ("patch", "variant_patch")
        context: Dict[str, Any] = {
            "goal": goal,
            "mode": "patch" if patch_mode else "generate",
            "base": base,
            "primary": primary_scenario,
            "primary_patch": primary_patch,
            "variantIndex": index,
            "variantCount": total,
            "explicit_seeds": list(explicit_seeds) if explicit_seeds else None,
        }
        label = f"candidate_{index + 1}" if index == 0 else f"variant_{index + 1}"
        initial_step = f"generate_{label}"
        llm_tool = "llm.patch" if patch_mode else "llm.generate"

        feedback: Optional[str] = None
        last_output: Optional[str] = None
        scenario: Optional[Dict[str, Any]] = None
        schema_errors: List[Dict[str, Any]] = []
        patch_errors: List[str] = []
        violations: List[Dict[str, Any]] = []
        notes: List[str] = []

        for attempt in range(max_rounds + 1):
            if attempt == 0:
                task = initial_task
                messages = self._initial_messages(task, context)
                gen_step = initial_step
                tool = llm_tool
            else:
                task = repair_task
                messages = self._repair_messages(task, context, feedback or "", last_output, attempt)
                gen_step = f"repair_{label}_round_{attempt}"
                tool = "llm.repair"
            gen_input = {
                "goal": goal[:120],
                "task": task,
                "attempt": attempt,
                "variantIndex": index,
                "mode": context["mode"],
            }
            try:
                content = self._call_llm(task, messages, context)
            except Exception as exc:  # LLM 调用失败 -> 记录反馈并进入下一修复轮
                err = f"LLM 调用失败: {type(exc).__name__}: {exc}"
                record(gen_step, tool, gen_input, "LLM call failed", False, err)
                feedback = err
                last_output = None
                continue

            last_output = content if isinstance(content, str) else str(content)
            try:
                scenario = self._parse_candidate_output(content, patch_mode, base)
            except PatchRejected as exc:
                scenario = None
                patch_errors = list(exc.errors or [str(exc)])
                schema_errors = []
                violations = []
                record(
                    gen_step,
                    tool,
                    gen_input,
                    f"{len(last_output)} chars, JSON Patch rejected",
                    False,
                    patch_errors[0],
                )
                feedback = "JSON Patch 不合法:\n" + "\n".join(f"- {e}" for e in patch_errors)
                continue
            except JsonOutputError as exc:
                scenario = None
                schema_errors = []
                patch_errors = []
                violations = []
                record(gen_step, tool, gen_input, f"{len(last_output)} chars, unparseable output", False, str(exc))
                feedback = str(exc)
                continue

            patch_errors = []
            scenario_id = scenario.get("scenarioId") if isinstance(scenario, dict) else None
            record(
                gen_step,
                tool,
                gen_input,
                f"{len(last_output)} chars, scenarioId={scenario_id}, mode={context['mode']}",
                True,
            )

            # Schema 闸门 + sim 草稿规则校验（validate_scenario 工具内部先 Schema 后 sim）
            validation = self.registry.invoke("validate_scenario", {"scenario": scenario})
            schema_errors = [e for e in (validation.get("schemaErrors") or []) if isinstance(e, dict)]
            violations = [v for v in (validation.get("violations") or []) if isinstance(v, dict)]
            valid = bool(validation.get("valid"))
            val_input = {"scenarioId": scenario_id, "source": "draft"}
            val_step = f"validate_{label}"
            if valid:
                record(
                    val_step,
                    "validate_scenario",
                    val_input,
                    f"valid=true, violations={len(violations)}",
                    True,
                )
                notes.extend(self._warning_notes(violations))
                return _Outcome(scenario=scenario, valid=True, violations=violations, notes=notes)

            if schema_errors:
                feedback = "Scenario v1 JSON Schema 校验失败:\n" + format_schema_errors(schema_errors)
                first = schema_errors[0]
                record(
                    val_step,
                    "validate_scenario",
                    val_input,
                    f"schema invalid ({len(schema_errors)} error(s))",
                    False,
                    f"{first.get('path')}: {first.get('message')}",
                )
            else:
                error_count = sum(
                    1 for v in violations if str(v.get("severity", "error")).lower() == "error"
                )
                feedback = "仿真规则校验未通过（violations）:\n" + self._format_violations(violations)
                record(
                    val_step,
                    "validate_scenario",
                    val_input,
                    f"valid=false, violations={len(violations)} (errors={error_count})",
                    False,
                    f"sim rule validation failed: {error_count} error(s)",
                )

        exhausted = f"still invalid after {max_rounds} repair round(s)"
        if schema_errors:
            notes.append(f"schema validation failed: {exhausted}")
        elif violations:
            notes.append(f"sim rule validation failed: {exhausted}")
        elif patch_errors:
            notes.append(f"JSON Patch rejected: {exhausted}")
        else:
            notes.append(f"LLM output generation failed: {exhausted}")
        return _Outcome(
            scenario=scenario,
            valid=False,
            violations=violations,
            schemaErrors=schema_errors,
            patchErrors=patch_errors,
            notes=notes,
        )

    def _parse_candidate_output(
        self, content: Any, patch_mode: bool, base: Optional[Dict[str, Any]]
    ) -> Dict[str, Any]:
        payload = _extract_json(content)
        if patch_mode:
            if isinstance(payload, list):
                ops = payload
            elif isinstance(payload, dict) and "patch" in payload:
                ops = payload["patch"]
            elif isinstance(payload, dict) and "scenario" in payload:
                raise JsonOutputError(
                    "提供了基础方案时必须输出 JSON Patch（{\"patch\": [...]}），不能输出完整 Scenario"
                )
            else:
                raise JsonOutputError("JSON Patch 输出必须是操作数组或 {\"patch\": [...]}")
            # apply_patch 校验操作白名单/结构/路径并原子应用（base 不被修改）
            return self.gate.apply_patch(base, ops)
        if isinstance(payload, dict) and isinstance(payload.get("scenario"), dict):
            return copy.deepcopy(payload["scenario"])
        if isinstance(payload, dict):
            return copy.deepcopy(payload)
        raise JsonOutputError("Scenario 输出必须是 JSON 对象或 {\"scenario\": {...}}")

    def _fallback_candidate(
        self,
        *,
        index: int,
        source: Dict[str, Any],
        previous: _Outcome,
        record: _STEP_RECORD,
    ) -> Optional[_Outcome]:
        candidate = copy.deepcopy(source)
        info = {"variantIndex": index, "sourceScenarioId": candidate.get("scenarioId")}
        try:
            validation = self.registry.invoke("validate_scenario", {"scenario": candidate})
        except SimError as exc:
            record(
                f"fallback_candidate_{index + 1}",
                "fallback",
                info,
                "fallback validation call failed",
                False,
                str(exc),
            )
            return None
        if not validation.get("valid"):
            record(
                f"fallback_candidate_{index + 1}",
                "fallback",
                info,
                "fallback source did not pass validation",
                False,
                "fallback source invalid",
            )
            return None
        notes = list(previous.notes)
        notes.append("fallback: 变体方案未通过校验，回退复用主方案（运行时使用不同的随机种子）")
        record(
            f"fallback_candidate_{index + 1}",
            "fallback",
            info,
            f"fallback to scenarioId={candidate.get('scenarioId')} with different seeds",
            True,
        )
        return _Outcome(
            scenario=candidate,
            valid=True,
            violations=[v for v in (validation.get("violations") or []) if isinstance(v, dict)],
            notes=notes,
            fallback=True,
        )

    # ------------------------------------------------------------------
    # 存储/仿真辅助
    # ------------------------------------------------------------------

    @staticmethod
    def _stored_scenario_id(original_id: Any, run_id: str, index: int) -> str:
        base = str(original_id or "scn_ai")
        suffix = f"-{run_id.rsplit('-', 1)[-1][-8:]}"
        if index > 0:
            suffix += f"-v{index + 1}"
        if len(suffix) >= 120:  # pragma: no cover - run_id 固定 12 hex，不会触发
            suffix = suffix[-120:]
        room = max(1, 128 - len(suffix))
        return base[:room] + suffix

    def _store_candidate(
        self,
        run_id: str,
        index: int,
        scenario: Dict[str, Any],
        record: _STEP_RECORD,
    ) -> Dict[str, Any]:
        original_id = scenario.get("scenarioId")
        stored_id = self._stored_scenario_id(original_id, run_id, index)
        payload = copy.deepcopy(scenario)
        payload["scenarioId"] = stored_id
        info = {"scenarioId": stored_id, "sourceScenarioId": original_id}
        try:
            stored = self.sim.create_scenario(payload)
        except SimError as exc:
            record(f"create_scenario_candidate_{index + 1}", "create_scenario", info, "create scenario failed", False, str(exc))
            raise
        record(f"create_scenario_candidate_{index + 1}", "create_scenario", info, f"stored scenarioId={stored_id}", True)
        if not isinstance(stored, dict):
            stored = payload
        elif not stored.get("scenarioId"):
            stored = {**stored, "scenarioId": stored_id}
        return stored

    # ------------------------------------------------------------------
    # LLM 调用（可插拔 provider + mock 确定性生成）
    # ------------------------------------------------------------------

    def _llm_available(self) -> bool:
        checker = getattr(self.llm, "is_available", None)
        if callable(checker):
            try:
                return bool(checker())
            except Exception:  # pragma: no cover - 防御性
                return False
        return callable(getattr(self.llm, "_complete", None)) or callable(getattr(self.llm, "chat", None))

    def _llm_metadata(self) -> Dict[str, Any]:
        return {
            "provider": str(getattr(self.llm, "provider", "unknown") or "unknown"),
            "model": str(getattr(self.llm, "model_name", "") or ""),
        }

    def _is_mock_provider(self) -> bool:
        return str(getattr(self.llm, "provider", "") or "").strip().lower() == "mock"

    def _call_llm(self, task: str, messages: List[Dict[str, str]], context: Dict[str, Any]) -> str:
        if self._is_mock_provider():
            return self._mock_completion(task, context)
        complete = getattr(self.llm, "_complete", None)
        if not callable(complete):
            raise LLMUnavailable("当前 LLM provider 未实现 _complete 接口")
        try:
            completion = complete(
                messages, temperature=self.temperature, max_tokens=self.max_output_tokens
            )
        except TypeError:
            # 兼容只接受 messages 的自定义/测试 provider
            completion = complete(messages)
        if isinstance(completion, dict):
            content = completion.get("content")
            return content if isinstance(content, str) else ("" if content is None else str(content))
        return str(completion or "")

    def _mock_template(self, goal: str) -> Dict[str, Any]:
        example = self.gate.examples_dir / "scenario-inspection-line.json"
        scenario: Optional[Dict[str, Any]] = None
        if example.is_file():
            try:
                loaded = json.loads(example.read_text(encoding="utf-8"))
                if isinstance(loaded, dict):
                    scenario = loaded
            except (OSError, ValueError):
                scenario = None
        if scenario is None:
            scenario = copy.deepcopy(_FALLBACK_TEMPLATE)
        digest = hashlib.sha1(goal.encode("utf-8")).hexdigest()[:8]
        scenario["scenarioId"] = f"scn_ai_{digest}"
        scenario["name"] = (f"AI 方案：{goal}" if goal else "AI 方案")[:200]
        scenario["description"] = (
            f"由 AI 编排器（mock 模式）根据需求生成的演示方案：{goal}" if goal else "由 AI 编排器生成的演示方案"
        )[:4000]
        metadata = scenario.get("metadata") if isinstance(scenario.get("metadata"), dict) else {}
        metadata["author"] = "Virtual Path AI Orchestrator (mock)"
        metadata["notes"] = ("Mock deterministic scenario for goal: " + goal)[:4000]
        scenario["metadata"] = metadata
        return scenario

    def _mock_patch_ops(self, base: Dict[str, Any], goal: str, variant_index: int = 0) -> List[Dict[str, Any]]:
        name = (
            f"AI 变体 {variant_index + 1}：{goal}" if variant_index >= 1 else f"AI 方案：{goal}"
        )[:200]
        description = (
            f"由 AI 编排器（mock 模式）根据需求生成：{goal}" if goal else "由 AI 编排器生成的演示方案"
        )[:4000]
        description_op = "replace" if "description" in base else "add"
        ops: List[Dict[str, Any]] = [
            {"op": "replace", "path": "/name", "value": name},
            {"op": description_op, "path": "/description", "value": description},
        ]
        if variant_index >= 1:
            try:
                cycle = base["zones"][0]["lines"][0]["stations"][0]["process"]["cycleTime"]
                ops.append(
                    {
                        "op": "replace",
                        "path": "/zones/0/lines/0/stations/0/process/cycleTime",
                        "value": _scale_distribution(cycle, 1.0 + 0.1 * variant_index),
                    }
                )
            except (KeyError, IndexError, TypeError):
                pass
        return ops

    def _mock_completion(self, task: str, context: Dict[str, Any]) -> str:
        goal = str(context.get("goal") or "")
        variant_index = int(context.get("variantIndex") or 0)
        patch_mode = task in ("patch", "variant_patch") or (
            task == "repair_patch" and context.get("mode") == "patch"
        )
        if patch_mode:
            ops = self._mock_patch_ops(context["base"], goal, variant_index=variant_index)
            return json.dumps({"patch": ops}, ensure_ascii=False)
        primary = context.get("primary")
        if (task == "variant_generate" or task == "repair_generate") and isinstance(primary, dict) and variant_index >= 1:
            scenario = _tweak_scenario_for_variant(primary, variant_index)
        else:
            scenario = self._mock_template(goal)
            if variant_index >= 1:
                scenario = _tweak_scenario_for_variant(scenario, variant_index)
        return json.dumps({"scenario": scenario}, ensure_ascii=False)

    # ------------------------------------------------------------------
    # Prompt 构建
    # ------------------------------------------------------------------

    def _schema_text(self) -> str:
        schema = getattr(self.gate, "schema", None)
        if isinstance(schema, dict):
            try:
                return json.dumps(schema, ensure_ascii=False, separators=(",", ":"))
            except (TypeError, ValueError):
                pass
        return "(Scenario v1 Schema 不可用)"

    def _system_prompt(self) -> str:
        return (
            "你是虚拟路径 MES 的方案编排助手，负责把生产需求转换为虚拟路径仿真器（virtual-path-sim）可执行的 Scenario v1 配置。\n"
            "硬性规则：\n"
            "1. 你只能输出配置 JSON（完整 Scenario v1 对象，或 RFC 6902 JSON Patch），绝不能输出任何可执行代码、脚本、命令。\n"
            "2. 只输出一个 JSON 对象/数组，不要输出解释文字；可以放在 ```json 代码块中。\n"
            "3. Scenario v1 不允许任何 Schema 未声明的字段（additionalProperties=false），必填字段不得缺失。\n"
            "4. 单位固定为 length=mm、time=s、upAxis=Y；scenarioId 必须匹配 ^scn_[A-Za-z0-9][A-Za-z0-9_-]*$。\n"
            "5. JSON Patch 仅允许 add / replace / remove 操作，path 必须是以 / 开头的 JSON Pointer，不允许修改根文档。\n"
            "6. 文本字段使用与需求相同的语言（中文需求用中文）。\n"
            "Scenario v1 JSON Schema（draft 2020-12）：\n"
            + self._schema_text()
        )

    def _initial_messages(self, task: str, context: Dict[str, Any]) -> List[Dict[str, str]]:
        goal = context["goal"]
        variant_index = context["variantIndex"]
        variant_count = context["variantCount"]
        lines: List[str] = []
        if task in ("patch", "variant_patch"):
            lines.append(
                "任务：针对下面的基础方案输出一个 RFC 6902 JSON Patch（只允许 add/replace/remove），"
                "Patch 会原子地应用到基础方案上，应用结果必须完整通过 Scenario v1 Schema 校验。不要输出完整方案。"
            )
            if task == "variant_patch":
                lines.append(
                    f"这是第 {variant_index + 1}/{variant_count} 个备选方案，请在与主方案不同的方向上调整"
                    "（例如节拍、缓冲区容量、班次或物流连接），保持同一需求目标。"
                )
            lines.append(f"需求：{goal}")
            lines.append("基础方案（Patch 应用对象）：\n" + json.dumps(context.get("base"), ensure_ascii=False))
            lines.append('输出格式：{"patch": [{"op": "replace", "path": "/name", "value": "..."}]}')
        else:
            if task == "variant_generate":
                lines.append("任务：输出一份完整的 Scenario v1 备选方案。")
                lines.append(
                    f"这是第 {variant_index + 1}/{variant_count} 个备选方案，请与主方案形成可比较的差异"
                    "（例如调整节拍、缓冲区容量或班次等），同时保持同一需求目标。"
                )
                lines.append(f"需求：{goal}")
                primary = context.get("primary")
                if isinstance(primary, dict):
                    lines.append("主方案：\n" + json.dumps(primary, ensure_ascii=False))
            else:
                lines.append("任务：根据需求从零生成一份完整、可通过 Schema 与规则校验的 Scenario v1 方案。")
                lines.append(f"需求：{goal}")
            if context.get("explicit_seeds"):
                lines.append(
                    f"提示：仿真运行时将使用随机种子 {context['explicit_seeds']}，"
                    "但方案的 simulation.seeds 仍必须给出至少一个非负整数种子。"
                )
            lines.append('输出格式：{"scenario": { ...完整 Scenario v1... }}')
        return [
            {"role": "system", "content": self._system_prompt()},
            {"role": "user", "content": "\n".join(lines)},
        ]

    def _repair_messages(
        self,
        task: str,
        context: Dict[str, Any],
        feedback: str,
        last_output: Optional[str],
        attempt: int,
    ) -> List[Dict[str, str]]:
        patch_mode = task == "repair_patch"
        variant_index = context["variantIndex"]
        lines: List[str] = [
            f"上一轮输出未通过校验（第 {attempt} 次修复）。请根据校验反馈修正后重新输出完整 JSON。",
            f"需求：{context['goal']}",
        ]
        if variant_index >= 1:
            lines.append(f"这是第 {variant_index + 1}/{context['variantCount']} 个备选方案。")
        if patch_mode:
            lines.append("输出必须是应用到下面基础方案上的 RFC 6902 JSON Patch（仅 add/replace/remove，path 为 JSON Pointer）。")
            lines.append("基础方案：\n" + json.dumps(context.get("base"), ensure_ascii=False))
            lines.append('输出格式：{"patch": [...]}')
        else:
            lines.append("输出必须是完整的 Scenario v1 JSON 对象，不要只输出修改片段。")
            lines.append('输出格式：{"scenario": {...}}')
        previous = (last_output or "")[:3000]
        lines.append("上一轮输出（截断）：\n" + (previous if previous else "（无有效输出）"))
        lines.append("校验反馈：\n" + (feedback or "（无）"))
        return [
            {"role": "system", "content": self._system_prompt()},
            {"role": "user", "content": "\n".join(lines)},
        ]

    # ------------------------------------------------------------------
    # 校验反馈格式化
    # ------------------------------------------------------------------

    @staticmethod
    def _format_violations(violations: Sequence[Any]) -> str:
        lines: List[str] = []
        for item in violations:
            if not isinstance(item, dict):
                lines.append(f"- {item}")
                continue
            severity = item.get("severity", "error")
            code = item.get("code", "UNKNOWN")
            entities = item.get("entityIds") or []
            message = item.get("message", "")
            hint = item.get("fixHint") or ""
            line = f"- [{severity}] {code}"
            if entities:
                line += f" entities={list(entities)}"
            line += f": {message}"
            if hint:
                line += f" | 修复建议: {hint}"
            lines.append(line)
        return "\n".join(lines) if lines else "- （无详细违规信息）"

    @staticmethod
    def _warning_notes(violations: Sequence[Dict[str, Any]]) -> List[str]:
        notes: List[str] = []
        for item in violations:
            severity = str(item.get("severity", "error")).lower()
            if severity in ("warning", "info"):
                notes.append(
                    f"{severity}: {item.get('code', 'UNKNOWN')} - {str(item.get('message', ''))[:200]}"
                )
        return notes
