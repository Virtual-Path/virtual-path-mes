"""MES 工具定义层 — 将后端 API 封装为 LLM 可调用的 Tool"""

import asyncio
import hashlib
import hmac
import json
import logging
import os
import secrets
import threading
import time
from typing import Dict, Any, List, Optional, Tuple
from datetime import datetime

import httpx

logger = logging.getLogger(__name__)


MES_BASE_URL = os.getenv("MES_DASHBOARD_URL", "http://localhost:8085")
AUTH_BASE_URL = os.getenv("MES_AUTH_URL", "http://localhost:8081")
WORKORDER_BASE_URL = os.getenv("MES_WORKORDER_URL", "http://localhost:8082")
PROCESS_BASE_URL = os.getenv("MES_PROCESS_URL", "http://localhost:8083")
QUALITY_BASE_URL = os.getenv("MES_QUALITY_URL", "http://localhost:8084")

_HTTP_TIMEOUT = 8.0


class ToolUpstreamError(RuntimeError):
    """上游 MES 服务不可用 —— 必须向上暴露，不能伪装成"0 台设备/一切正常"。"""

    def __init__(self, message: str, detail: str = ""):
        self.detail = detail
        super().__init__(message)


# 工具元数据：分类 / 超时 / 失败时是否建议知识库兜底 / 是否会修改系统状态
TOOL_META: Dict[str, Dict[str, Any]] = {
    "list_devices": {"category": "设备", "kb_fallback": False, "mutating": False},
    "get_device_detail": {"category": "设备", "kb_fallback": False, "mutating": False},
    "get_device_digital_twin": {"category": "数字孪生", "kb_fallback": False, "mutating": False},
    "get_all_device_health": {"category": "数字孪生", "kb_fallback": False, "mutating": False},
    "get_device_alarms": {"category": "数字孪生", "kb_fallback": True, "mutating": False},
    "get_device_trend": {"category": "数字孪生", "kb_fallback": True, "mutating": False},
    "list_work_orders": {"category": "工单", "kb_fallback": False, "mutating": False},
    "get_work_order_detail": {"category": "工单", "kb_fallback": False, "mutating": False},
    "create_work_order": {"category": "工单", "kb_fallback": False, "mutating": True},
    "list_process_templates": {"category": "工艺", "kb_fallback": False, "mutating": False},
    "list_quality_records": {"category": "质量", "kb_fallback": False, "mutating": False},
    "get_planning_board": {"category": "排产", "kb_fallback": False, "mutating": False},
    "get_production_report": {"category": "报表", "kb_fallback": False, "mutating": False},
    "list_production_lines": {"category": "生产", "kb_fallback": False, "mutating": False},
    "list_workstations": {"category": "生产", "kb_fallback": False, "mutating": False},
    "list_boms": {"category": "物料", "kb_fallback": False, "mutating": False},
    "list_materials": {"category": "物料", "kb_fallback": False, "mutating": False},
    "get_inventory": {"category": "物料", "kb_fallback": False, "mutating": False},
    "query_device_docs": {"category": "知识库", "kb_fallback": False, "mutating": False},
}

#: 会写系统数据的工具 —— 必须经过显式人工确认才能执行（见 execute_tool）
MUTATING_TOOLS = frozenset(name for name, m in TOOL_META.items() if m.get("mutating"))

#: 只读工具 —— 可直接执行
READ_ONLY_TOOLS = frozenset(name for name, m in TOOL_META.items() if not m.get("mutating"))

#: 确认令牌签名密钥（缺失时退化为进程随机值，仅影响确认令牌有效性，
#: 真正执行仍需调用方显式确认）
_CONFIRM_SECRET = os.environ.get("JWT_SECRET", "").encode() or os.urandom(32)

#: 确认令牌有效期（秒）与一次性消费记录（防重放）
_CONFIRM_TTL_SECONDS = max(30, int(os.getenv("AI_CONFIRM_TTL_SECONDS", "300") or 300))
_USED_CONFIRM_TOKENS: Dict[str, float] = {}
_USED_CONFIRM_LOCK = threading.Lock()
_MAX_USED_CONFIRM_TOKENS = 5000


def is_mutating_tool(func_name: str) -> bool:
    return func_name in MUTATING_TOOLS


def _confirm_payload(func_name: str, args: Dict[str, Any], user_id: str,
                     exp: int, nonce: str) -> str:
    clean_args = {k: v for k, v in (args or {}).items() if k != "confirmation_token"}
    args_json = json.dumps(clean_args, sort_keys=True, ensure_ascii=False, default=str)
    return f"{user_id}|{func_name}|{exp}|{nonce}|{args_json}"


def build_confirmation_token(
    func_name: str,
    args: Dict[str, Any],
    user_id: str = "",
    ttl_seconds: Optional[int] = None,
    now: Optional[float] = None,
) -> str:
    """为待确认的变更操作生成令牌：绑定用户 + 工具 + 参数 + 过期时间 + 随机 nonce。

    格式 ``<hmac>.<exp>.<nonce>``（不透明字符串，前端原样回传即可）。
    计算时排除 confirmation_token 本身，否则确认调用会因 args 变化导致令牌永远无法匹配。
    """
    exp = int((time.time() if now is None else now) + (
        _CONFIRM_TTL_SECONDS if ttl_seconds is None else ttl_seconds
    ))
    nonce = secrets.token_hex(8)
    payload = _confirm_payload(func_name, args, str(user_id or ""), exp, nonce)
    mac = hmac.new(_CONFIRM_SECRET, payload.encode("utf-8"), hashlib.sha256).hexdigest()[:32]
    return f"{mac}.{exp}.{nonce}"


def _verify_confirmation_token(
    func_name: str,
    args: Dict[str, Any],
    token: Any,
    user_id: str,
    now: Optional[float] = None,
) -> Optional[Tuple[int, str]]:
    """校验令牌签名、用户绑定与有效期；通过返回 (exp, nonce)，否则返回 None。"""
    if not isinstance(token, str):
        return None
    parts = token.split(".")
    if len(parts) != 3:
        return None
    mac, exp_text, nonce = parts
    if not mac or not nonce:
        return None
    try:
        exp = int(exp_text)
    except (TypeError, ValueError):
        return None
    current = time.time() if now is None else now
    if exp <= current:
        return None
    payload = _confirm_payload(func_name, args, str(user_id or ""), exp, nonce)
    expected = hmac.new(_CONFIRM_SECRET, payload.encode("utf-8"), hashlib.sha256).hexdigest()[:32]
    if not hmac.compare_digest(expected, mac):
        return None
    return exp, nonce


def _consume_confirmation_nonce(nonce: str, exp: int, now: Optional[float] = None) -> bool:
    """一次性消费 nonce：优先 Redis（多实例），不可用时降级为进程内有界去重表。"""
    current = time.time() if now is None else now
    ttl = max(1, int(exp - current))
    try:
        from src.services.redis_store import redis_store
        if redis_store.enabled and redis_store.client is not None:
            key = "ai:confirm:used:" + hashlib.sha256(nonce.encode("utf-8")).hexdigest()
            if redis_store.client.set(key, "1", nx=True, ex=ttl):
                return True
            return False
    except Exception as e:
        logger.warning("Redis 确认令牌防重放检查失败，降级为进程内去重: %s", e)

    with _USED_CONFIRM_LOCK:
        expired = [k for k, v in _USED_CONFIRM_TOKENS.items() if v <= current]
        for k in expired:
            _USED_CONFIRM_TOKENS.pop(k, None)
        if nonce in _USED_CONFIRM_TOKENS:
            return False
        if len(_USED_CONFIRM_TOKENS) >= _MAX_USED_CONFIRM_TOKENS:
            oldest = min(_USED_CONFIRM_TOKENS, key=_USED_CONFIRM_TOKENS.get)
            _USED_CONFIRM_TOKENS.pop(oldest, None)
        _USED_CONFIRM_TOKENS[nonce] = exp
        return True


def _safe_request(method: str, url: str, **kwargs) -> Dict[str, Any]:
    """统一 HTTP 调用 — 超时与错误规范化，绝不抛异常到编排层。
    透传当前用户 JWT，保证调用后端接口时通过鉴权。
    对外错误信息脱敏，不暴露内部地址、异常栈或上游响应细节。"""
    kwargs.setdefault("timeout", _HTTP_TIMEOUT)
    _attach_auth(kwargs)
    try:
        with httpx.Client(trust_env=False) as client:
            resp = client.request(method, url, **kwargs)
            resp.raise_for_status()
            return {"success": True, "data": resp.json()}
    except httpx.HTTPStatusError as e:
        status = e.response.status_code if e.response is not None else 0
        logger.warning("工具请求失败 %s %s: HTTP %s", method, url, status)
        if status == 403:
            message = "无权限访问该资源"
        elif status == 404:
            message = "请求的资源不存在"
        else:
            message = "后端服务响应异常"
        return {"success": False, "error": message, "data": None}
    except Exception as e:
        logger.warning("工具请求失败 %s %s: %s", method, url, e)
        return {"success": False, "error": "后端服务不可用", "data": None}


async def _safe_request_async(method: str, url: str, **kwargs) -> Dict[str, Any]:
    kwargs.setdefault("timeout", _HTTP_TIMEOUT)
    _attach_auth(kwargs)
    try:
        async with httpx.AsyncClient(trust_env=False) as client:
            resp = await client.request(method, url, **kwargs)
            resp.raise_for_status()
            return {"success": True, "data": resp.json()}
    except httpx.HTTPStatusError as e:
        status = e.response.status_code if e.response is not None else 0
        logger.warning("工具请求失败 %s %s: HTTP %s", method, url, status)
        if status == 403:
            message = "无权限访问该资源"
        elif status == 404:
            message = "请求的资源不存在"
        else:
            message = "后端服务响应异常"
        return {"success": False, "error": message, "data": None}
    except Exception as e:
        logger.warning("工具请求失败 %s %s: %s", method, url, e)
        return {"success": False, "error": "后端服务不可用", "data": None}


def _attach_auth(kwargs: Dict[str, Any]) -> None:
    """如当前请求上下文中存在用户 JWT，则附加 Authorization 头"""
    try:
        from src.security import get_token
        token = get_token()
        if token:
            headers = dict(kwargs.get("headers") or {})
            headers.setdefault("Authorization", f"Bearer {token}")
            kwargs["headers"] = headers
    except Exception as e:
        logger.debug(f"附加 JWT 头失败（非致命）: {e}")


TOOL_DEFINITIONS = [
    {
        "type": "function",
        "function": {
            "name": "list_devices",
            "description": "获取所有设备列表及其状态（温度、速度、运行状态）",
            "parameters": {
                "type": "object",
                "properties": {},
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_device_detail",
            "description": "获取指定设备的详细信息和实时状态数据",
            "parameters": {
                "type": "object",
                "properties": {
                    "device_code": {
                        "type": "string",
                        "description": "设备编码，如 DEV-001",
                    }
                },
                "required": ["device_code"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "list_work_orders",
            "description": "获取工单列表，可按状态筛选",
            "parameters": {
                "type": "object",
                "properties": {
                    "status": {
                        "type": "string",
                        "enum": ["CREATED", "RELEASED", "IN_PROGRESS", "COMPLETED", "CLOSED"],
                        "description": "工单状态筛选（可选）",
                    }
                },
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_work_order_detail",
            "description": "获取指定工单的详细信息（产品、数量、进度、状态流转）",
            "parameters": {
                "type": "object",
                "properties": {
                    "order_no": {
                        "type": "string",
                        "description": "工单编号，如 WO20260810001",
                    }
                },
                "required": ["order_no"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "create_work_order",
            "description": "创建一条新的生产工单或维修工单（参数名与后端接口一致）",
            "parameters": {
                "type": "object",
                "properties": {
                    "productName": {
                        "type": "string",
                        "description": "产品名称或维修描述",
                    },
                    "planQuantity": {
                        "type": "integer",
                        "description": "计划数量（生产工单）或 1（维修工单），必须大于 0",
                    },
                    "priority": {
                        "type": "string",
                        "enum": ["HIGH", "MEDIUM", "LOW"],
                        "description": "优先级",
                    },
                    "productModel": {
                        "type": "string",
                        "description": "产品型号（可选）",
                    },
                },
                "required": ["productName", "planQuantity"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "list_production_lines",
            "description": "获取所有生产线列表及其当前状态",
            "parameters": {
                "type": "object",
                "properties": {},
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "list_workstations",
            "description": "获取所有工位列表及其状态",
            "parameters": {
                "type": "object",
                "properties": {},
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "list_boms",
            "description": "获取 BOM 物料清单列表",
            "parameters": {
                "type": "object",
                "properties": {},
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "list_materials",
            "description": "获取物料列表及库存信息",
            "parameters": {
                "type": "object",
                "properties": {},
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_inventory",
            "description": "查询物料库存数量",
            "parameters": {
                "type": "object",
                "properties": {
                    "material_id": {
                        "type": "integer",
                        "description": "物料 ID",
                    }
                },
                "required": ["material_id"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "query_device_docs",
            "description": "查询设备操作手册、维护指南等知识库文档",
            "parameters": {
                "type": "object",
                "properties": {
                    "query": {
                        "type": "string",
                        "description": "搜索关键词，如'主轴维护'、'温度异常处理'",
                    }
                },
                "required": ["query"],
            },
        },
    },
    # ======== 数字孪生工具 ========
    {
        "type": "function",
        "function": {
            "name": "get_device_digital_twin",
            "description": "获取设备完整的数字孪生数据，包括3D模型引用、实时指标、运行状态、历史报警统计、健康评分。这是数字孪生系统的核心接口",
            "parameters": {
                "type": "object",
                "properties": {
                    "device_code": {
                        "type": "string",
                        "description": "设备编码，如 DEV-001",
                    }
                },
                "required": ["device_code"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_all_device_health",
            "description": "获取全工厂所有设备的健康状态总览，包括健康评分、异常数量、正常运行时间等数字孪生关键指标",
            "parameters": {
                "type": "object",
                "properties": {},
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_device_alarms",
            "description": "获取指定设备的历史告警记录列表",
            "parameters": {
                "type": "object",
                "properties": {
                    "device_code": {
                        "type": "string",
                        "description": "设备编码，如 DEV-001",
                    }
                },
                "required": ["device_code"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "list_process_templates",
            "description": "获取工艺模板列表（名称、编码、状态、产品型号），可按状态或关键字筛选",
            "parameters": {
                "type": "object",
                "properties": {
                    "status": {
                        "type": "string",
                        "enum": ["DRAFT", "PUBLISHED"],
                        "description": "模板状态筛选（可选）",
                    }
                },
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "list_quality_records",
            "description": "获取质检记录列表（工单、SN、检验类型、结果、缺陷），可按检验类型或结果筛选",
            "parameters": {
                "type": "object",
                "properties": {
                    "check_type": {
                        "type": "string",
                        "enum": ["IPQC", "FQC", "OQC"],
                        "description": "检验类型筛选（可选）",
                    },
                    "result": {
                        "type": "string",
                        "enum": ["PASSED", "FAILED", "REWORK"],
                        "description": "检验结果筛选（可选）",
                    },
                },
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_planning_board",
            "description": "获取生产调度看板数据（各设备排产任务、时间窗口、进度），用于产能负荷与排产分析",
            "parameters": {
                "type": "object",
                "properties": {},
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_production_report",
            "description": "获取生产报表（产量、OEE、设备状态汇总），可按天数统计，用于报表解读与异常预警",
            "parameters": {
                "type": "object",
                "properties": {
                    "days": {
                        "type": "integer",
                        "description": "统计天数（可选，默认 7）",
                    }
                },
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_device_trend",
            "description": "获取指定设备的运行趋势数据（温度/速度/功率历史），用于趋势分析与故障预测",
            "parameters": {
                "type": "object",
                "properties": {
                    "device_code": {
                        "type": "string",
                        "description": "设备编码，如 DEV-001",
                    }
                },
                "required": ["device_code"],
            },
        },
    },
]


async def call_list_devices(headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{MES_BASE_URL}/dashboard/devices", headers=headers or {})
    if not result["success"]:
        return result
    return {"success": True, "devices": result["data"].get("data", [])}


async def call_get_device_detail(device_code: str, headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{MES_BASE_URL}/dashboard/devices", headers=headers or {})
    if not result["success"]:
        return result
    devices = result["data"].get("data", [])
    if isinstance(devices, list):
        for d in devices:
            if d.get("deviceCode") == device_code or d.get("deviceName") == device_code:
                return {"success": True, "device": d}
    return {"success": False, "error": f"设备 {device_code} 未找到"}


async def call_list_work_orders(status: Optional[str] = None, headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{WORKORDER_BASE_URL}/workorder/page",
                                       params={"status": status} if status else {}, headers=headers or {})
    if not result["success"]:
        return result
    data = result["data"]
    records = data.get("data", {}).get("records", [])
    # 精简字段，避免冗余数据干扰 LLM 解读
    work_orders = [{
        "orderNo": w.get("orderNo"),
        "productName": w.get("productName"),
        "productModel": w.get("productModel"),
        "status": w.get("status"),
        "priority": w.get("priority"),
        "planQuantity": w.get("planQuantity"),
        "completedQuantity": w.get("completedQuantity") or 0,
        "progress_pct": round((w.get("completedQuantity") or 0) / w.get("planQuantity", 1) * 100) if w.get("planQuantity") else 0,
        "plannedStartTime": w.get("plannedStartTime"),
        "plannedEndTime": w.get("plannedEndTime"),
    } for w in records if isinstance(records, list)]
    return {"success": True, "work_orders": work_orders, "total": len(work_orders)}


async def call_get_work_order_detail(order_no: str, headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{WORKORDER_BASE_URL}/workorder/page",
                                       params={"orderNo": order_no}, headers=headers or {})
    if not result["success"]:
        return result
    data = result["data"]
    records = data.get("data", {}).get("records", [])
    if isinstance(records, list):
        for wo in records:
            if wo.get("orderNo") == order_no:
                return {"success": True, "work_order": wo}
    return {"success": False, "error": f"工单 {order_no} 未找到"}


async def call_create_work_order(productName: Optional[str] = None,
                                  planQuantity: Optional[int] = None,
                                  product_name: Optional[str] = None,
                                  quantity: Optional[int] = None,
                                  priority: str = "MEDIUM",
                                  productModel: Optional[str] = None,
                                  headers: Optional[Dict] = None) -> Dict:
    # 兼容 LLM 可能传 snake_case 旧参数名
    name = productName or product_name or "未命名工单"
    qty = planQuantity if planQuantity is not None else (quantity if quantity is not None else 1)
    payload: Dict[str, Any] = {"productName": name, "planQuantity": qty, "priority": priority}
    if productModel:
        payload["productModel"] = productModel
    result = await _safe_request_async("POST", f"{WORKORDER_BASE_URL}/workorder", json=payload,
                                       headers=headers or {})
    if not result["success"]:
        return result
    data = result["data"]
    return {"success": True, "work_order": data.get("data", {}), "message": "工单创建成功"}


async def call_list_process_templates(status: Optional[str] = None, headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{PROCESS_BASE_URL}/process/template/page",
                                       params={"status": status} if status else {},
                                       headers=headers or {})
    if not result["success"]:
        return result
    return {"success": True, "process_templates": result["data"].get("data", {}).get("records", [])}


async def call_list_quality_records(check_type: Optional[str] = None, result: Optional[str] = None,
                                   headers: Optional[Dict] = None) -> Dict:
    params: Dict[str, Any] = {"current": 1, "size": 20}
    if check_type:
        params["checkType"] = check_type
    if result:
        params["result"] = result
    resp = await _safe_request_async("GET", f"{QUALITY_BASE_URL}/quality/record/page",
                                     params=params, headers=headers or {})
    if not resp["success"]:
        return resp
    return {"success": True, "quality_records": resp["data"].get("data", {}).get("records", [])}


async def call_get_planning_board(headers: Optional[Dict] = None) -> Dict:
    resp = await _safe_request_async("GET", f"{WORKORDER_BASE_URL}/workorder/planning/board",
                                     headers=headers or {})
    if not resp["success"]:
        return resp
    return {"success": True, "planning_board": resp["data"].get("data", {})}


async def call_get_production_report(days: int = 7, headers: Optional[Dict] = None) -> Dict:
    resp = await _safe_request_async("GET", f"{MES_BASE_URL}/dashboard/report/production",
                                     params={"days": days}, headers=headers or {})
    if not resp["success"]:
        return resp
    return {"success": True, "production_report": resp["data"].get("data", {})}


async def call_list_production_lines(headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{MES_BASE_URL}/dashboard/production-line/list", headers=headers or {})
    if not result["success"]:
        return result
    return {"success": True, "production_lines": result["data"].get("data", [])}


async def call_list_workstations(headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{MES_BASE_URL}/dashboard/workstation/list", headers=headers or {})
    if not result["success"]:
        return result
    return {"success": True, "workstations": result["data"].get("data", [])}


async def call_list_boms(headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{MES_BASE_URL}/dashboard/bom/list", headers=headers or {})
    if not result["success"]:
        return result
    return {"success": True, "boms": result["data"].get("data", [])}


async def call_list_materials(headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{MES_BASE_URL}/dashboard/material/list", headers=headers or {})
    if not result["success"]:
        return result
    return {"success": True, "materials": result["data"].get("data", [])}


async def call_get_inventory(material_id: int, headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{MES_BASE_URL}/dashboard/inventory/list",
                                       params={"materialId": material_id}, headers=headers or {})
    if not result["success"]:
        return result
    return {"success": True, "inventory": result["data"].get("data", [])}


# ======== 数字孪生工具实现 ========

def _compute_health_score(device: dict) -> dict:
    """根据设备数据计算数字孪生健康评分"""
    status = device.get("deviceStatus", device.get("status", "UNKNOWN"))
    temp = float(device.get("temperature", device.get("deviceTemperature", 0)) or 0)
    rpm = float(device.get("rpm", device.get("deviceSpeed", device.get("spindleSpeed", 0))) or 0)
    alarms = int(device.get("alarmCount", device.get("alarm_count", 0)) or 0)

    score = 100
    issues = []

    if status == "OFFLINE": score -= 50; issues.append("设备离线")
    elif status == "ALARM": score -= 35; issues.append("设备告警")
    elif status == "MAINTENANCE": score -= 25; issues.append("维护中")

    if temp > 70: score -= 30; issues.append(f"温度过高({temp}°C)")
    elif temp > 55: score -= 15; issues.append(f"温度偏高({temp}°C)")
    elif temp > 45: score -= 5

    if rpm <= 0 and status != "STOPPED": score -= 10; issues.append("转速异常")

    score -= alarms * 5
    score = max(0, min(100, score))

    level = "healthy" if score >= 85 else ("warning" if score >= 60 else "critical")
    return {"score": score, "level": level, "issues": issues}


async def _get_all_devices(headers: Optional[Dict] = None) -> list:
    """拉取全量设备列表。

    上游不可用时**抛错**而不是返回 [] —— 返回 [] 会让
    ``get_all_device_health`` 告诉 LLM "全厂 0 台设备且一切正常"。
    """
    result = await _safe_request_async("GET", f"{MES_BASE_URL}/dashboard/devices", headers=headers or {})
    if not result["success"]:
        raise ToolUpstreamError(
            "无法获取设备列表：MES 服务(mes-dashboard)不可用或响应异常",
            str(result.get("error", "")),
        )
    data = (result.get("data") or {}).get("data")
    if not isinstance(data, list):
        raise ToolUpstreamError("设备列表响应格式异常（缺少 data 数组）")
    return data


async def call_get_device_digital_twin(device_code: str, headers: Optional[Dict] = None) -> Dict:
    try:
        devices = await _get_all_devices(headers)
    except ToolUpstreamError as e:
        return {"success": False, "upstream_error": True, "error": str(e), "detail": e.detail}
    for d in devices:
        if d.get("deviceCode") == device_code or d.get("deviceName") == device_code:
            health = _compute_health_score(d)
            return {
                "success": True,
                "digital_twin": {
                    "device_code": d.get("deviceCode", ""),
                    "device_name": d.get("deviceName", ""),
                    "device_type": d.get("deviceType", "CNC"),
                    "status": d.get("deviceStatus", d.get("status", "UNKNOWN")),
                    "temperature": d.get("temperature", d.get("deviceTemperature", 0)),
                    "rpm": d.get("rpm", d.get("deviceSpeed", d.get("spindleSpeed", 0))),
                    "vibration": d.get("vibration", d.get("deviceVibration", 0)),
                    "power": d.get("power", d.get("devicePower", 0)),
                    "uptime_hours": d.get("uptime", d.get("runningHours", d.get("runTime", 0))),
                    "model_3d_type": d.get("modelType", d.get("deviceModel", "lathe")),
                    "health_score": health["score"],
                    "health_level": health["level"],
                    "health_issues": health["issues"],
                    "location": d.get("location", d.get("workstation", "")),
                }
            }
    return {"success": False, "error": f"设备 {device_code} 未找到"}


async def call_get_all_device_health(headers: Optional[Dict] = None) -> Dict:
    try:
        devices = await _get_all_devices(headers)
    except ToolUpstreamError as e:
        # 关键：上游挂了就说挂了，绝不能返回 total=0 / all healthy
        return {"success": False, "upstream_error": True, "error": str(e), "detail": e.detail}
    results = []
    stats = {"total": len(devices), "healthy": 0, "warning": 0, "critical": 0, "offline": 0}

    for d in devices:
        health = _compute_health_score(d)
        entry = {
            "device_code": d.get("deviceCode", ""),
            "device_name": d.get("deviceName", ""),
            "status": d.get("deviceStatus", d.get("status", "UNKNOWN")),
            "temperature": d.get("temperature", d.get("deviceTemperature", 0)),
            "health_score": health["score"],
            "health_level": health["level"],
            "issues": health["issues"],
        }
        results.append(entry)

        if entry["status"] == "OFFLINE":
            stats["offline"] += 1
        elif health["level"] == "critical":
            stats["critical"] += 1
        elif health["level"] == "warning":
            stats["warning"] += 1
        else:
            stats["healthy"] += 1

    return {"success": True, "devices": results, "summary": stats}


async def call_get_device_alarms(device_code: str, headers: Optional[Dict] = None) -> Dict:
    result = await _safe_request_async("GET", f"{MES_BASE_URL}/alarm", headers=headers or {})
    if not result["success"]:
        return result
    all_alarms = result["data"].get("data", [])
    if isinstance(all_alarms, dict):
        all_alarms = all_alarms.get("records", [])
    device_alarms = [
        a for a in all_alarms
        if a.get("deviceCode") == device_code or a.get("deviceName") == device_code
    ]
    return {"success": True, "device_code": device_code, "alarms_count": len(device_alarms),
            "alarms": device_alarms[-10:]}


async def call_get_device_trend(device_code: str, headers: Optional[Dict] = None) -> Dict:
    try:
        devices = await _get_all_devices(headers)
    except ToolUpstreamError as e:
        return {"success": False, "upstream_error": True, "error": str(e), "detail": e.detail}
    for d in devices:
        if d.get("deviceCode") == device_code or d.get("deviceName") == device_code:
            return {
                "success": True,
                "device_code": device_code,
                "device_name": d.get("deviceName", ""),
                "current": {
                    "temperature": d.get("temperature", d.get("deviceTemperature", 0)),
                    "rpm": d.get("rpm", d.get("deviceSpeed", d.get("spindleSpeed", 0))),
                    "vibration": d.get("vibration", d.get("deviceVibration", 0)),
                },
                "trend_analysis": {
                    "temperature_status": "normal" if float(d.get("temperature", 0) or 0) < 55 else "warning",
                    "rpm_status": "normal" if float(d.get("rpm", 0) or 0) > 0 else "stopped",
                    "recommendation": ("正常运行，无需干预" if float(d.get("temperature", 0) or 0) < 55
                                       else "建议降低负载或检查冷却系统"),
                },
            }
    return {"success": False, "error": f"设备 {device_code} 未找到"}


TOOL_DISPATCH = {
    "list_devices": call_list_devices,
    "get_device_detail": call_get_device_detail,
    "list_work_orders": call_list_work_orders,
    "get_work_order_detail": call_get_work_order_detail,
    "create_work_order": call_create_work_order,
    "list_process_templates": call_list_process_templates,
    "list_quality_records": call_list_quality_records,
    "get_planning_board": call_get_planning_board,
    "get_production_report": call_get_production_report,
    "list_production_lines": call_list_production_lines,
    "list_workstations": call_list_workstations,
    "list_boms": call_list_boms,
    "list_materials": call_list_materials,
    "get_inventory": call_get_inventory,
    "get_device_digital_twin": call_get_device_digital_twin,
    "get_all_device_health": call_get_all_device_health,
    "get_device_alarms": call_get_device_alarms,
    "get_device_trend": call_get_device_trend,
}


async def execute_tool(
    func_name: str,
    args: Dict[str, Any],
    headers: Optional[Dict] = None,
    confirmed: bool = False,
    user_id: str = "",
) -> Dict[str, Any]:
    """统一工具执行器 — 变更需确认 + 超时保护 + 参数校验 + 错误规范化

    返回结构统一为 {success, data..., error?}，异常绝不会向上抛出。

    变更类工具（MUTATING_TOOLS，如 create_work_order）在 ``confirmed=False`` 时
    **不会执行**，而是返回 ``pending_confirmation`` + ``confirmation_token``，
    必须由客户端显式批准并回传令牌后才会真正调用后端写接口。
    令牌绑定调用者 user_id、工具名、参数与过期时间，且只能消费一次（防重放）。
    """
    if func_name == "query_device_docs":
        # 知识库工具由调用方（AgentService）注入 KnowledgeBase 实例执行
        raise ValueError("query_device_docs 需由 AgentService 通过 KnowledgeBase 执行")

    handler = TOOL_DISPATCH.get(func_name)
    if handler is None:
        return {"success": False, "error": f"未知工具: {func_name}"}

    # ---- 变更类工具：强制人工确认闸门 ----
    if is_mutating_tool(func_name):
        if not confirmed:
            token = build_confirmation_token(func_name, args, user_id=user_id)
            try:
                from src.services.audit_store import write_audit_event
                write_audit_event(
                    "ai.write.request", "PENDING", resource_id=func_name,
                    actor_user_id=user_id, actor_name=str(user_id or "ai-user"),
                    detail={"tool": func_name, "args": {k: v for k, v in args.items() if k != "confirmation_token"}},
                )
            except Exception:
                pass
            return {
                "success": False,
                "pending_confirmation": True,
                "tool": func_name,
                "args": args,
                "confirmation_token": token,
                "expires_in": _CONFIRM_TTL_SECONDS,
                "error": (
                    f"工具 {func_name} 会修改 MES 数据，已暂停执行，"
                    "需操作人确认后才会生效。"
                ),
            }
        supplied = args.get("confirmation_token")
        verified = _verify_confirmation_token(func_name, args, supplied, user_id)
        if verified is None:
            return {
                "success": False,
                "error": "确认令牌无效、已过期或参数已变更，请重新发起该操作",
                "tool": func_name,
            }
        exp, nonce = verified
        if not _consume_confirmation_nonce(nonce, exp):
            return {
                "success": False,
                "error": "确认令牌已使用，请勿重复提交",
                "tool": func_name,
            }

    try:
        if headers:
            args = {**args, "headers": headers}
        args = {k: v for k, v in args.items() if k != "confirmation_token"}
        result = await asyncio.wait_for(handler(**args), timeout=_HTTP_TIMEOUT + 5)
        if not isinstance(result, dict):
            if is_mutating_tool(func_name) and confirmed:
                _audit_ai_write(func_name, args, "FAILURE", user_id, "invalid_result")
            return {"success": False, "error": f"工具 {func_name} 返回类型异常"}
        result.setdefault("success", True)
        if is_mutating_tool(func_name) and confirmed:
            _audit_ai_write(func_name, args, "SUCCESS" if result.get("success") else "FAILURE", user_id)
        return result
    except asyncio.TimeoutError:
        if is_mutating_tool(func_name) and confirmed:
            _audit_ai_write(func_name, args, "FAILURE", user_id, "timeout")
        return {"success": False, "error": f"工具 {func_name} 执行超时"}
    except ToolUpstreamError as e:
        logger.error("工具 %s 上游不可用: %s", func_name, e)
        if is_mutating_tool(func_name) and confirmed:
            _audit_ai_write(func_name, args, "FAILURE", user_id, "upstream_error")
        return {"success": False, "upstream_error": True, "error": str(e), "detail": e.detail}
    except Exception as e:
        logger.error("工具 %s 执行失败: %s", func_name, e)
        if is_mutating_tool(func_name) and confirmed:
            _audit_ai_write(func_name, args, "FAILURE", user_id, "execution_error")
        return {"success": False, "error": f"工具 {func_name} 执行失败，请稍后重试"}


def _audit_ai_write(func_name: str, args: Dict[str, Any], result: str, user_id: str, error: str = "") -> None:
    try:
        from src.services.audit_store import write_audit_event
        detail = {"tool": func_name, "args": {k: v for k, v in args.items() if k not in ("confirmation_token", "headers")}}
        if error:
            detail["error"] = error
        write_audit_event(
            "ai.write.execute", result, resource_id=func_name,
            actor_user_id=user_id, actor_name=str(user_id or "ai-user"), detail=detail,
        )
    except Exception:
        pass
