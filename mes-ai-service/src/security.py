"""JWT 鉴权（HS256 家族，标准库实现，无第三方依赖）。

与 Java 后端 JwtUtils（jjwt）签名算法一致：
  base64url(header).base64url(payload).base64url(hmac(header.payload, JWT_SECRET))

安全约束（曾经的漏洞）：
  * ``exp`` 缺失 / 非数字时必须拒绝 —— 否则 token 永不过期
  * 摘要算法必须来自服务端白名单并与 header 声明**一致** ——
    不能让攻击者用 header 里的 alg 决定我们用哪种 HMAC
  * ``nbf`` / ``iss`` / ``aud`` 存在时必须校验
  * 账号状态 / token_version 实时校验 —— 禁用账号、改密/重置密码后的旧 Token 立即失效
  * AI 接口按后端 RBAC 权限码二次鉴权（ADMIN 放行）
"""
import base64
import hashlib
import hmac
import json
import logging
import os
import time
from contextvars import ContextVar
from datetime import datetime
from typing import Any, Callable, Dict, Optional

from fastapi import Depends, HTTPException, Request

logger = logging.getLogger(__name__)

_current_token: ContextVar[str] = ContextVar("mes_user_token", default="")

#: 服务端允许的签名算法（与 Java 端 jjwt 保持一致）。
#: 密钥长度决定实际使用的算法（48 字节密钥 → HS384），但必须落在本白名单内。
ALLOWED_ALGORITHMS: Dict[str, Any] = {
    "HS256": hashlib.sha256,
    "HS384": hashlib.sha384,
    "HS512": hashlib.sha512,
}


def _expected_issuer() -> str:
    """动态读取预期签发者（支持测试用 monkeypatch.setenv 在运行时切换）"""
    return os.environ.get("JWT_ISSUER", "").strip()


def _expected_audience() -> str:
    """动态读取预期受众（支持测试用 monkeypatch.setenv 在运行时切换）"""
    return os.environ.get("JWT_AUDIENCE", "").strip()


def get_token() -> str:
    """返回当前请求线程的 JWT（供内部工具调用后端 API 时透传）"""
    return _current_token.get()


def set_token(token: str) -> None:
    _current_token.set(token)


def _b64url_decode(s: str) -> bytes:
    padding = "=" * (-len(s) % 4)
    return base64.urlsafe_b64decode(s + padding)


def _b64url_encode(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def _require_numeric_claim(payload: Dict[str, Any], claim: str) -> float:
    """读取必需的数值型时间声明；缺失或非数字一律 401"""
    if claim not in payload:
        raise HTTPException(status_code=401, detail=f"Token 缺少 {claim} 声明")
    value = payload[claim]
    # bool 是 int 的子类，必须显式排除
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise HTTPException(status_code=401, detail=f"Token {claim} 声明类型无效")
    return float(value)


def decode_jwt(token: str) -> dict:
    """校验并解码 HS256/384/512 JWT。"""
    secret = os.environ.get("JWT_SECRET", "")
    if not secret:
        raise HTTPException(status_code=500, detail="JWT_SECRET 未配置")

    parts = token.split(".")
    if len(parts) != 3 or not all(parts):
        raise HTTPException(status_code=401, detail="Token 无效")

    try:
        header = json.loads(_b64url_decode(parts[0]))
        payload = json.loads(_b64url_decode(parts[1]))
    except Exception:
        raise HTTPException(status_code=401, detail="Token 内容无效")
    if not isinstance(header, dict) or not isinstance(payload, dict):
        raise HTTPException(status_code=401, detail="Token 内容无效")

    # ---- 算法白名单：先校验声明，再据此选摘要（不再盲信攻击者控制的 alg）----
    alg = header.get("alg")
    if not isinstance(alg, str):
        raise HTTPException(status_code=401, detail="Token 缺少签名算法声明")
    if alg == "none" or alg.lower().endswith("none"):
        raise HTTPException(status_code=401, detail="Token 签名算法无效")
    hash_mod = ALLOWED_ALGORITHMS.get(alg)
    if hash_mod is None:
        raise HTTPException(status_code=401, detail=f"不支持的签名算法: {alg}")
    if header.get("typ") not in (None, "JWT", "jwt"):
        raise HTTPException(status_code=401, detail="Token 类型无效")

    header_payload = f"{parts[0]}.{parts[1]}".encode()
    expected = _b64url_encode(hmac.new(secret.encode(), header_payload, hash_mod).digest())
    if not hmac.compare_digest(expected, parts[2]):
        raise HTTPException(status_code=401, detail="Token 签名无效")

    now = time.time()

    # ---- exp 必须存在且为数字 ----
    exp = _require_numeric_claim(payload, "exp")
    if exp <= now:
        raise HTTPException(status_code=401, detail="登录已过期")

    # ---- nbf / iss / aud：存在即校验 ----
    if "nbf" in payload:
        nbf = payload["nbf"]
        if isinstance(nbf, bool) or not isinstance(nbf, (int, float)):
            raise HTTPException(status_code=401, detail="Token nbf 声明类型无效")
        if float(nbf) > now:
            raise HTTPException(status_code=401, detail="Token 尚未生效")

    if _expected_issuer():
        issuer = payload.get("iss")
        if not isinstance(issuer, str) or issuer != _expected_issuer():
            raise HTTPException(status_code=401, detail="Token 签发者无效")

    if _expected_audience():
        aud = payload.get("aud")
        aud_ok = (
            aud == _expected_audience()
            or (isinstance(aud, list) and _expected_audience() in aud)
        )
        if not aud_ok:
            raise HTTPException(status_code=401, detail="Token 受众无效")

    return payload


def _user_id_from_payload(payload: Dict[str, Any]) -> int:
    """JWT sub 必须是数字用户 ID（与 Java 端 subject=userId 对齐）"""
    sub = payload.get("sub")
    if isinstance(sub, bool) or not isinstance(sub, (str, int)):
        raise HTTPException(status_code=401, detail="Token 缺少用户身份声明 (sub)")
    try:
        return int(str(sub).strip())
    except (TypeError, ValueError):
        raise HTTPException(status_code=401, detail="Token 用户身份无效")


def _token_version_from_payload(payload: Dict[str, Any]) -> int:
    """读取 tokenVersion 声明；旧版本 Token 没有该声明，一律拒绝"""
    if "tokenVersion" not in payload:
        raise HTTPException(status_code=401, detail="Token版本无效，请重新登录")
    value = payload["tokenVersion"]
    if isinstance(value, bool) or not isinstance(value, (int, float)) or int(value) != value:
        raise HTTPException(status_code=401, detail="Token版本声明类型无效")
    return int(value)


def load_user_auth(user_id: int) -> Optional[Dict[str, Any]]:
    """实时读取用户状态、Token 版本与 RBAC 权限码。

    数据库不可用时 fail-closed（503），绝不跳过账号状态/权限校验。
    测试可通过 monkeypatch 替换本函数。
    """
    try:
        import pymysql
        from src.services.conversation_store import DB_CONFIG

        conn = pymysql.connect(**DB_CONFIG)
        try:
            with conn.cursor() as cur:
                cur.execute(
                    "SELECT id, status, deleted, token_version, role, role_id "
                    "FROM sys_user WHERE id = %s AND deleted = 0 LIMIT 1",
                    (user_id,),
                )
                row = cur.fetchone()
                if not row:
                    return None
                permissions: set[str] = set()
                role = str(row.get("role") or "")
                role_id = row.get("role_id")
                if role.upper() != "ADMIN" and role_id is not None:
                    cur.execute(
                        "SELECT p.permission_code FROM sys_role_permission rp "
                        "JOIN sys_permission p ON p.id = rp.permission_id "
                        "WHERE rp.role_id = %s AND p.deleted = 0",
                        (role_id,),
                    )
                    for perm_row in cur.fetchall() or []:
                        code = perm_row.get("permission_code")
                        if code:
                            permissions.add(str(code))
                return {
                    "user_id": int(row["id"]),
                    "status": row.get("status"),
                    "deleted": row.get("deleted") or 0,
                    "token_version": int(row.get("token_version") or 0),
                    "role": role,
                    "role_id": role_id,
                    "permissions": permissions,
                }
        finally:
            conn.close()
    except HTTPException:
        raise
    except Exception as e:
        logger.error("加载用户鉴权信息失败（fail-closed）: %s", e)
        raise HTTPException(status_code=503, detail="鉴权服务暂不可用，请稍后重试")


API_TOKEN_PREFIX = "mes_pat_"


def load_api_token_auth(token: str) -> Dict[str, Any]:
    """Validate a scoped API token directly against ``sys_api_token`` (fail-closed).

    Returns ``{"auth": ..., "payload": ...}`` compatible with ``verify_token``.
    """
    token_hash = hashlib.sha256(token.encode("utf-8")).hexdigest()
    try:
        import pymysql
        from src.services.conversation_store import DB_CONFIG

        conn = pymysql.connect(**DB_CONFIG)
        try:
            with conn.cursor() as cur:
                cur.execute(
                    "SELECT id, name, scopes, owner_user_id, expires_at, revoked_at, last_used_at "
                    "FROM sys_api_token WHERE token_hash = %s AND deleted = 0 LIMIT 1",
                    (token_hash,),
                )
                row = cur.fetchone()
                now = datetime.now()
                if not row or row.get("revoked_at") is not None:
                    raise HTTPException(status_code=401, detail="API Token 无效或已过期")
                expires_at = row.get("expires_at")
                if not expires_at or expires_at <= now:
                    raise HTTPException(status_code=401, detail="API Token 无效或已过期")
                scopes = {
                    part.strip()
                    for part in str(row.get("scopes") or "").split(",")
                    if part.strip()
                }
                if not scopes:
                    raise HTTPException(status_code=401, detail="API Token 未配置权限范围")
                owner_user_id = int(row["owner_user_id"])

                cur.execute(
                    "SELECT id, status, deleted FROM sys_user WHERE id = %s AND deleted = 0 LIMIT 1",
                    (owner_user_id,),
                )
                owner = cur.fetchone()
                if not owner or owner.get("status") != 1 or owner.get("deleted") not in (0, None):
                    raise HTTPException(status_code=401, detail="API Token 所属账号已禁用或不存在")

                last_used = row.get("last_used_at")
                if last_used is None or (now - last_used).total_seconds() > 60:
                    cur.execute(
                        "UPDATE sys_api_token SET last_used_at = %s WHERE id = %s",
                        (now, row["id"]),
                    )
                    conn.commit()

                name = str(row.get("name") or "")
                auth = {
                    "user_id": owner_user_id,
                    "status": 1,
                    "deleted": 0,
                    "token_version": 0,
                    "role": "API_TOKEN",
                    "role_id": None,
                    "permissions": scopes,
                }
                payload = {
                    "sub": str(owner_user_id),
                    "username": f"api-token:{name}",
                    "role": "API_TOKEN",
                    "scopes": sorted(scopes),
                }
                return {"auth": auth, "payload": payload}
        finally:
            conn.close()
    except HTTPException:
        raise
    except Exception as e:
        logger.error("加载 API Token 鉴权信息失败（fail-closed）: %s", e)
        raise HTTPException(status_code=503, detail="鉴权服务暂不可用，请稍后重试")


def verify_token(request: Request) -> dict:
    """FastAPI 依赖：校验 Authorization: Bearer <JWT 或 API Token>、黑名单、账号状态与 token_version。"""
    auth_header = request.headers.get("Authorization", "")
    if not auth_header.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="未登录或Token缺失")
    token = auth_header[len("Bearer "):].strip()

    if token.startswith(API_TOKEN_PREFIX):
        result = load_api_token_auth(token)
        try:
            request.state.mes_user_auth = result["auth"]
        except Exception:
            pass
        payload = result["payload"]
        logger.info(
            "AUDIT action=api_token.use actor=api_token:%s target=%s %s result=SUCCESS details=name=%s",
            payload.get("sub"), request.method, request.url.path, payload.get("username"),
        )
        return payload

    payload = decode_jwt(token)

    # 与 Java 网关/服务共享同一 Redis 黑名单 key：auth:blacklist:<sha256(token)>（DB 0）
    try:
        from src.services.redis_store import redis_store
        if redis_store.enabled and redis_store.client is not None:
            key = "auth:blacklist:" + hashlib.sha256(token.encode("utf-8")).hexdigest()
            if redis_store.client.exists(key):
                raise HTTPException(status_code=401, detail="Token已失效，请重新登录")
    except HTTPException:
        raise
    except Exception as e:
        # fail-closed：Redis 黑名单查询失败时拒绝请求，避免已登出 Token 被继续使用
        logger.error("查询 Token 黑名单失败（Redis 不可用，fail-closed 拒绝请求）: %s", e)
        raise HTTPException(status_code=503, detail="鉴权服务暂不可用，请稍后重试")

    user_id = _user_id_from_payload(payload)
    token_version = _token_version_from_payload(payload)
    auth = load_user_auth(user_id)
    if not auth or auth.get("status") != 1 or auth.get("deleted") not in (0, None):
        raise HTTPException(status_code=401, detail="账号已禁用或不存在，请重新登录")
    if int(auth.get("token_version") or 0) != token_version:
        raise HTTPException(status_code=401, detail="登录状态已失效，请重新登录")

    try:
        request.state.mes_user_auth = auth
    except Exception:
        pass
    return payload


def require_permission(permission_code: str) -> Callable[..., dict]:
    """生成 FastAPI 依赖：校验当前用户是否拥有指定权限码（ADMIN 放行）。"""

    def _dependency(
        request: Request,
        payload: Dict[str, Any] = Depends(verify_token),
    ) -> dict:
        auth = getattr(request.state, "mes_user_auth", None)
        if not auth:
            auth = load_user_auth(_user_id_from_payload(payload))
            if not auth or auth.get("status") != 1 or auth.get("deleted") not in (0, None):
                raise HTTPException(status_code=401, detail="账号已禁用或不存在，请重新登录")
        if str(auth.get("role") or "").upper() == "ADMIN":
            return payload
        if permission_code in (auth.get("permissions") or set()):
            return payload
        raise HTTPException(status_code=403, detail="无权限访问该资源")

    return _dependency


def current_user(payload: Dict[str, Any]) -> str:
    """从已校验的 JWT payload 提取调用者身份。

    绝不允许客户端通过查询参数/请求体指定 user_id —— 那等于没有鉴权。
    优先 sub，其次 userId/username；都没有时拒绝（401），不允许退化成共享的
    "default" 账号。
    """
    for claim in ("sub", "userId", "userName", "username"):
        value = payload.get(claim)
        if isinstance(value, (str, int)) and str(value).strip():
            return str(value).strip()[:50]
    raise HTTPException(status_code=401, detail="Token 缺少用户身份声明 (sub)")
