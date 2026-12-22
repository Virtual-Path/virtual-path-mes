# Virtual Path MES - AI 服务镜像（CPU-only，无 torch/CUDA）
# 构建：docker build -t mes-ai-service .
# Python 版本与本地开发环境一致（README 技术栈为 3.12）
FROM python:3.15-slim

# pip 镜像源。默认官方 PyPI —— 清华源只作为显式覆盖的可选项，
# 避免在非预期的网络环境里拉到来历不明的镜像。
# 国内加速：--build-arg PIP_INDEX=https://pypi.tuna.tsinghua.edu.cn/simple
ARG PIP_INDEX=https://pypi.org/simple

WORKDIR /app

COPY requirements.txt ./
RUN pip install --no-cache-dir --upgrade pip -i ${PIP_INDEX} && \
    pip install --no-cache-dir -r requirements.txt -i ${PIP_INDEX}

COPY src/ ./src/
COPY knowledge/ ./knowledge/
COPY config.yaml ./config.yaml

# 以非 root 用户运行：容器逃逸时不再直接拿到宿主 root
RUN groupadd --system mes && \
    useradd --system --gid mes --home-dir /app --shell /usr/sbin/nologin mes && \
    chown -R mes:mes /app
USER mes

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    AI_HOST=0.0.0.0

EXPOSE 8087

# slim 镜像无 curl，用标准库 urllib 做健康检查（/api/v1/health 无需鉴权）
HEALTHCHECK --interval=30s --timeout=5s --retries=3 --start-period=30s \
  CMD python -c "import urllib.request; urllib.request.urlopen('http://localhost:8087/api/v1/health', timeout=3)" || exit 1

CMD ["python", "-m", "src.main"]
