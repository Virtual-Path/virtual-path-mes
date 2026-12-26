"""Scenario v1 JSON Schema 闸门 + RFC 6902 JSON Patch 安全应用。

AI（LLM）只允许输出配置 JSON：完整 Scenario v1 或 JSON Patch（仅 add / replace / remove）。
本模块不执行任何生成代码；任何候选配置在发送给仿真服务前都必须通过
``contracts/sim/schemas/scenario.v1.schema.json``（JSON Schema Draft 2020-12）校验。

契约目录解析顺序：
  1. 构造参数 ``contracts_dir``
  2. 环境变量 ``SIM_CONTRACTS_DIR``（相对路径先按 mes-ai-service 目录、再按仓库根目录解析）
  3. 由 ``__file__`` 推导：``<repo>/contracts/sim``
"""
from __future__ import annotations

import copy
import json
import os
import re
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Tuple, Union

from jsonschema import Draft202012Validator, FormatChecker

from src.orchestrator.errors import PatchRejected, SchemaContractError

SCHEMA_FILENAME = "scenario.v1.schema.json"
ALLOWED_PATCH_OPS = ("add", "replace", "remove")
MAX_REPORTED_ERRORS = 20

SERVICE_ROOT = Path(__file__).resolve().parents[2]  # mes-ai-service/
REPO_ROOT = SERVICE_ROOT.parent  # virtual-path-mes/

_ARRAY_INDEX_RE = re.compile(r"^(0|[1-9][0-9]*)$")
_BAD_ESCAPE_RE = re.compile(r"~(?![01])")


def resolve_contracts_dir(contracts_dir: Optional[Union[str, Path]] = None) -> Path:
    """解析 Scenario 契约目录（包含 ``schemas/`` 与 ``examples/``）。"""
    if contracts_dir is not None:
        path = Path(contracts_dir).expanduser()
        if path.is_absolute():
            return path
        service_candidate = (SERVICE_ROOT / path).resolve()
        if service_candidate.exists():
            return service_candidate
        return (REPO_ROOT / path).resolve()
    env_value = (os.getenv("SIM_CONTRACTS_DIR") or "").strip()
    if env_value:
        path = Path(env_value).expanduser()
        if path.is_absolute():
            return path
        service_candidate = (SERVICE_ROOT / path).resolve()
        if service_candidate.exists():
            return service_candidate
        return (REPO_ROOT / path).resolve()
    return REPO_ROOT / "contracts" / "sim"


def _schema_file(contracts_dir: Path) -> Path:
    candidates = [
        contracts_dir / "schemas" / SCHEMA_FILENAME,
        contracts_dir / SCHEMA_FILENAME,
    ]
    for candidate in candidates:
        if candidate.is_file():
            return candidate
    raise SchemaContractError(
        f"Scenario v1 Schema 契约不存在: 期望 {candidates[0]}（可设置 SIM_CONTRACTS_DIR 指向 contracts/sim 目录）"
    )


def _format_path(parts: Iterable[Any]) -> str:
    out = ""
    for part in parts:
        if isinstance(part, int):
            out += f"[{part}]"
        else:
            out += ("." if out else "") + str(part)
    return out or "$"


def format_schema_errors(errors: Iterable[Dict[str, Any]]) -> str:
    """将结构化 Schema 错误格式化为给 LLM 的反馈文本。"""
    return "\n".join(f"- {e.get('path', '$')}: {e.get('message', '')}" for e in errors) or "- （无）"


def validate_patch_ops(patch: Any) -> List[str]:
    """校验 JSON Patch 操作数组的结构（仅 add / replace / remove）。"""
    if not isinstance(patch, list):
        return ["JSON Patch 必须是操作数组（[{op, path, value?}, ...]）"]
    if not patch:
        return ["JSON Patch 不能为空数组"]
    errors: List[str] = []
    for idx, op in enumerate(patch):
        prefix = f"patch[{idx}]"
        if not isinstance(op, dict):
            errors.append(f"{prefix}: 操作必须是对象")
            continue
        name = op.get("op")
        allowed_keys = {"op", "path"} | ({"value"} if name in ("add", "replace") else set())
        unknown = sorted(set(op) - allowed_keys)
        if unknown:
            errors.append(f"{prefix}: 不允许的字段 {unknown}")
        if name not in ALLOWED_PATCH_OPS:
            errors.append(f"{prefix}: 不允许的 op={name!r}（仅支持 add / replace / remove）")
            continue
        path = op.get("path")
        if not isinstance(path, str) or not path.startswith("/"):
            errors.append(f"{prefix}: path 必须是以 / 开头的 JSON Pointer（不允许修改根文档）")
        if name in ("add", "replace") and "value" not in op:
            errors.append(f"{prefix}: {name} 操作缺少 value")
    return errors


def _parse_pointer(path: str, idx: int) -> List[str]:
    if path == "":
        raise PatchRejected(f"patch[{idx}]: 不允许修改根文档")
    if not path.startswith("/"):
        raise PatchRejected(f"patch[{idx}]: path 必须是以 / 开头的 JSON Pointer: {path!r}")
    tokens: List[str] = []
    for raw in path[1:].split("/"):
        if _BAD_ESCAPE_RE.search(raw):
            raise PatchRejected(f"patch[{idx}]: JSON Pointer 转义非法（~ 只能后接 0 或 1）: {path}")
        tokens.append(raw.replace("~1", "/").replace("~0", "~"))
    return tokens


def _array_index(token: str, length: int, *, allow_end: bool, idx: int) -> int:
    if not _ARRAY_INDEX_RE.match(token):
        raise PatchRejected(f"patch[{idx}]: 数组下标非法: {token!r}")
    index = int(token)
    limit = length if allow_end else length - 1
    if index < 0 or index > limit:
        raise PatchRejected(f"patch[{idx}]: 数组下标越界: {token}（数组长度 {length}）")
    return index


def _apply_op(document: Any, op: Dict[str, Any], idx: int) -> Any:
    pointer = op["path"]
    name = op["op"]
    tokens = _parse_pointer(pointer, idx)
    parent = document
    for token in tokens[:-1]:
        if isinstance(parent, dict):
            if token not in parent:
                raise PatchRejected(f"patch[{idx}]: 路径不存在: {pointer}（缺少 {token!r}）")
            parent = parent[token]
        elif isinstance(parent, list):
            parent = parent[_array_index(token, len(parent), allow_end=False, idx=idx)]
        else:
            raise PatchRejected(f"patch[{idx}]: 路径无法解析: {pointer}（{token!r} 的父级不是对象或数组）")

    last = tokens[-1]
    value = copy.deepcopy(op.get("value"))
    if isinstance(parent, dict):
        if name == "add":
            parent[last] = value
            return document
        if last not in parent:
            raise PatchRejected(f"patch[{idx}]: {name} 目标不存在: {pointer}")
        if name == "replace":
            parent[last] = value
        else:  # remove
            del parent[last]
        return document
    if isinstance(parent, list):
        if name == "add":
            if last == "-":
                parent.append(value)
                return document
            index = _array_index(last, len(parent), allow_end=True, idx=idx)
            parent.insert(index, value)
            return document
        index = _array_index(last, len(parent), allow_end=False, idx=idx)
        if name == "replace":
            parent[index] = value
        else:  # remove
            del parent[index]
        return document
    raise PatchRejected(f"patch[{idx}]: 无法在 {type(parent).__name__} 上应用 {name}")


def apply_json_patch(base: Any, patch: Any) -> Any:
    """原子地应用 RFC 6902 子集（add/replace/remove）到 ``base`` 的深拷贝上。

    任一操作非法时抛出 ``PatchRejected``（errors 携带全部结构错误或首个应用错误），
    绝不修改传入的 ``base``。
    """
    errors = validate_patch_ops(patch)
    if errors:
        raise PatchRejected("JSON Patch 不合法: " + errors[0], errors=errors)
    document = copy.deepcopy(base)
    for idx, op in enumerate(patch):
        document = _apply_op(document, op, idx)
    return document


class SchemaGate:
    """Scenario v1 Schema 校验闸门（Draft 2020-12）。"""

    def __init__(self, contracts_dir: Optional[Union[str, Path]] = None):
        self.contracts_dir = resolve_contracts_dir(contracts_dir)
        self.schema_path = _schema_file(self.contracts_dir)
        try:
            self.schema: Dict[str, Any] = json.loads(self.schema_path.read_text(encoding="utf-8"))
        except OSError as exc:
            raise SchemaContractError(f"无法读取 Scenario v1 Schema: {self.schema_path}") from exc
        except ValueError as exc:
            raise SchemaContractError(f"Scenario v1 Schema 不是合法 JSON: {self.schema_path}") from exc
        try:
            Draft202012Validator.check_schema(self.schema)
        except Exception as exc:  # pragma: no cover - 契约损坏属于部署问题
            raise SchemaContractError(f"Scenario v1 Schema 非法: {exc}") from exc
        # metadata.createdAt 使用 format: date-time + pattern；FormatChecker 在无额外依赖时也校验 pattern
        self.validator = Draft202012Validator(self.schema, format_checker=FormatChecker())

    @property
    def examples_dir(self) -> Path:
        return self.contracts_dir / "examples"

    def validate_scenario(
        self, candidate: Any, *, max_errors: int = MAX_REPORTED_ERRORS
    ) -> List[Dict[str, str]]:
        """校验候选场景，返回 ``[{"path": "...", "message": "..."}]``（空列表表示通过）。"""
        errors: List[Dict[str, str]] = []
        if not isinstance(candidate, dict):
            return [{"path": "$", "message": "Scenario 必须是 JSON 对象"}]
        raw_errors = sorted(
            self.validator.iter_errors(candidate),
            key=lambda e: ([str(p) for p in e.absolute_path], e.message),
        )
        for error in raw_errors:
            errors.append({"path": _format_path(error.absolute_path), "message": error.message})
            # oneOf（如 cycleTime 分布）顶层信息过于笼统，补充子错误便于 LLM 修复
            for sub in list(error.context or [])[:3]:
                if sub.message and sub.message != error.message:
                    errors.append(
                        {"path": _format_path(sub.absolute_path), "message": sub.message}
                    )
            if len(errors) >= max_errors:
                break
        return errors[:max_errors]

    def is_valid(self, candidate: Any) -> bool:
        return not self.validate_scenario(candidate, max_errors=1)

    def apply_patch(self, base: Any, patch: Any) -> Any:
        """应用 JSON Patch（仅 add/replace/remove）。"""
        return apply_json_patch(base, patch)

    def validate_patch(
        self, base: Any, patch: Any
    ) -> Tuple[Optional[Dict[str, Any]], List[Dict[str, str]], List[str]]:
        """应用 Patch 并做 Schema 校验。

        返回 ``(patched, schema_errors, patch_errors)``：
          - Patch 非法：``(None, [], patch_errors)``
          - Patch 合法但 Schema 不通过：``(patched, schema_errors, [])``
          - 通过：``(patched, [], [])``
        """
        try:
            patched = self.apply_patch(base, patch)
        except PatchRejected as exc:
            return None, [], list(exc.errors or [str(exc)])
        if not isinstance(patched, dict):
            return None, [{"path": "$", "message": "Patch 应用后的 Scenario 必须是 JSON 对象"}], []
        schema_errors = self.validate_scenario(patched)
        return patched, schema_errors, []
