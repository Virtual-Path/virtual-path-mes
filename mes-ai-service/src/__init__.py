"""MES AI Service 包入口。

在任何业务模块 import 前加载项目根目录 .env，确保通过
`uvicorn src.app:create_app --factory` 等入口启动时环境变量也已就绪
（此前只在 main.py / create_app 内部加载，模块级单例读取 env 时尚未加载）。
"""
from src.env_loader import load_project_env

load_project_env()
