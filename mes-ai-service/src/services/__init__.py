"""src.services 包。

刻意**不做**任何重导出：之前 ``__init__`` 导入 InferenceService / FeatureEngineering
会导致任何 ``import src.services.xxx`` 都连带 import lightgbm + xgboost + onnxruntime，
只要其中任意一个缺失，整个服务都无法启动（Redis 存储这种跟 ML 毫无关系的模块也一样）。
现在 ML 依赖改成在模型模块内部惰性导入，包本身保持零重依赖。
"""

__all__: list = []