"""Predictive maintenance primitives: anomaly detection and remaining useful life (RUL)."""
import logging
import math
from datetime import datetime
from typing import Any, Dict, List, Optional

logger = logging.getLogger(__name__)


class AnomalyDetector:
    """Robust z-score / MAD anomaly detector with configurable thresholds."""

    def __init__(self, z_threshold: float = 3.0, min_points: int = 6):
        self.z_threshold = max(1.0, float(z_threshold))
        self.min_points = max(3, int(min_points))

    def detect(self, values: List[float], labels: Optional[List[str]] = None,
               z_threshold: Optional[float] = None) -> Dict[str, Any]:
        threshold = max(1.0, float(z_threshold)) if z_threshold is not None else self.z_threshold
        clean = [float(v) for v in values if v is not None and math.isfinite(float(v))]
        if len(clean) < self.min_points:
            return {
                "success": False,
                "error": f"至少需要 {self.min_points} 个有效数据点",
                "threshold_z": threshold,
                "anomalies": [],
                "summary": {"total_points": len(clean), "anomaly_count": 0},
            }
        n = len(clean)
        mean = sum(clean) / n
        sorted_vals = sorted(clean)
        median = sorted_vals[n // 2] if n % 2 == 1 else (sorted_vals[n // 2 - 1] + sorted_vals[n // 2]) / 2.0
        deviations = sorted(abs(v - median) for v in clean)
        mad = deviations[n // 2] if n % 2 == 1 else (deviations[n // 2 - 1] + deviations[n // 2]) / 2.0
        if mad > 0:
            scale = 1.4826 * mad
            method = "mad"
        else:
            variance = sum((v - mean) ** 2 for v in clean) / n
            scale = math.sqrt(variance) if variance > 0 else 0.0
            method = "stddev"
        anomalies = []
        if scale > 0:
            for idx, value in enumerate(clean):
                score = abs(value - (median if method == "mad" else mean)) / scale
                if score >= threshold:
                    label = labels[idx] if labels and idx < len(labels) else str(idx)
                    anomalies.append({
                        "index": idx,
                        "label": label,
                        "value": round(value, 4),
                        "z_score": round(score, 3),
                        "severity": "HIGH" if score >= threshold * 1.5 else "MEDIUM",
                    })
        anomaly_flags = {a["index"] for a in anomalies}
        cleaned_mean = sum(v for i, v in enumerate(clean) if i not in anomaly_flags) / max(1, n - len(anomaly_flags))
        return {
            "success": True,
            "method": method,
            "threshold_z": threshold,
            "mean": round(mean, 4),
            "median": round(median, 4),
            "scale": round(scale, 4),
            "cleaned_mean": round(cleaned_mean, 4),
            "anomalies": anomalies,
            "summary": {
                "total_points": n,
                "anomaly_count": len(anomalies),
                "anomaly_rate": round(len(anomalies) / n, 4),
                "status": "ANOMALY" if anomalies else "NORMAL",
            },
        }


class RulEstimator:
    """Simple linear degradation / time-to-threshold RUL estimator.

    Accepts a uniformly sampled series (or explicit timestamps in hours) and
    projects when the metric would cross ``failure_threshold``.
    """

    def __init__(self, min_points: int = 5, max_rul_hours: float = 24 * 365.0):
        self.min_points = max(3, int(min_points))
        self.max_rul_hours = float(max_rul_hours)

    def estimate(self, values: List[float], failure_threshold: float,
                 timestamps_hours: Optional[List[float]] = None,
                 sample_interval_hours: float = 1.0) -> Dict[str, Any]:
        clean = [float(v) for v in values if v is not None and math.isfinite(float(v))]
        if len(clean) < self.min_points:
            return {
                "success": False,
                "error": f"至少需要 {self.min_points} 个有效数据点",
                "estimated_rul_hours": None,
                "risk_level": "UNKNOWN",
            }
        interval = max(0.001, float(sample_interval_hours))
        if timestamps_hours and len(timestamps_hours) == len(clean):
            xs = [float(t) for t in timestamps_hours]
        else:
            xs = [i * interval for i in range(len(clean))]
        n = len(clean)
        mean_x = sum(xs) / n
        mean_y = sum(clean) / n
        denom = sum((x - mean_x) ** 2 for x in xs)
        slope = sum((x - mean_x) * (y - mean_y) for x, y in zip(xs, clean)) / denom if denom > 0 else 0.0
        intercept = mean_y - slope * mean_x
        current_x = xs[-1]
        current_value = clean[-1]
        threshold = float(failure_threshold)

        if current_value >= threshold:
            rul = 0.0
            risk = "CRITICAL"
        elif slope <= 0:
            rul = self.max_rul_hours
            risk = "LOW"
        else:
            remaining = (threshold - (intercept + slope * current_x)) / slope
            rul = max(0.0, min(self.max_rul_hours, remaining))
            if rul <= 24:
                risk = "CRITICAL"
            elif rul <= 72:
                risk = "HIGH"
            elif rul <= 168:
                risk = "MEDIUM"
            else:
                risk = "LOW"

        predicted = intercept + slope * (current_x + (rul if rul < self.max_rul_hours else 24.0))
        return {
            "success": True,
            "method": "linear_degradation",
            "current_value": round(current_value, 4),
            "failure_threshold": threshold,
            "slope_per_hour": round(slope, 6),
            "estimated_rul_hours": None if rul >= self.max_rul_hours else round(rul, 2),
            "estimated_rul_days": None if rul >= self.max_rul_hours else round(rul / 24.0, 2),
            "risk_level": risk,
            "projected_value_24h": round(predicted, 4),
            "confidence": round(min(1.0, n / (self.min_points * 2.0)), 2),
            "summary": {
                "samples": n,
                "degrading": slope > 0,
                "status": risk,
            },
        }
