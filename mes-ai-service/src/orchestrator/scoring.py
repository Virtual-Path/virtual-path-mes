"""确定性方案评分与排序（不依赖 LLM，纯函数）。

评分公式（0~100）：
  对每个通过校验并完成仿真的候选方案，从 KPI 中抽取 5 项指标；缺失的指标不参与计算，
  权重在可用指标之间重新归一化：

    | 指标 | 权重 | 单项得分 |
    |------|------|----------|
    | throughput（吞吐量） | 0.35 | throughput_i / max_j(throughput_j) |
    | on_time_delivery（准时交付率，0~1） | 0.25 | clip(rate, 0, 1) |
    | oee（设备综合效率，0~1） | 0.20 | clip(oee, 0, 1) |
    | avg_lead_time（平均提前期，秒，越低越好） | 0.10 | min_j(lead_j) / lead_i（lead_i<=0 记 1.0） |
    | scrap_rate（报废率，0~1，越低越好） | 0.10 | 1 - clip(scrap, 0, 1) |

    score = 100 * Σ(weight_k * value_k) / Σ(weight_k)   （四舍五入到 2 位小数）

  * 所有候选都没有可识别 KPI 时得分为 0.0。
  * 排序：score 降序；分数相同按候选序号升序（rank 从 1 开始）。
  * KPI 键名兼容常见别名（如 throughputUnits / throughputPerHour / onTimeRate /
    leadTimeAvgSec / averageOee 等）；0~1 指标若以百分数（1 < v <= 100）给出会自动除以 100。
  * 原生 sim 聚合 KPI（``KpiAggregate``）没有直接给出 oee / scrapRate 时：
      - oee = ``stations[].oee`` 的算术平均（逐工位 OEE）；
      - scrapRate = ``scrapUnits / (throughputUnits + scrapUnits)``（两项都存在时）。
"""
from __future__ import annotations

from typing import Any, Dict, List, Optional, Sequence, Tuple

WEIGHTS: Dict[str, float] = {
    "throughput": 0.35,
    "on_time_delivery": 0.25,
    "oee": 0.20,
    "avg_lead_time": 0.10,
    "scrap_rate": 0.10,
}

_KPI_CONTAINERS: Tuple[Optional[str], ...] = (None, "summary", "aggregate", "overall", "kpis")

_KPI_ALIASES: Dict[str, Tuple[str, ...]] = {
    "throughput": (
        "throughput",
        "throughputUnits",
        "throughputPerHour",
        "output",
        "unitsCompleted",
        "completedUnits",
        "completedQty",
        "finishedJobs",
    ),
    "on_time_delivery": (
        "onTimeDeliveryRate",
        "onTimeDelivery",
        "onTimeRate",
        "dueDateCompliance",
        "deliveryRate",
        "deliveryCompliance",
        "otd",
    ),
    "oee": ("oee", "averageOee", "avgOee", "meanOee"),
    "avg_lead_time": (
        "avgLeadTime",
        "averageLeadTime",
        "meanLeadTime",
        "leadTimeAvgSec",
        "leadTime",
        "avgFlowTime",
        "averageFlowTime",
        "avgCycleTimeSeconds",
    ),
    "scrap_rate": ("scrapRate", "scrapRatio", "defectRate", "scrap"),
}

_OEE_COMPONENT_ALIASES: Dict[str, Tuple[str, ...]] = {
    "availability": ("availability", "availabilityRate"),
    "performance": ("performance", "performanceRate"),
    "quality": ("quality", "qualityRate", "yieldRate", "firstPassYield"),
}


def _as_number(value: Any) -> Optional[float]:
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, (int, float)):
        return float(value)
    if isinstance(value, str):
        try:
            return float(value.strip())
        except ValueError:
            return None
    return None


def _lookup(kpis: Any, aliases: Sequence[str]) -> Optional[float]:
    if not isinstance(kpis, dict):
        return None
    for container in _KPI_CONTAINERS:
        source: Any = kpis if container is None else kpis.get(container)
        if not isinstance(source, dict):
            continue
        for alias in aliases:
            if alias in source:
                number = _as_number(source.get(alias))
                if number is not None:
                    return number
    return None


def _normalize_ratio(value: Optional[float]) -> Optional[float]:
    """把 0~1 比率统一为 0~1；百分数形式（1 < v <= 100）除以 100。"""
    if value is None:
        return None
    if 1.0 < value <= 100.0:
        return value / 100.0
    return value


def _mean_station_oee(kpis: Any) -> Optional[float]:
    """从 sim 聚合 KPI 的 ``stations[].oee`` 推导整线 OEE（逐工位 OEE 的算术平均）。"""
    if not isinstance(kpis, dict):
        return None
    for container in _KPI_CONTAINERS:
        source: Any = kpis if container is None else kpis.get(container)
        if not isinstance(source, dict):
            continue
        stations = source.get("stations")
        if not isinstance(stations, list):
            continue
        values = [
            value
            for value in (_as_number(s.get("oee")) for s in stations if isinstance(s, dict))
            if value is not None
        ]
        if values:
            return sum(values) / len(values)
    return None


def _derived_scrap_rate(kpis: Any) -> Optional[float]:
    """sim 聚合 KPI 只给出 scrapUnits / throughputUnits 时推导报废率。"""
    scrap = _lookup(kpis, ("scrapUnits",))
    throughput = _lookup(kpis, _KPI_ALIASES["throughput"])
    if scrap is None or throughput is None:
        return None
    total = scrap + throughput
    if total <= 0:
        return 0.0
    return max(0.0, min(1.0, scrap / total))


def extract_metrics(kpis: Any) -> Dict[str, Optional[float]]:
    """从 KPI 负载中抽取标准化指标（未提供的为 None）。"""
    metrics: Dict[str, Optional[float]] = {
        "throughput": _lookup(kpis, _KPI_ALIASES["throughput"]),
        "on_time_delivery": _normalize_ratio(_lookup(kpis, _KPI_ALIASES["on_time_delivery"])),
        "oee": _normalize_ratio(_lookup(kpis, _KPI_ALIASES["oee"])),
        "avg_lead_time": _lookup(kpis, _KPI_ALIASES["avg_lead_time"]),
        "scrap_rate": _normalize_ratio(_lookup(kpis, _KPI_ALIASES["scrap_rate"])),
    }
    if metrics["oee"] is None:
        parts = [
            _normalize_ratio(_lookup(kpis, aliases))
            for aliases in _OEE_COMPONENT_ALIASES.values()
        ]
        if all(part is not None for part in parts):
            metrics["oee"] = parts[0] * parts[1] * parts[2]  # type: ignore[operator]
        else:
            metrics["oee"] = _normalize_ratio(_mean_station_oee(kpis))
    if metrics["scrap_rate"] is None:
        metrics["scrap_rate"] = _normalize_ratio(_derived_scrap_rate(kpis))
    return metrics


def _clip(value: float, low: float = 0.0, high: float = 1.0) -> float:
    return max(low, min(high, value))


def score_candidates(kpi_list: Sequence[Optional[Dict[str, Any]]]) -> List[float]:
    """对候选 KPI 列表评分（0~100，保留 2 位小数）。"""
    extracted = [extract_metrics(kpis or {}) for kpis in kpi_list]
    throughputs = [m["throughput"] for m in extracted if m["throughput"] is not None]
    max_throughput = max(throughputs) if throughputs else None
    leads = [m["avg_lead_time"] for m in extracted if m["avg_lead_time"] is not None]
    min_lead = min(leads) if leads else None

    scores: List[float] = []
    for metrics in extracted:
        weighted_sum = 0.0
        total_weight = 0.0

        if metrics["throughput"] is not None:
            if max_throughput is not None and max_throughput > 0:
                value = _clip(metrics["throughput"] / max_throughput)
            else:
                value = 0.0
            weighted_sum += WEIGHTS["throughput"] * value
            total_weight += WEIGHTS["throughput"]

        if metrics["on_time_delivery"] is not None:
            weighted_sum += WEIGHTS["on_time_delivery"] * _clip(metrics["on_time_delivery"])
            total_weight += WEIGHTS["on_time_delivery"]

        if metrics["oee"] is not None:
            weighted_sum += WEIGHTS["oee"] * _clip(metrics["oee"])
            total_weight += WEIGHTS["oee"]

        if metrics["avg_lead_time"] is not None:
            lead = metrics["avg_lead_time"]
            if lead <= 0:
                value = 1.0
            elif min_lead is not None and min_lead >= 0:
                value = _clip(min_lead / lead)
            else:
                value = 0.0
            weighted_sum += WEIGHTS["avg_lead_time"] * value
            total_weight += WEIGHTS["avg_lead_time"]

        if metrics["scrap_rate"] is not None:
            weighted_sum += WEIGHTS["scrap_rate"] * (1.0 - _clip(metrics["scrap_rate"]))
            total_weight += WEIGHTS["scrap_rate"]

        score = 0.0 if total_weight <= 0 else 100.0 * weighted_sum / total_weight
        scores.append(round(score, 2))
    return scores


def rank_candidates(scores: Sequence[Optional[float]]) -> List[Optional[int]]:
    """按分数降序赋予 1..n 名次（同分时序号小者靠前；None 不参与排名）。"""
    indexed = [(i, score) for i, score in enumerate(scores) if score is not None]
    indexed.sort(key=lambda item: (-float(item[1]), item[0]))
    ranks: List[Optional[int]] = [None] * len(scores)
    for rank, (index, _score) in enumerate(indexed, start=1):
        ranks[index] = rank
    return ranks
