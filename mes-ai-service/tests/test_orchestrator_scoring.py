"""Deterministic scoring formula tests."""
import pytest

from src.orchestrator.scoring import (
    WEIGHTS,
    extract_metrics,
    rank_candidates,
    score_candidates,
)


def test_weights_sum_to_one():
    assert sum(WEIGHTS.values()) == pytest.approx(1.0)


def test_extract_metrics_supports_aliases_nested_containers_and_percentages():
    metrics = extract_metrics(
        {
            "summary": {"throughputPerHour": 120},
            "aggregate": {"dueDateCompliance": 95},
            "averageOee": "0.8",
            "meanLeadTime": 900,
            "defectRate": 2.5,
        }
    )
    assert metrics["throughput"] == 120.0
    assert metrics["on_time_delivery"] == pytest.approx(0.95)
    assert metrics["oee"] == pytest.approx(0.8)
    assert metrics["avg_lead_time"] == 900.0
    assert metrics["scrap_rate"] == pytest.approx(0.025)


def test_extract_metrics_derives_oee_from_components_and_ignores_bad_values():
    metrics = extract_metrics(
        {"availability": 0.9, "performance": 0.9, "quality": 0.95, "throughput": "n/a", "oee": True}
    )
    assert metrics["oee"] == pytest.approx(0.9 * 0.9 * 0.95)
    assert metrics["throughput"] is None
    assert metrics["on_time_delivery"] is None


def test_score_formula_matches_documented_weights():
    kpis = [
        {
            "throughput": 100,
            "onTimeDeliveryRate": 0.9,
            "oee": 0.8,
            "avgLeadTime": 1000,
            "scrapRate": 0.01,
        },
        {
            "throughput": 80,
            "onTimeDeliveryRate": 1.0,
            "oee": 0.7,
            "avgLeadTime": 800,
            "scrapRate": 0.05,
        },
    ]
    scores = score_candidates(kpis)
    expected_first = 100 * (0.35 * 1.0 + 0.25 * 0.9 + 0.20 * 0.8 + 0.10 * 0.8 + 0.10 * 0.99)
    expected_second = 100 * (0.35 * 0.8 + 0.25 * 1.0 + 0.20 * 0.7 + 0.10 * 1.0 + 0.10 * 0.95)
    assert scores == [round(expected_first, 2), round(expected_second, 2)]
    assert scores[0] == pytest.approx(91.4)
    assert scores[1] == pytest.approx(86.5)
    assert rank_candidates(scores) == [1, 2]


def test_missing_metrics_renormalize_weights():
    scores = score_candidates(
        [
            {"throughput": 100, "onTimeDeliveryRate": 0.8},
            {"throughput": 50, "onTimeDeliveryRate": 1.0},
        ]
    )
    assert scores[0] == pytest.approx(100 * (0.35 + 0.25 * 0.8) / 0.6, abs=0.01)
    assert scores[1] == pytest.approx(100 * (0.35 * 0.5 + 0.25) / 0.6, abs=0.01)


def test_metrics_without_kpis_score_zero_and_tie_break_by_index():
    assert score_candidates([{}, None]) == [0.0, 0.0]
    assert score_candidates([{"kpis_unrelated": 1}]) == [0.0]

    scores = score_candidates([{"throughput": 100}, {"throughput": 100}, {"throughput": 50}])
    assert scores == [100.0, 100.0, 50.0]
    assert rank_candidates(scores) == [1, 2, 3]


def test_negative_or_zero_lead_time_is_best():
    scores = score_candidates(
        [
            {"avgLeadTime": 0, "throughput": 100},
            {"avgLeadTime": 200, "throughput": 100},
        ]
    )
    assert scores[0] > scores[1]


def test_rank_candidates_ignores_none_and_returns_none_for_unranked():
    assert rank_candidates([None, 70.0, None, 90.0, 70.0]) == [None, 2, None, 1, 3]
    assert rank_candidates([None, None]) == [None, None]
    assert rank_candidates([]) == []
