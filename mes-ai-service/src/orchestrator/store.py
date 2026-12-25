"""编排运行记录存储：进程内记忆 + 磁盘轨迹持久化。

轨迹文件默认路径：``<mes-ai-service>/data/orchestrator/runs/<runId>.json``
（可用环境变量 ``ORCHESTRATOR_DATA_DIR`` 覆盖根目录；``data/`` 已加入 .gitignore）。
"""
from __future__ import annotations

import copy
import json
import os
import re
import threading
import uuid
from collections import OrderedDict
from pathlib import Path
from typing import Any, Dict, List, Optional, Union

from src.orchestrator.schema_gate import SERVICE_ROOT

RUNS_SUBDIR = "runs"
MAX_MEMORY_RECORDS = 200
_RUN_ID_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$")


def resolve_data_dir(data_dir: Optional[Union[str, Path]] = None) -> Path:
    """解析编排数据根目录（其下创建 ``runs/``）。"""
    if data_dir is not None:
        path = Path(data_dir).expanduser()
        return path if path.is_absolute() else (SERVICE_ROOT / path)
    env_value = (os.getenv("ORCHESTRATOR_DATA_DIR") or "").strip()
    if env_value:
        path = Path(env_value).expanduser()
        return path if path.is_absolute() else (SERVICE_ROOT / path)
    return SERVICE_ROOT / "data" / "orchestrator"


def trace_ref_for(run_id: str) -> str:
    """对外展示的轨迹引用（相对 mes-ai-service 根目录的逻辑路径）。"""
    return f"data/orchestrator/{RUNS_SUBDIR}/{run_id}.json"


def _valid_run_id(run_id: Any) -> bool:
    return isinstance(run_id, str) and bool(_RUN_ID_RE.match(run_id))


class RunStore:
    """线程安全的编排运行存储（内存 LRU + 磁盘 JSON 轨迹）。"""

    def __init__(self, data_dir: Optional[Union[str, Path]] = None):
        self.data_dir = resolve_data_dir(data_dir)
        self.runs_dir = self.data_dir / RUNS_SUBDIR
        self._records: "OrderedDict[str, Dict[str, Any]]" = OrderedDict()
        self._lock = threading.Lock()

    def trace_path(self, run_id: str) -> Path:
        if not _valid_run_id(run_id) or "/" in run_id or "\\" in run_id or ".." in run_id:
            raise ValueError("非法 runId")
        return self.runs_dir / f"{run_id}.json"

    def remember(self, record: Dict[str, Any]) -> None:
        """仅写入内存（磁盘写入失败时的兜底）。"""
        run_id = record.get("runId")
        if not _valid_run_id(run_id):
            raise ValueError("非法 runId")
        snapshot = copy.deepcopy(record)
        with self._lock:
            self._records[run_id] = snapshot
            self._records.move_to_end(run_id)
            while len(self._records) > MAX_MEMORY_RECORDS:
                self._records.popitem(last=False)

    def save(self, record: Dict[str, Any], *, write_file: bool = True) -> Optional[Path]:
        """写入内存并原子落盘（``OSError`` 向上抛出，由调用方决定是否降级为仅内存）。"""
        run_id = record.get("runId")
        if not _valid_run_id(run_id):
            raise ValueError("非法 runId")
        snapshot = copy.deepcopy(record)
        path: Optional[Path] = None
        if write_file:
            path = self.trace_path(run_id)
            path.parent.mkdir(parents=True, exist_ok=True)
            tmp_path = path.with_suffix(f".json.{uuid.uuid4().hex[:8]}.tmp")
            tmp_path.write_text(json.dumps(snapshot, ensure_ascii=False, indent=2), encoding="utf-8")
            os.replace(tmp_path, path)
        self.remember(snapshot)
        return path

    def get(self, run_id: str) -> Optional[Dict[str, Any]]:
        if not _valid_run_id(run_id):
            return None
        with self._lock:
            record = self._records.get(run_id)
        if record is not None:
            return copy.deepcopy(record)
        path = self.trace_path(run_id)
        if not path.is_file():
            return None
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return None
        if isinstance(data, dict) and data.get("runId") == run_id:
            return data
        return None

    def list_summaries(self) -> List[Dict[str, Any]]:
        """返回运行摘要（内存 + 磁盘轨迹去重合并），按时间戳倒序。"""
        records: Dict[str, Dict[str, Any]] = {}
        with self._lock:
            for run_id, record in self._records.items():
                records[run_id] = record
        if self.runs_dir.is_dir():
            try:
                paths = sorted(self.runs_dir.glob("*.json"))
            except OSError:  # pragma: no cover - 目录异常时退回内存
                paths = []
            for path in paths:
                run_id = path.stem
                if run_id in records or not _valid_run_id(run_id):
                    continue
                try:
                    data = json.loads(path.read_text(encoding="utf-8"))
                except (OSError, ValueError):
                    continue
                if isinstance(data, dict) and data.get("runId") == run_id:
                    records[run_id] = data
        summaries = [summarize_record(record) for record in records.values()]
        summaries.sort(key=lambda item: (str(item.get("timestamp") or ""), str(item.get("runId") or "")), reverse=True)
        return summaries


def summarize_record(record: Dict[str, Any]) -> Dict[str, Any]:
    """运行摘要（列表接口与审批接口共用），包含审批状态字段。"""
    candidates = record.get("candidates") if isinstance(record.get("candidates"), list) else []
    recommended = record.get("recommended") if isinstance(record.get("recommended"), dict) else None
    return {
        "runId": record.get("runId"),
        "goal": record.get("goal"),
        "baseScenarioId": record.get("baseScenarioId"),
        "timestamp": record.get("timestamp"),
        "candidateCount": len(candidates),
        "validCandidateCount": sum(1 for c in candidates if isinstance(c, dict) and c.get("valid")),
        "recommendedScenarioId": record.get("recommendedScenarioId"),
        "recommendedRunId": record.get("recommendedRunId"),
        "recommendedScore": recommended.get("score") if recommended else None,
        "traceRef": record.get("traceRef"),
        "approved": bool(record.get("approved")),
        "approvedAt": record.get("approvedAt"),
        "approvedBy": record.get("approvedBy"),
    }


_summarize = summarize_record
