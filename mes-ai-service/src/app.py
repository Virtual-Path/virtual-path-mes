"""FastAPI 应用构建模块"""
from contextlib import asynccontextmanager

from fastapi import Depends, FastAPI
from fastapi.middleware.cors import CORSMiddleware
from fastapi.openapi.docs import get_redoc_html, get_swagger_ui_html
from fastapi.openapi.utils import get_openapi

from src.security import verify_token
from src.schemas.schemas import ModelStatusResponse
from src.services.inference_service import InferenceService
from src.services.conversation_store import init_db
from src.env_loader import load_project_env
from src.router.prediction import router as prediction_router
from src.router.llm import router as llm_router
from src.router.analysis import router as analysis_router
from src.router.agent import router as agent_router
from src.router.form_check import router as form_check_router
from src.router.predictive import router as predictive_router
from src.router.orchestrator import router as orchestrator_router, close_orchestrator
from src.services.ai_metrics import record_http_request, render_prometheus, snapshot as ai_metrics_snapshot
from datetime import datetime, timezone
import yaml
import os
import logging

logger = logging.getLogger(__name__)

config_path = os.path.join(os.path.dirname(__file__), "..", "config.yaml")
with open(config_path, "r", encoding="utf-8") as f:
    config = yaml.safe_load(f)

inference_service = InferenceService(config)

#: 关闭 /docs /redoc /openapi.json（生产环境暴露完整接口结构无收益且方便攻击面测绘）
DOCS_ENABLED = os.getenv("AI_ENABLE_DOCS", "false").strip().lower() in ("1", "true", "yes", "on")


@asynccontextmanager
async def lifespan(app: FastAPI):
    yield
    # 关闭进程级 LLM 单例底层的 httpx 连接池
    try:
        from src.services.llm_service import close_llm_service
        close_llm_service()
    except Exception as e:  # pragma: no cover - 关闭失败不应影响退出
        logger.warning("关闭 LLM 客户端失败: %s", e)
    try:
        close_orchestrator()
    except Exception as e:  # pragma: no cover
        logger.warning("关闭编排器失败: %s", e)


def create_app() -> FastAPI:
    """创建并配置 FastAPI 应用实例。

    注意：``load_project_env()`` 在这里调用（幂等），而**不是**只在 main.py 里。
    运维文档给出的开发命令是
    ``uvicorn src.app:create_app --factory``，那条路径完全不经过 main.py，
    于是 JWT_SECRET / ZHIPU_API_KEY / MYSQL_PASSWORD 全部缺失，
    每个业务接口都 500 ``{"detail":"JWT_SECRET 未配置"}``。
    """
    # 必须早于任何读取 os.environ 的业务模块初始化
    load_project_env()

    init_db()
    logger.info("对话历史数据库已初始化")
    app = FastAPI(
        title="MES AI Service",
        description="虚拟路径AI服务 - 质量预测与产量预测",
        version="1.0.0",
        # 文档默认关闭；显式开启时也放在鉴权之后（见下方受保护的 /docs）
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
        lifespan=lifespan,
    )

    app.add_middleware(
        CORSMiddleware,
        allow_origins=[
            origin.strip()
            for origin in os.getenv(
                "CORS_ALLOWED_ORIGINS", "http://localhost:3000,http://localhost:5173"
            ).split(",")
            if origin.strip() and origin.strip() != "*"
        ],
        allow_credentials=True,
        allow_methods=["*"],
        allow_headers=["*"],
    )

    @app.middleware("http")
    async def attach_token_context(request, call_next):
        """把请求携带的 JWT 存入 contextvar，供 Agent 工具调用后端时透传。

        注意：不能用 FastAPI 依赖（dependencies）做这件事——依赖与端点之间
        contextvar 不传播，导致工具调用丢失 Authorization 头（401）。
        """
        auth = request.headers.get("Authorization", "")
        if auth.startswith("Bearer "):
            from src.security import set_token
            set_token(auth[len("Bearer "):].strip())
        try:
            response = await call_next(request)
        except Exception:
            record_http_request(request.method, request.url.path, 500)
            raise
        record_http_request(request.method, request.url.path, response.status_code)
        return response

    # 除健康检查外，所有业务接口必须携带有效 JWT（与后端网关密钥一致）
    auth_deps = [Depends(verify_token)]

    @app.get("/api/v1/health")
    async def health_check():
        return {"status": "healthy", "timestamp": datetime.now(timezone.utc).isoformat()}

    @app.get("/metrics", include_in_schema=False)
    async def prometheus_metrics():
        """Prometheus text exposition (scrape on internal network only)."""
        from fastapi.responses import Response
        return Response(content=render_prometheus(), media_type="text/plain; version=0.0.4; charset=utf-8")

    @app.get("/api/v1/metrics", dependencies=auth_deps)
    async def ai_metrics():
        """Authenticated JSON snapshot for the AI operations UI."""
        return {"success": True, "data": ai_metrics_snapshot(), "timestamp": datetime.now(timezone.utc)}

    # 模型状态：移入鉴权之后（之前任何人都能拉到模型元信息），
    # 且报告**真实**后端（onnx / pickle / none）而不是硬编码 lightgbm，
    # last_trained 来自模型文件真实 mtime，不是 datetime.utcnow()。
    @app.get("/api/v1/model/status", response_model=ModelStatusResponse,
             dependencies=auth_deps)
    async def model_status():
        return ModelStatusResponse(
            quality_model=inference_service.get_quality_model_status(),
            production_model=inference_service.get_production_model_status(),
            last_trained=inference_service.get_last_trained() or datetime.now(timezone.utc),
        )

    # ---- 可选文档（仅在 AI_ENABLE_DOCS=true 时开放，且始终需要有效 JWT）----
    if DOCS_ENABLED:
        @app.get("/openapi.json", include_in_schema=False)
        async def protected_openapi(_: dict = Depends(verify_token)):
            return get_openapi(title=app.title, version=app.version, routes=app.routes)

        @app.get("/docs", include_in_schema=False)
        async def protected_swagger_ui(_: dict = Depends(verify_token)):
            return get_swagger_ui_html(openapi_url="/openapi.json", title=f"{app.title} - API")

        @app.get("/redoc", include_in_schema=False)
        async def protected_redoc(_: dict = Depends(verify_token)):
            return get_redoc_html(openapi_url="/openapi.json", title=f"{app.title} - API")
    else:
        logger.info("API 文档已禁用（如需开启请设置 AI_ENABLE_DOCS=true）")

    app.include_router(prediction_router, dependencies=auth_deps)
    app.include_router(llm_router, dependencies=auth_deps)
    app.include_router(analysis_router, dependencies=auth_deps)
    app.include_router(agent_router, dependencies=auth_deps)
    app.include_router(form_check_router, dependencies=auth_deps)
    app.include_router(predictive_router, dependencies=auth_deps)
    app.include_router(orchestrator_router, dependencies=auth_deps)

    return app