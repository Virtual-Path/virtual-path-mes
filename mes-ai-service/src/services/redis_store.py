"""Redis 统一辅助模块 — 连接管理 + 优雅降级

设计原则（保证改动不出问题）:
- Redis 不可用时所有方法静默返回 None/False/空，调用方走 MySQL 原路径
- 连接超时 1 秒，绝不让缓存拖慢业务
- 所有 key 带服务前缀，统一规范
"""
import json
import logging
import os
from typing import Any, Optional, List, Dict

import yaml

logger = logging.getLogger(__name__)

try:
    import redis as _redis
    REDIS_AVAILABLE = True
except ImportError:
    REDIS_AVAILABLE = False
    logger.warning("redis-py 未安装，Redis 缓存功能停用")

_config_path = os.path.join(os.path.dirname(__file__), "..", "..", "config.yaml")
try:
    with open(_config_path, "r", encoding="utf-8") as f:
        _yaml = yaml.safe_load(f) or {}
except Exception:
    _yaml = {}

_rc = _yaml.get("redis", {})


class RedisStore:
    """Redis 客户端封装 — 所有操作 try/except，失败即降级

    降级不再是"完全静默"：连接失败在初始化时告警一次，运行期异常首次出现时
    以 WARNING 记录（同一类错误只记一次），避免刷屏又不至于完全不可见。
    """

    def __init__(self):
        self.client = None
        self.enabled = False
        self.degraded_reason: Optional[str] = None
        self._warned: set = set()
        self._init()

    def _warn_once(self, op: str, err: Exception) -> None:
        """同一种错误只告警一次，避免 Redis 挂掉时刷屏"""
        key = f"{type(err).__name__}"
        if key in self._warned:
            logger.debug("Redis %s 失败(已告警过): %s", op, err)
            return
        self._warned.add(key)
        logger.warning("Redis %s 失败，缓存降级(仅告警一次): %s", op, err)

    def _init(self):
        if not REDIS_AVAILABLE:
            self.degraded_reason = "redis-py 未安装"
            return
        host = os.getenv("REDIS_HOST") or _rc.get("host", "localhost")
        try:
            port = int(os.getenv("REDIS_PORT") or _rc.get("port", 6379))
        except (TypeError, ValueError):
            port = 6379
        try:
            db = int(os.getenv("REDIS_DB") or _rc.get("db", 0))
        except (TypeError, ValueError):
            db = 0
        # 环境变量优先：REDIS_PASSWORD 之前被完全忽略
        password = os.getenv("REDIS_PASSWORD") or _rc.get("password") or None
        try:
            self.client = _redis.Redis(
                host=host,
                port=port,
                db=db,
                password=password,
                socket_connect_timeout=1,
                socket_timeout=1,
                socket_keepalive=True,
                decode_responses=True,
            )
            self.client.ping()
            self.enabled = True
            logger.info("Redis 已连接 (%s:%s/db%s)，缓存层生效", host, port, db)
        except Exception as e:
            self.client = None
            self.degraded_reason = str(e)
            logger.warning("Redis 连接失败(%s:%s)，缓存降级为直连 MySQL: %s", host, port, e)

    # ---------- 基础操作 ----------

    def get(self, key: str) -> Optional[str]:
        try:
            return self.client.get(key) if self.client else None
        except Exception as e:
            self._warn_once("GET", e)
            return None

    def setex(self, key: str, ttl: int, value: str) -> bool:
        try:
            return bool(self.client.setex(key, ttl, value)) if self.client else False
        except Exception as e:
            self._warn_once("SETEX", e)
            return False

    def delete(self, *keys: str) -> int:
        try:
            return int(self.client.delete(*keys)) if self.client else 0
        except Exception as e:
            self._warn_once("DEL", e)
            return 0

    def setnx(self, key: str, value: str, ttl: Optional[int] = None) -> bool:
        """SETNX 分布式锁 — 成功返回 True（ttl 通过 SET EX 原子生效）"""
        try:
            if not self.client:
                return False
            if ttl:
                ok = self.client.set(key, value, nx=True, ex=ttl)
            else:
                ok = self.client.set(key, value, nx=True)
            return bool(ok)
        except Exception as e:
            self._warn_once("SETNX", e)
            return False

    def incr(self, key: str, ttl: Optional[int] = None) -> Optional[int]:
        """原子自增并在首次计数时设置 TTL；Redis 不可用时返回 None（调用方应降级）"""
        try:
            if not self.client:
                return None
            script = (
                "local v = redis.call('INCR', KEYS[1]) "
                "if v == 1 and tonumber(ARGV[1]) > 0 then redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1])) end "
                "return v"
            )
            return int(self.client.eval(script, 1, key, ttl or 0))
        except Exception as e:
            self._warn_once("INCR", e)
            return None

    def expire(self, key: str, ttl: int) -> bool:
        try:
            return bool(self.client.expire(key, ttl)) if self.client else False
        except Exception as e:
            self._warn_once("EXPIRE", e)
            return False

    def publish(self, channel: str, message: str) -> int:
        try:
            return int(self.client.publish(channel, message)) if self.client else 0
        except Exception as e:
            self._warn_once("PUBLISH", e)
            return 0

    # ---------- ZSet（有序集合，用于"最近 N 条"场景） ----------

    def zadd(self, key: str, mapping: Dict[str, float]) -> int:
        try:
            return int(self.client.zadd(key, mapping)) if self.client else 0
        except Exception as e:
            self._warn_once("ZADD", e)
            return 0

    def zrevrange(self, key: str, start: int = 0, end: int = -1) -> List[str]:
        try:
            return list(self.client.zrevrange(key, start, end)) if self.client else []
        except Exception as e:
            self._warn_once("ZREVRANGE", e)
            return []

    def zrem(self, key: str, *members: str) -> int:
        try:
            return int(self.client.zrem(key, *members)) if self.client else 0
        except Exception as e:
            self._warn_once("ZREM", e)
            return 0

    def zremrangebyrank(self, key: str, start: int, end: int) -> int:
        try:
            return int(self.client.zremrangebyrank(key, start, end)) if self.client else 0
        except Exception as e:
            self._warn_once("ZREMRANGEBYRANK", e)
            return 0

    def zcard(self, key: str) -> int:
        try:
            return int(self.client.zcard(key)) if self.client else 0
        except Exception as e:
            self._warn_once("ZCARD", e)
            return 0

    # ---------- JSON 便捷 ----------

    def get_json(self, key: str) -> Optional[Any]:
        raw = self.get(key)
        if raw is None:
            return None
        try:
            return json.loads(raw)
        except Exception:
            return None

    def set_json(self, key: str, ttl: int, value: Any) -> bool:
        return self.setex(key, ttl, json.dumps(value, ensure_ascii=False, default=str))


redis_store = RedisStore()
