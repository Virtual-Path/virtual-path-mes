[English](README.md) | **简体中文**

# 视觉识别

Virtual Path MES 的品牌资产套件。徽标是一块 180° 对称的切角底板 —— 一个在左上角和右下角沿 45° 切去两角的方形 —— 其上承载三层嵌套的 V 形折线（chevron）：一个层叠的 delta，外层 V 形为路径蓝（path blue），内部两层则在底板上反色呈现。`MES` 字标使用同一套 45° 几何语言构建，仅采用水平、垂直和对角线边缘；其中的 `M` 带有一个路径蓝色的 V 形核心，呼应徽标的 V 形。每项资产都通过 Sigilgen MCP 的 `render_scene` 工具渲染为可编辑的 `.scene.json` 文档。每个 SVG 均为扁平矢量几何图形，每个 PNG 均为 1024 px 预览图。

## 图形标志

制造执行将计划转化为实实在在的步骤，而工艺路线（routing）正是这些步骤在工厂中行进的路径。徽标以沿单一垂直轴向上堆叠的三层嵌套 V 形来传达这一含义 —— 计划、执行、追溯 —— 外层 V 形采用路径蓝，代表当前激活的路线，内部两层则从底板上反色镂出。底板上两处相对的 45° 切角使徽章呈现具有方向感的技术轮廓（从左上到右下），而非普通的印章造型，同时也与 V 形的对角线相呼应。在深色表面上，底板反转为纸色，内部 V 形为墨色，外层 V 形保持同样的蓝色。所有元素均对称、对齐网格，并以实测墨迹为居中基准。

字标以填充几何图形绘制，而非采用现成字体排印。`M` 是一个 340 × 300 的构造字形，具有 64 单位的竖干、96 单位的肩部、45° 切角的外肩，以及呼应徽标的路径蓝色 V 形核心；`E` 由三条等长的 64 单位横杠和一条 64 单位竖干组成，左上角和下臂末端带有 45° 切角；`S` 是同一网格上的棱角分明的双弧字形（two-bowl），其外角带有相匹配的 45° 倒角。三个字母共用 300 单位的大写高度线、同一基线和同一笔画粗细。不依赖任何系统字体。

组合标志将切角底板方块与拉开字距的 `VIRTUAL PATH` 描述文字，以及位于主字标 `MES` 上方的一个蓝色方形节点搭配在一起。海报沿用 Virtual Path 家族的工艺卡（method-sheet）视觉语言：墨色 `#0A0B0D`、纸色 `#F2F0E9` 和路径蓝 `#0A84FF`，隐约可见的 45° 菱形制图网格、套准十字、Plex Mono 角标以及带蓝色节点的能力页脚。

## 文件

| 文件 | 用途 |
| --- | --- |
| `logo-dark.svg` / `logo-dark.png` | 深色表面的主海报：墨色底场、纸色底板与字标、蓝色外层 V 形与 M 核心 |
| `logo.svg` / `logo.png` | 浅色表面的反色海报：纸色底场、墨色底板与字标、相同的蓝色点缀 |
| `icon.svg` / `icon.png` | 切角徽章图标：墨色底板配蓝色外层 V 形和纸色内层 V 形 |
| `mark.svg` / `mark.png` | 用于深色表面的独立 V 形 delta（外层蓝色、内层纸色） |
| `mark-light.svg` / `mark-light.png` | 用于浅色表面的独立 V 形 delta（外层蓝色、内层墨色） |
| `wordmark.svg` / `wordmark.png` | 浅色表面的横向组合标志：墨色底板、`VIRTUAL PATH`、蓝色节点与 `MES` |
| `wordmark-dark.svg` / `wordmark-dark.png` | 深色表面的横向组合标志：纸色底板、纸色字体、蓝色节点与 `MES` |
| `favicon.ico` | 多尺寸浏览器图标，由 `icon.png` 重建，包含 16、24、32、48、64、128 和 256 px |
| `social-preview.png` | 1280 × 640 GitHub 社交预览卡片：字标、定位语、技术栈标签与实时 3D 数字孪生截图 |
| `*.scene.json` | 每项资产对应的可编辑 Sigilgen 场景文档（可在工作室中打开，或传给 `render_scene`） |

前端从本套件中提供 `mes-frontend/public/favicon.svg`、`favicon.ico` 和 `logo.png`（切角徽章），以及经过紧密裁剪的 `brand-wordmark.svg` 和 `brand-wordmark-dark.svg`（744 × 232 viewBox），用于登录面板和 README。WPF 模拟器在其窗口标题栏和任务栏图标中使用徽章 `mes-device-simulator-wpf/Assets/AppIcon.png` / `AppIcon.ico`。

## 色彩

| 角色 | 十六进制 | 使用位置 |
| --- | --- | --- |
| 墨色（Ink） | `#0A0B0D` | 深色底场、浅色主题的底板与字标、深色主题的内层 V 形与字形 |
| 纸色（Paper） | `#F2F0E9` | 浅色底场、深色主题的底板与字标、浅色主题的内层 V 形与字形 |
| 路径蓝（Path blue） | `#0A84FF` | 外层 V 形、`M` 的 V 形核心、描述文字节点与点缀方块 |
| 标注色（Annotation） | `#8D9198` / `#9A9EA6` | 浅色 / 深色 Logo 上的套准十字与角标 |

## 字体排印

`MES` 与 V 形徽标均为编译为填充多边形的定制几何图形，因此标志本身不需要字体文件。辅助组合标志与海报标签是编译自 Sigilgen brain 的轮廓：家族名称使用 Archivo Expanded Black，`VIRTUAL PATH` 描述文字使用 Inter SemiBold，角标与能力说明行使用 IBM Plex Mono。

## 重新生成

这些场景就是普通 JSON。在任意 `*.scene.json` 中修改填充色、布局或标题，然后通过 Sigilgen MCP 服务器携带 `outputDir` 调用 `render_scene`；它会在原位置重写对应的 `.svg`、`.scene.json` 和 `.png`。每当徽章发生变化时，请从 `icon.png` 重建 `favicon.ico`，并从 `wordmark*.svg` 重新裁剪两份 `brand-wordmark*.svg` 副本（墨迹框 `140 396 744 232`）。
