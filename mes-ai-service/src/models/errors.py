"""模型层公共异常。

设计原则：模型不可用时必须显式失败，绝不用伪造的概率/产量冒充模型输出
（否则 API 会以 HTTP 200 返回一个凭空捏造的 PASS）。
"""


class ModelNotAvailableError(RuntimeError):
    """模型文件缺失/损坏/加载失败，无法给出真实预测。

    调用方（路由层）应转换为 HTTP 503，并明确告知"模型不可用"，
    而不是返回一个编造的概率值。
    """

    def __init__(self, model_name: str, detail: str = ""):
        self.model_name = model_name
        self.detail = detail or "模型文件缺失或加载失败"
        super().__init__(f"{model_name} 模型不可用: {self.detail}")