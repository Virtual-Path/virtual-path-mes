"""Best-effort audit log writer for AI write confirmations.

Uses the same ``sys_audit_log`` table and DB configuration as the Java services.
Audit failures never block the business action; they are logged and swallowed.
"""
import json
import logging
from datetime import datetime
from typing import Any, Dict, Optional

logger = logging.getLogger(__name__)


def write_audit_event(
    action: str,
    result: str,
    resource_type: str = "ai_tool",
    resource_id: Optional[str] = None,
    actor_user_id: Optional[str] = None,
    actor_name: Optional[str] = None,
    actor_type: str = "USER",
    detail: Optional[Dict[str, Any]] = None,
) -> None:
    if not action:
        return
    try:
        detail_json = None
        if detail:
            detail_json = json.dumps(detail, ensure_ascii=False, default=str)[:4000]
        logger.info(
            "AUDIT action=%s actor=%s target=%s:%s result=%s details=%s",
            action, actor_name or actor_type, resource_type, resource_id or "-", result, detail_json or "-",
        )
    except Exception:
        pass
    try:
        import pymysql
        from src.services.conversation_store import DB_CONFIG

        conn = pymysql.connect(**DB_CONFIG)
        try:
            with conn.cursor() as cur:
                cur.execute(
                    "INSERT INTO sys_audit_log "
                    "(actor_user_id, actor_name, actor_type, action, resource_type, resource_id, result, detail, create_time) "
                    "VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)",
                    (
                        int(actor_user_id) if str(actor_user_id or "").isdigit() else None,
                        (actor_name or "")[:100] or None,
                        (actor_type or "SYSTEM")[:20],
                        action[:100],
                        (resource_type or "")[:100] or None,
                        (resource_id or "")[:128] or None,
                        (result or "SUCCESS")[:20],
                        detail_json,
                        datetime.now(),
                    ),
                )
            conn.commit()
        finally:
            conn.close()
    except Exception as e:
        logger.warning("Persisting AI audit event failed (action=%s): %s", action, e)
