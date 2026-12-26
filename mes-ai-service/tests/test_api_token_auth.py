import pytest
from fastapi import HTTPException
from starlette.requests import Request

from src.security import require_permission, verify_token


def make_request(token: str) -> Request:
    scope = {
        "type": "http",
        "method": "GET",
        "path": "/api/v1/prediction/device/fault",
        "headers": [(b"authorization", f"Bearer {token}".encode())],
    }
    return Request(scope)


def test_verify_token_accepts_api_token_via_loader(monkeypatch):
    auth = {
        "user_id": 42,
        "status": 1,
        "deleted": 0,
        "token_version": 0,
        "role": "API_TOKEN",
        "permissions": {"device:view"},
    }
    payload = {
        "sub": "42",
        "username": "api-token:erp-sync",
        "role": "API_TOKEN",
        "scopes": ["device:view"],
    }
    calls = []

    def loader(token):
        calls.append(token)
        return {"auth": auth, "payload": payload}

    monkeypatch.setattr("src.security.load_api_token_auth", loader)
    request = make_request("mes_pat_test_token")

    result = verify_token(request)

    assert result == payload
    assert request.state.mes_user_auth is auth
    assert calls == ["mes_pat_test_token"]


def test_api_token_permission_respects_scopes():
    dependency = require_permission("device:view")
    request = make_request("unused")
    request.state.mes_user_auth = {"role": "API_TOKEN", "permissions": {"device:view"}}
    assert dependency(request, {"sub": "42"})["sub"] == "42"

    request.state.mes_user_auth = {"role": "API_TOKEN", "permissions": {"dashboard"}}
    with pytest.raises(HTTPException) as exc:
        dependency(request, {"sub": "42"})
    assert exc.value.status_code == 403


def test_verify_token_propagates_api_token_error(monkeypatch):
    def loader(token):
        raise HTTPException(status_code=401, detail="API Token 无效或已过期")

    monkeypatch.setattr("src.security.load_api_token_auth", loader)
    with pytest.raises(HTTPException) as exc:
        verify_token(make_request("mes_pat_expired"))
    assert exc.value.status_code == 401
