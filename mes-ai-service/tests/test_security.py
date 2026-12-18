"""JWT 校验矩阵测试。

覆盖审计发现的漏洞：
  * ``exp`` 缺失   → 之前 ``isinstance(exp, (int, float)) and exp < time.time()``
                     判定为 False，token 被永久接受
  * ``exp`` 为字符串 → 同上（"0" 这种字符串也被接受）
  * ``alg`` 由攻击者控制 → 之前直接用 header["alg"] 选摘要
"""
import base64
import hashlib
import hmac
import json
import os
import time

import pytest
from fastapi import HTTPException

from src.security import ALLOWED_ALGORITHMS, current_user, decode_jwt

SECRET = "unit-test-jwt-secret-value-0123456789"


@pytest.fixture(autouse=True)
def _jwt_env(monkeypatch):
    monkeypatch.setenv("JWT_SECRET", SECRET)
    monkeypatch.delenv("JWT_ISSUER", raising=False)
    monkeypatch.delenv("JWT_AUDIENCE", raising=False)


def _b64(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def make_token(payload: dict, alg: str = "HS256", secret: str = SECRET, tamper: bool = False) -> str:
    """构造一个 JWT（默认用正确的密钥签名）"""
    header = {"alg": alg, "typ": "JWT"}
    head = _b64(json.dumps(header).encode())
    body = _b64(json.dumps(payload).encode())
    sig = hmac.new(secret.encode(), f"{head}.{body}".encode(),
                   ALLOWED_ALGORITHMS.get(alg, hashlib.sha256)).digest()
    token = f"{head}.{body}.{_b64(sig)}"
    if tamper:
        # 改 payload 里的 sub，但保留原签名
        head2 = _b64(json.dumps(header).encode())
        body2 = _b64(json.dumps({**payload, "sub": "attacker"}).encode())
        token = f"{head2}.{body2}.{_b64(sig)}"
    return token


def _decode(token: str):
    return decode_jwt(token)


# ---------------- 合法场景 ----------------

def test_valid_future_exp_accepted():
    payload = {"sub": "alice", "exp": time.time() + 3600}
    assert _decode(make_token(payload))["sub"] == "alice"


# ---------------- exp 相关 ----------------

def test_missing_exp_rejected():
    """无 exp 的 token 之前会被接受（永不过期）—— 现在必须 401"""
    with pytest.raises(HTTPException) as ei:
        _decode(make_token({"sub": "alice"}))
    assert ei.value.status_code == 401
    assert "exp" in str(ei.value.detail)


@pytest.mark.parametrize("bad_exp", ["0", "abc", None, [], {}, True, False])
def test_non_numeric_exp_rejected(bad_exp):
    """字符串 "0"/布尔/列表等 exp 之前全部被放行 —— 现在必须 401"""
    with pytest.raises(HTTPException) as ei:
        _decode(make_token({"sub": "alice", "exp": bad_exp}))
    assert ei.value.status_code == 401


def test_past_exp_rejected():
    with pytest.raises(HTTPException) as ei:
        _decode(make_token({"sub": "alice", "exp": time.time() - 10}))
    assert ei.value.status_code == 401
    assert "过期" in str(ei.value.detail)


def test_exp_exactly_now_rejected():
    """exp == now 也应视为过期（用 <= 而非 <）"""
    with pytest.raises(HTTPException) as ei:
        _decode(make_token({"sub": "alice", "exp": time.time()}))
    assert ei.value.status_code == 401


# ---------------- 算法混淆 ----------------

def test_alg_none_rejected():
    """alg=none 的未签名 token 必须拒绝"""
    header = {"alg": "none", "typ": "JWT"}
    head = _b64(json.dumps(header).encode())
    body = _b64(json.dumps({"sub": "attacker", "exp": time.time() + 3600}).encode())
    for token in (f"{head}.{body}.", f"{head}.{body}."):
        with pytest.raises(HTTPException) as ei:
            _decode(token)
        assert ei.value.status_code == 401


def test_alg_confusion_hs512_rejected_when_signed_hs256():
    """用 HS256 签名的 token 改成声明 HS512 → 必须拒绝（不能盲信 header 的 alg）"""
    payload = {"sub": "alice", "exp": time.time() + 3600}
    real = make_token(payload, alg="HS256")
    head, body, sig = real.split(".")
    fake_head = _b64(json.dumps({"alg": "HS512", "typ": "JWT"}).encode())
    # 签名沿用 HS256 的 —— 若服务端按 header 选摘要就会通过
    with pytest.raises(HTTPException) as ei:
        _decode(f"{fake_head}.{body}.{sig}")
    assert ei.value.status_code == 401


def test_unknown_alg_rejected():
    payload = {"sub": "alice", "exp": time.time() + 3600}
    token = make_token(payload, alg="RS256")  # 用 HS256 摘要伪造
    with pytest.raises(HTTPException) as ei:
        _decode(token)
    assert ei.value.status_code == 401


def test_hs512_correctly_signed_accepted():
    """白名单内的 HS512 且签名正确 → 仍然接受（与 Java 端 jjwt 对齐）"""
    payload = {"sub": "alice", "exp": time.time() + 3600}
    assert _decode(make_token(payload, alg="HS512"))["sub"] == "alice"


# ---------------- 篡改 ----------------

def test_tampered_payload_rejected():
    payload = {"sub": "alice", "exp": time.time() + 3600}
    with pytest.raises(HTTPException) as ei:
        _decode(make_token(payload, tamper=True))
    assert ei.value.status_code == 401


def test_wrong_secret_rejected():
    payload = {"sub": "alice", "exp": time.time() + 3600}
    with pytest.raises(HTTPException) as ei:
        _decode(make_token(payload, secret="a-completely-different-secret"))
    assert ei.value.status_code == 401


@pytest.mark.parametrize("token", ["", "abc", "a.b", "a.b.c.d", "..", "not.a.token"])
def test_malformed_tokens_rejected(token):
    with pytest.raises(HTTPException) as ei:
        _decode(token)
    assert ei.value.status_code == 401


# ---------------- nbf / iss / aud ----------------

def test_nbf_in_future_rejected():
    payload = {"sub": "alice", "exp": time.time() + 3600, "nbf": time.time() + 600}
    with pytest.raises(HTTPException) as ei:
        _decode(payload and make_token(payload))
    assert ei.value.status_code == 401


def test_nbf_in_past_accepted():
    payload = {"sub": "alice", "exp": time.time() + 3600, "nbf": time.time() - 600}
    assert _decode(make_token(payload))["sub"] == "alice"


def test_iss_checked_when_configured(monkeypatch):
    monkeypatch.setenv("JWT_ISSUER", "mes-auth")
    good = {"sub": "alice", "exp": time.time() + 3600, "iss": "mes-auth"}
    assert _decode(make_token(good))["sub"] == "alice"
    bad = {"sub": "alice", "exp": time.time() + 3600, "iss": "evil"}
    with pytest.raises(HTTPException) as ei:
        _decode(make_token(bad))
    assert ei.value.status_code == 401


def test_aud_checked_when_configured(monkeypatch):
    monkeypatch.setenv("JWT_AUDIENCE", "mes-ai")
    good = {"sub": "alice", "exp": time.time() + 3600, "aud": "mes-ai"}
    assert _decode(make_token(good))["sub"] == "alice"
    bad = {"sub": "alice", "exp": time.time() + 3600, "aud": "other"}
    with pytest.raises(HTTPException) as ei:
        _decode(make_token(bad))
    assert ei.value.status_code == 401


# ---------------- current_user ----------------

def test_current_user_from_sub():
    assert current_user({"sub": "alice"}) == "alice"


def test_current_user_requires_identity():
    """没有身份声明的 token 不能退化成共享的 "default" 账号"""
    with pytest.raises(HTTPException) as ei:
        current_user({"exp": time.time() + 3600})
    assert ei.value.status_code == 401