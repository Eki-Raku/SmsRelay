# SmsRelay 前端重构设计与动效规范（对标 Apple iOS 26 Liquid Glass）

> **适用范围**：SmsRelay Android 客户端前端重构（基于 `main` 分支 `545ab01`，后端由 Fossify Messages 1.10.3 与 `com.raku.smsrelay` 转发引擎构成）。  
> **对标基准**：Apple iOS 26 Human Interface Guidelines（Liquid Glass 设计语言、SwiftUI / UIKit 官方组件演示与 Figma iOS 26 UI Kit 实测度量）。  
> **度量约定**：iOS 逻辑点 `pt` 与 Android 密度无关像素 `dp` 按 `1 pt = 1 dp` 映射；iOS 字号 `pt` 按 `1 pt = 1 sp` 映射。凡涉及物理交互热区，均在 iOS `44 × 44 pt` 基础上向上兼容 Android 无障碍最小热区 `48 × 48 dp`。

---

## 1. 视觉语言（材质、颜色、圆角、阴影、排版）

### 1.1 分层原则与材质体系（Materials）

iOS 26 Liquid Glass 严格区分**功能浮层（Functional Layer）**与**内容层（Content Layer）**，禁止将玻璃材质直接铺在主列表或正文内容底板上，也禁止「玻璃叠玻璃（Glass-on-Glass）」。

| 层级与材质变体 | 适用组件 | 填充基底色（Light / Dark） | 背景模糊半径 | 饱和度倍率 | 折射/透镜与边缘高光 | Android 渲染降级方案 |
|---|---|---|---|---|---|---|
| **内容底板层** `ContentLayer` | 页面背景、会话列表、消息流、设置项卡片 | 不透明语义色（见 1.2），Alpha `100%` | `0 dp`（无模糊） | `1.00` | 无 | 原生纯色 / 渐变底板 |
| **标准玻璃** `Glass.regular` | 浮空 Tab Bar、导航栏胶囊按钮组、Toolbar、Menu、Alert、Sheet 顶栏 | Light: `#FFFFFF` @ `12%`（叠加 `#F2F2F7` @ `58%` 磨砂底）<br>Dark: `#262626` @ `15%`（叠加 `#1C1C1E` @ `62%` 磨砂底） | `20 dp`（小控件 `8–10 dp`；大容器 `20–30 dp`） | `1.80`（`180%`） | 光照角度 `90°`（正上方），边缘折射强度 `0.40`，色散 `0.00–0.10` | API 31+ 使用 `RenderEffect.createBlurEffect(20f, 20f)`；API 26–30 降级为不透明半透底色（Light `#F9F9FB` @ `94%`，Dark `#1C1C1E` @ `92%`）+ `1 dp` 高光描边 |
| **清透玻璃** `Glass.clear` | 媒体预览/图片/地图上方的小型浮空控制胶囊（播放/关闭/操作按钮） | Light: `#FFFFFF` @ `10%`<br>Dark: `#000000` @ `15%`（配底层 `18%` 暗化遮罩保证对比度） | `10 dp` | `1.60`（`160%`） | 光照强度 `0.50`，边缘高光描边 `1.0 dp` | API 26–30 降级为 `#1C1C1E` @ `72%` |
| **瞬态激活玻璃** `Glass.transient` | Switch 滑块拖拽中、Slider 拇指按住时、Segmented 滑块滑动中 | Light: `#FFFFFF` @ `22%`<br>Dark: `#FFFFFF` @ `16%` | `8 dp` | `1.80`（`180%`） | 中心透明折射透镜 + 顶部 `1.0 dp` 高光环 | API 26–30 使用 `#FFFFFF` @ `92%` 叠加 `0.5 dp` 边缘描边 |
| **常规内容材质 fallback** `UltraThin / Thin` | 会话页内联置顶条、定时发送横幅、附件预览芯片 | Light: `#EFEFF4` @ `82%`<br>Dark: `#2C2C2E` @ `82%` | `12 dp` | `1.20` | 仅外描边 `0.5 dp`，不做透镜形变 | 不透明 `#EFEFF4` / `#2C2C2E` |

#### 玻璃边缘高光与内阴影参数（Specular Rim & Inner Depth）

1. **顶部高光描边（Border / Rim Stroke）**：宽度 `1.0 dp`，垂直渐变：
   - Light Mode：`#FFFFFF` @ `50%`（顶部 `0%`）→ `#FFFFFF` @ `18%`（中部 `50%`）→ `#FFFFFF` @ `30%`（底部 `100%`）。
   - Dark Mode：`#FFFFFF` @ `28%`（顶部 `0%`）→ `#FFFFFF` @ `8%`（中部 `50%`）→ `#FFFFFF` @ `16%`（底部 `100%`）。
2. **内部立体光泽（Inner Specular & Depth）**：
   - Light Mode：上内高光 `offset=(0, 1 dp), blur=1 dp, #FFFFFF @ 50%`；下内阴影 `offset=(0, 4 dp), blur=8 dp, spread=-2 dp, #000000 @ 10%`。
   - Dark Mode：上内高光 `offset=(0.5 dp, 0.5 dp), blur=1 dp, #FFFFFF @ 25%`；下内阴影 `offset=(0, 4 dp), blur=12 dp, #000000 @ 50%`。
3. **顶层表面光泽渐变（Gloss Overlay）**：垂直线性渐变 `#FFFFFF @ 15% (0%) → #FFFFFF @ 0% (50%)`。

---

### 1.2 颜色规范（Semantic Palette）

#### 表面、文本与结构色

| 语义 Token | 用途 | Light Mode（Hex / RGBA） | Dark Mode（Hex / RGBA） |
|---|---|---|---|
| `systemBackground` | 主页面底色（会话列表、会话详情底板） | `#FFFFFF`（100%） | `#000000`（100%） |
| `secondarySystemBackground` | 卡片内次级底板、搜索框静态底色 | `#F2F2F7`（100%） | `#1C1C1E`（100%） |
| `tertiarySystemBackground` | 三级浮层/输入容器底色 | `#FFFFFF`（100%） | `#2C2C2E`（100%） |
| `systemGroupedBackground` | 设置页、转发配置页、详情页整页背景 | `#F2F2F7`（100%） | `#000000`（100%） |
| `secondarySystemGroupedBackground` | 分组列表（Inset Grouped）白色/深灰圆角卡片底 | `#FFFFFF`（100%） | `#1C1C1E`（100%） |
| `tertiarySystemGroupedBackground` | 分组卡片内嵌套子区块 | `#F2F2F7`（100%） | `#2C2C2E`（100%） |
| `label` | 主标题、正文、会话联系人、设置项主标题 | `#000000`（100%） | `#FFFFFF`（100%） |
| `secondaryLabel` | 摘要、时间戳、副标题、提示说明 | `#3C3C4399`（60%） | `#EBEBF599`（60%） |
| `tertiaryLabel` | 输入框占位符、禁用标签、次级角标 | `#3C3C434D`（30%） | `#EBEBF54D`（30%） |
| `separator` | 列表行内部分隔线（高度 `0.5 dp` / `1 px`） | `#3C3C434A`（29%） | `#54545899`（60%） |
| `opaqueSeparator` | 无透明穿透场景分隔线 | `#C6C6C8`（100%） | `#38383A`（100%） |
| `systemFill` | 开关关闭态轨道、细形状填充 | `#78788033`（20%） / 强交互 `#7878805B`（36%） | `#7878805C`（36%） / 强交互 `#7878808F`（56%） |
| `secondarySystemFill` | 按钮/胶囊浅填充、输入框填充 | `#78788029`（16%） | `#78788052`（32%） |
| `tertiarySystemFill` | 搜索框未聚焦填充、分段容器底槽 | `#7676801F`（12%） | `#7676803D`（24%） |

#### 系统强调色与语义状态色

| 语义 Token | 用途 | Light Mode Hex | Dark Mode Hex |
|---|---|---|---|
| `systemBlue` | 主交互强调色、未读圆点、发送操作（默认主色） | `#007AFF` | `#0A84FF` |
| `systemGreen` | 短信（SMS）发送气泡、开关开启态、转发成功 `SENT` | `#34C759` | `#30D158` |
| `systemIndigo` | 邮件转发/Relay 专属功能强调色（可选配区隔） | `#5856D6` | `#5E5CE6` |
| `systemOrange` | 警告提示、等待重试 `RETRY`、未保存草稿提醒 | `#FF9500` | `#FF9F0A` |
| `systemYellow` | 置顶/星标提醒、次级告警 | `#FFCC00` | `#FFD60A` |
| `systemRed` | 破坏性操作（删除/清空授权码）、转发失败 `FAILED`、校验错误 | `#FF3B30` | `#FF453A` |
| `systemTeal` / `systemCyan` | 信息类标签、过滤状态 `FILTERED` 辅色 | `#5AC8FA` / `#32ADE6` | `#64D2FF` / `#64D2FF` |
| `systemPurple` | 定时发送标识、高级特性标识 | `#AF52DE` | `#BF5AF2` |
| `systemPink` | 彩信/媒体高亮辅色 | `#FF2D55` | `#FF375F` |
| `systemGray` | 排队中 `PENDING`、中性图标 | `#8E8E93` | `#8E8E93` |
| `systemGray2` | 次级边框、非激活图标 | `#AEAEB2` | `#636366` |
| `systemGray3` | 禁用边框、占位轨道 | `#C7C7CC` | `#48484A` |
| `systemGray4` | 次级分割轨道 | `#D1D1D6` | `#3A3A3C` |
| `systemGray5` | 浅灰填充胶囊 | `#E5E5EA` | `#2C2C2E` |
| `systemGray6` | 卡片底色、分组浅底 | `#F2F2F7` | `#1C1C1E` |

#### 短信会话专属色（Messages Tokens）

| 元素 | Light Mode Hex | Dark Mode Hex |
|---|---|---|
| 收到消息气泡填充（Incoming Bubble） | `#E9E9EB` | `#262629` |
| 收到消息文字颜色 | `#000000` | `#FFFFFF` |
| 发送 SMS 气泡填充（Outgoing SMS） | `#34C759` | `#30D158`（深色高对比文字 `#FFFFFF`） |
| 发送气泡主强调（Active / 选中高亮） | `#007AFF` | `#0A84FF` |
| 发送气泡文字颜色 | `#FFFFFF` | `#FFFFFF` |

---

### 1.3 圆角体系与同心几何（Corner Radius & Concentricity）

iOS 26 强制使用**连续曲率（Continuous Curvature / Squircle，曲率平滑度 60%）**与**同心圆角公式**：

$$R_{\text{inner}} = \max\bigl(0,\; R_{\text{outer}} - \text{Padding}\bigr)$$

Android 实现统一采用连续圆角或平滑圆角（`RoundedCornerShape` + 同心计算，胶囊组件一律取 `height / 2`）。

| 组件 / 容器 | iOS 26 圆角值（`dp` / `pt`） | 同心 / 特殊几何规则 |
|---|---|---|
| **胶囊按钮 / 浮空 Tab Bar / 导航按钮组 / Search Bar / Switch / Slider** | `height / 2`（全胶囊 `Capsule`，如 `62 dp` 高对应 `31 dp`） | 内部高亮胶囊也用全胶囊，距外容器内边距 `4 dp`，视觉圆角同心对齐 |
| **图标按钮 / FAB / 圆形关闭按钮** | `50%`（正圆 `Circle`） | `44 × 44 dp`（Android 热区 `48 × 48 dp` 内含 `36–40 dp` 玻璃圆） |
| **Inset Grouped 分组列表卡片** | `26 dp` | 首尾行继承外部 `26 dp` 裁切；内部嵌套子卡片（内边距 `10 dp`）圆角为 `26 - 10 = 16 dp` |
| **单行输入框 / 独立标准矩形按钮（非胶囊）** | `16 dp`（大型 `20 dp`） | 置于 `26 dp` 分组内边距 `10 dp` 时自动贴合 `16 dp` |
| **独立功能卡片（如测试状态卡片、草稿栏）** | `22 dp` – `26 dp` | 内部操作胶囊或小徽章采用 `12–16 dp` 或全胶囊 |
| **短消息气泡（孤立 / 单条）** | `18 dp` | 发送方右下 / 接收方左下可带尾角；或全 `18 dp` |
| **连续同向消息气泡（Grouped Cluster）** | 外侧角 `18 dp`，贴合内侧角 `4 dp` – `6 dp` | 同发送者连续消息贴合边收缩为 `4–6 dp`，首尾外角保持 `18 dp` |
| **菜单与浮层（Context Menu / Popover）** | `26 dp`（大菜单 `30–34 dp`） | 菜单项高亮胶囊为 `14–16 dp` 或全胶囊 |
| **系统警告弹窗（Alert Dialog）** | `34 dp`（紧凑弹窗 `28 dp`） | 内部弹窗按钮一律为胶囊（`height / 2`）或 `16 dp` 圆角按钮 |
| **模态抽屉（Bottom Sheet / Partial Sheet）** | `38 dp`（自定义最小 `24 dp`） | 顶部左右圆角 `38 dp`（与现代屏幕物理 R 角同心），距屏幕左右边缘在浮动模式下内缩 `8 dp` |

---

### 1.4 阴影与立体层级（Elevation & Shadows）

Liquid Glass 的层级感优先靠**背景模糊 + 边缘高光描边 + 轻量化柔和投影**共同建立，绝不使用硬黑或高不透明度投影。

| 层级 Tier | 适用组件 | 阴影偏移 `(X, Y)` | 模糊半径 `Blur` | 阴影颜色（Light / Dark） | Android `elevation` 参考 |
|---|---|---|---|---|---|
| **Tier 0（平铺层）** | 分组列表卡片、内联内容卡片 | `(0, 0)` | `0 dp` | 无投影（靠 `systemGroupedBackground` 与卡片底色差建立层级） | `0 dp` |
| **Tier 1（轻量浮空控件）** | 导航栏玻璃按钮、Switch 激活态滑块、Segmented 选中胶囊 | `(0, 2 dp)` | `8 dp` | Light: `#000000` @ `8%`<br>Dark: `#000000` @ `28%` | `3 dp` |
| **Tier 2（主导航浮层）** | 底部浮空 Tab Bar、独立 Search Pill、底部发送输入条 | `(0, 8 dp)` | `24 dp` | Light: `#000000` @ `10%`<br>Dark: `#000000` @ `40%` | `8 dp` |
| **Tier 3（临时交互浮层）** | Context Menu、Popover、悬浮操作菜单、Toast | `(0, 12 dp)` | `40 dp` | Light: `#000000` @ `14%`<br>Dark: `#000000` @ `50%` | `12 dp` |
| **Tier 4（模态层）** | Sheet、Alert Dialog（叠全屏遮罩） | `(0, 16 dp)` | `48 dp` | 自身阴影 `#000000` @ `20%`；底层背景遮罩 Light `#000000` @ `20%` / Dark `#000000` @ `45%` | `16 dp` |

---

### 1.5 排版字阶（Typography Scale）

iOS 26 在 `≥ 20 sp` 自动使用 Display 字距收紧规则，`< 20 sp` 使用 Text 字距规则；Android 端使用系统默认 Sans（Roboto / 中文系统黑体），严格遵循字号、字重、行高与字距数值（默认标准字号档位 `Large / 1.0x`）：

| 语义层级 | 字号 (`sp`) | 行高 (`sp`) | 字重 (`FontWeight`) | 字距 Tracking (`em` / `sp`) | 典型用途 |
|---|---|---|---|---|---|
| **Large Title** | `34 sp` | `41 sp` | `700` (Bold) | `-0.03 em` (`-1.02 sp`) | 顶层主页大标题（「信息」「设置」「短信转发」） |
| **Title 1** | `28 sp` | `34 sp` | `700` (Bold) / `400` | `-0.025 em` (`-0.70 sp`) | 一级空状态标题、Sheet 大标题 |
| **Title 2** | `22 sp` | `28 sp` | `700` (Bold) / `400` | `-0.02 em` (`-0.44 sp`) | 弹窗主标题、分组重要标题 |
| **Title 3** | `20 sp` | `25 sp` | `600` (Semibold) | `-0.015 em` (`-0.30 sp`) | 卡片标题、模态导航标题 |
| **Headline** | `17 sp` | `22 sp` | `600` (Semibold) | `-0.025 em` (`-0.43 sp`) | 内联导航栏标题、会话联系人姓名、按钮强调文 |
| **Body** | `17 sp` | `22 sp` | `400` (Regular) | `-0.024 em` (`-0.41 sp`) | 短信气泡正文、设置项主标签、表单输入文字 |
| **Callout** | `16 sp` | `21 sp` | `400` (Regular) / `600` | `-0.020 em` (`-0.32 sp`) | 辅助操作文字、卡片次级强调 |
| **Subheadline** | `15 sp` | `20 sp` | `400` (Regular) / `600` | `-0.016 em` (`-0.24 sp`) | 会话列表摘要、状态提示条、历史记录标题 |
| **Footnote** | `13 sp` | `18 sp` | `400` (Regular) / `600` | `-0.006 em` (`-0.08 sp`) | 分组页脚说明、转发时间戳、表单校验提示 |
| **Caption 1** | `12 sp` | `16 sp` | `400` (Regular) / `500` | `0.00 em` | 状态胶囊标签、发送时间小字、图片说明 |
| **Caption 2** | `11 sp` | `13 sp` | `400` (Regular) / `600` | `+0.006 em` | Tab Bar 图标下方文字、极小角标 |

> **大字号兼容（`2.0x` Accessibility）**：所有行高、按钮高度和列表行必须随系统字体比例弹性撑开（只设 `minHeight`，禁止固定写死单行 `height` 导致文字裁切）。

---

## 2. 核心组件交互动作拆解

以下按 Apple iOS 26 组件演示逐一拆解每个核心组件的**触发手势、视觉反馈、状态流转与触觉配合**：

### 2.1 浮空标签栏（Floating Tab Bar）
1. **点击切换**：点击目标 Tab 项 → 内部玻璃选中胶囊（`54 dp` 高）通过共享容器 `GlassEffectContainer` 弹性滑移/变形至目标位置；选中图标与文本变为强调色（`systemBlue`），其余保持 `label`。
2. **滑动手指连续追踪（Scrubbing）**：手指在 Tab Bar 上按下不松并左右拖动 → 选中指示器变为高亮浮起玻璃透镜（放大 `1.04x`），随手指实时连续滑动并折射下方图标，松手吸附至最近 Tab。
3. **滚动自动收起（`.tabBarMinimizeBehavior(.onScrollDown)`）**：列表向下滚动超过 `24 dp` → 宽浮空 Tab Bar 收缩为紧凑单胶囊（仅保留当前选中图标 + 标题，或小幅缩小至 `48 dp` 高、宽度收缩 `~40%`），右侧独立圆形搜索按钮保持 `48 × 48 dp`；列表回滚到顶部或向上轻拉超过 `16 dp` → 自动展开恢复完整多 Tab 胶囊。
4. **关联搜索按钮触发**：点击右侧独立圆形玻璃搜索按钮 → 搜索按钮向左扩展变形为全宽胶囊搜索框，同时软键盘同步弹起，原 Tab Bar 淡出收缩让位。

### 2.2 导航栏与工具栏（Navigation Bar & Floating Toolbar）
1. **大标题折叠（Large Title Collapse）**：初始页面顶部展示 `34 sp` 左对齐大标题；页面向上滚动超过 `44 dp`（标题栏折叠阈值）时，`Large Title` 随滚动线性上移并淡出（`alpha 1 -> 0`），顶部居中/左对齐的 `17 sp` 内联标题淡入（`alpha 0 -> 1`），导航栏按钮背后浮现 `Glass.regular` 胶囊底座。
2. **滚动边缘渐隐（Scroll Edge Effect）**：内容滚动至顶部/底部玻璃栏下方时，栏体边缘 `16–24 dp` 过渡带触发柔和羽化渐变遮罩，避免滚动文字硬切或透过玻璃造成噪点干扰阅读。
3. **多按钮分组玻璃融合**：同一逻辑组内的导航按钮（如「编辑」「全选」或「转发设置」「更多」）包裹在同一 `GlassEffectContainer` 胶囊内（间距 `4–8 dp`）；当动态新增/隐藏某个操作按钮时，胶囊宽度连续伸缩融合（Morph），不闪跳。
4. **Android 侧滑返回联动**：支持系统预测性返回手势（Predictive Back），水平右滑跟手缩放退出详情页（最大偏移不超过屏宽 `18%`），与导航栏返回按钮共用统一转场。

### 2.3 搜索栏（Search Bar）
1. **静止态**：显示为圆角全胶囊（高 `44–48 dp`，底色 `tertiarySystemFill` 或悬浮 `Glass.regular`），左侧放大镜图标 + `tertiaryLabel` 占位字。
2. **聚焦展开态**：点击搜索框或独立搜索玻璃圆钮 → 容器平滑变形至顶部或键盘上方独立胶囊；右侧「取消（X）」圆形玻璃按钮从 `scale 0.8 + alpha 0` 弹出；输入文字后右侧出现 `18 dp` 圆形清除按钮。
3. **取消退出**：点击取消或按下系统返回 → 收起键盘（与键盘动画同曲线），搜索栏缩回原位或变回独立搜索圆钮。

### 2.4 按钮（Buttons：`.glass` / `.glassProminent` / `.bordered`）
1. **静止态**：常规操作使用 `Glass.regular` 胶囊；主提交操作（如「保存设置」「发送」）使用 `.glassProminent`（填充 `systemBlue` 或 `systemGreen` + 玻璃高光与反白文字 `17 sp Semibold`）。
2. **按下态（`.interactive()`）**：手指按下 → 按钮整体缩放到 `0.96`（大型按钮 `0.98`，小图标胶囊 `0.92`），同时在触点位置触发径向局部高光增强（Specular Glow `alpha +20%`），触发轻触觉反馈。
3. **松手态**：手指抬起 → 弹簧回弹至 `1.00`（带微弱弹性过冲 `bounce = 0.15`），若在热区内释放则执行动作。
4. **执行中 / 加载态**：按钮内文字淡出或左移，原地替换或显示 `20 dp` 旋转进度环，禁用二次点击（`alpha` 保持 `1.0` 不变灰，避免闪烁，但拒绝重复点击）。
5. **禁用态**：整体透明度降至 `0.40`（文字 `tertiaryLabel`），不响应按下缩放与高光交互。

### 2.5 开关（Liquid Switch / Toggle）
1. **静止态**：`64 × 28 dp` 全胶囊轨道（圆角 `14 dp`），内部滑块 `38 × 24 dp`（内边距 `2 dp`）；关闭态轨道 `systemFill` + 纯白实心滑块；开启态轨道 `systemGreen`（`#34C759` / `#30D158`）。
2. **按下态（Press & Hold）**：手指按住开关瞬间 → 滑块立即水平拉长并略微放大（宽度延伸约 `+4 dp` 至 `42 dp`，整体放大至 `1.35x` 浮出轨道），材质从实心白切换为 `Glass.transient` 透明折射玻璃透镜，可透视下方轨道颜色。
3. **滑动拖拽态（Drag）**：手指左右拖动 → 玻璃透镜滑块跟手在轨道内连续位移，跨过 `50%` 中心线时轨道底色立即切换（并触发轻微触觉滴答反馈）。
4. **松手定态（Release）**：手指抬起 → 滑块回缩至 `38 × 24 dp` 实心白胶囊，并伴随快速弹簧落位到左/右终点。

### 2.6 滑块（Liquid Slider）
1. **静止态**：轨道高 `4–6 dp`（两端圆角），已滑过部分为 `systemBlue`，未滑过部分为 `systemFill`；拇指滑块 `38 × 24 dp` 胶囊（或 `28 × 28 dp` 圆角胶囊），触控热区高 `44–48 dp`。
2. **按下与拖动**：按住拇指 → 拇指放大（约 `1.25x`）并转为 `Glass.transient` 透明玻璃透镜，清晰折射下方轨道刻度线与进度条边缘。
3. **松手复位**：拇指按弹簧曲线回缩至静止大小并恢复半透高光/实心状态。

### 2.7 分段控制器（Segmented Control）
1. **静止态**：`32–36 dp` 高度胶囊槽（底色 `tertiarySystemFill`），当前选中项为内部 `2 dp` 内边距的纯白/玻璃滑块胶囊。
2. **点击 / 拖拽切换**：点击另一分段或按住选中胶囊左右滑动 → 选中胶囊先微幅膨胀转为透明玻璃透镜，按弹簧轨迹滑向目标段并随文字宽度自适应伸缩，松手落定恢复实色/高光胶囊。

### 2.8 分组列表与列表行（Inset Grouped List & Rows）
1. **点击行反馈**：手指按下列表行 → 整行背景以 `90 ms` 渐入 `systemFill` 高亮；手指抬起或列表开始滚动 → 高亮以 `180 ms` 淡出。
2. **左滑 / 右滑操作（Swipe Actions）**：在会话列表行横向滑动：
   - 右滑超过 `56 dp` 露底「标记已读/未读」（`systemBlue` 胶囊按钮）；继续拉动超过屏宽 `45%` 触发完整动作弹簧反馈并执行。
   - 左滑露底「置顶（`systemOrange` / `systemYellow`）」「归档（`systemIndigo`）」「删除（`systemRed`）」圆角/胶囊操作按钮，按钮随滑动距离从圆点等比膨胀为完整胶囊。
3. **长按上下文菜单（Context Menu）**：长按列表行或消息气泡 `350 ms` → 行/气泡以弹簧轻弹放大至 `1.03x`，背景层施加 `20 dp` 模糊压暗，原地向上或向下弹出 `26–30 dp` 圆角的 `Glass.regular` 菜单面板。

### 2.9 表单输入与验证（TextField & Draft Guard）
1. **聚焦态**：点击输入框 → 焦点容器描边切换为 `1.5 dp` `systemBlue`，软键盘同步以系统弹簧拉起；密文输入框（SMTP 授权码）右侧提供显示/隐藏明文切换按钮（`48 × 48 dp` 热区）。
2. **脏状态标识（Dirty State）**：表单任一字段相对已保存状态发生变化 → 顶部导航栏或状态标签立即以 `160 ms` 淡入/切换提示「有未保存的更改」（`systemOrange` 状态胶囊），激活「保存设置」主按钮。
3. **校验失败反馈**：点击保存但字段非法 → 焦点跳转至首个非法字段，该字段容器水平执行短促阻尼抖动（`±6 dp`，共 3 个半周期，总时长 `280 ms`），下方以 `180 ms` 下移展开 `13 sp` `systemRed` 错误提示文本。
4. **未保存离开拦截**：处于脏状态时点击返回 → 弹出 `Glass.regular` 警告弹窗 / Action Sheet，提供「继续编辑」「放弃更改」「保存设置」三项清晰分流。

### 2.10 模态抽屉（Sheets）
1. **分级停靠（Detents）**：支持 `.medium`（约屏高 `50%`）与 `.large`（距顶部安全区下沿留出 `10 dp` 缝隙）。
2. **背景景深缩放**：`.large` Sheet 弹出时，底层主界面自动向后缩放至 `0.93`（顶部圆角过渡为 `16 dp`），上方留出 `10 dp` 暗化间隙形成卡片堆叠景深。
3. **拖拽与吸附**：拖动顶部 Grabber 手柄（`36 × 5 dp` 胶囊，色值 `tertiaryLabel`）实时跟手上下移动；松手时根据垂直速度（`> 500 dp/s`）与位置阈值（超过半程 `50%`）弹簧吸附至最近 Detent 或关闭退场。

### 2.11 警告弹窗与操作菜单（Alerts & Menus）
1. **Alert 弹出**：原地从中心 `scale 1.08 -> 1.00` + `alpha 0 -> 1` 弹出，容器使用 `Glass.regular` + `34 dp` 连续圆角；底部按钮为并排或纵向排列的胶囊按钮（破坏性动作使用 `systemRed` 文字或高对比红胶囊）。
2. **Alert 退场**：`scale 1.00 -> 0.94` + `alpha 1 -> 0`，时长 `180 ms`。

### 2.12 短信会话行与消息气泡（Conversation & Message Bubbles）
1. **未读与草稿反馈**：未读会话左侧展示 `10 dp` `systemBlue` 圆点（或右侧未读数胶囊，高 `20 dp`，`systemBlue` 底白字 `12 sp`）；存在草稿时摘要前显示 `systemOrange` / `systemBlue` 的「草稿」标签。
2. **消息发送飞行动效（Send Morph）**：点击输入框右侧圆形绿色/蓝色发送箭头按钮 → 按钮缩放到 `0.88` 再回弹，输入文本副本从输入框位置沿弹簧曲线上浮膨胀并平滑变形（Morph）为会话列表底部最新一条发送气泡；同时发送状态胶囊由「发送中」切换为无态或「已送达」。
3. **连续气泡合并规则**：同一发送者且时间间隔 `≤ 60 s` 的连续消息，气泡垂直间距收紧为 `2 dp`（相邻角圆角收敛为 `5 dp`）；不同发送者或跨时间分段（间隔 `> 5 min` 出现时间戳）间距为 `12 dp`（四角落恢复 `18 dp`）。

---

## 3. 动画具体参数（时长、缓动与弹簧物理量）

### 3.1 基础曲线与物理换算基准

Apple iOS 17–26 SwiftUI Spring 模型以 `duration`（感知稳定时长，秒）与 `bounce`（过冲率）定义；在 Android Jetpack Compose（`spring(dampingRatio, stiffness)`）或 View 属性动画（`SpringAnimation`）中，取标准单位质量 $m = 1.0$，换算关系为：

$$\text{stiffness } (k) = \left(\frac{2\pi}{\text{duration}}\right)^2, \qquad \text{dampingRatio } (\zeta) = \begin{cases} 1 - \text{bounce}, & \text{bounce} \ge 0 \\ \dfrac{1}{1 + \text{bounce}}, & \text{bounce} < 0 \end{cases}, \qquad \text{damping } (c) = 2\zeta\sqrt{m \cdot k}$$

| Apple 预设 / 曲线名称 | SwiftUI / UIKit 参数 | 等效 `duration` | 等效 `bounce` / 曲率 | 物理 `mass` | 物理 `stiffness (k)` | 物理 `dampingRatio (ζ)` | 物理 `damping (c)` | 典型使用场景 |
|---|---|---|---|---|---|---|---|---|
| **`.smooth`**（无过冲） | `Spring.smooth` | `500 ms` | `0.00` | `1.0` | `157.91` | `1.00` | `25.13` | 导航大标题折叠、Sheet 缩放、平滑展开 |
| **`.snappy`**（轻快微弹） | `Spring.snappy` | `500 ms` | `0.15` | `1.0` | `157.91` | `0.85` | `21.36` | Tab 指示器切换、Alert/Menu 弹出、按钮回弹 |
| **`.snappy(0.35)`**（紧凑轻快） | `Spring.snappy(duration: 0.35)` | `350 ms` | `0.15` | `1.0` | `322.27` | `0.85` | `30.52` | Switch/Slider 滑块落位、Segmented 滑移、气泡发送 |
| **`.snappy(0.30)`**（高频响应） | `Spring.snappy(duration: 0.30)` | `300 ms` | `0.15` | `1.0` | `438.65` | `0.85` | `35.60` | 按钮松手回弹、微型胶囊开关切换 |
| **`.bouncy`**（明显弹性） | `Spring.bouncy` | `500 ms` | `0.30` | `1.0` | `157.91` | `0.70` | `17.59` | Tab Bar 折叠/展开变形、拖拽强吸附、长按菜单弹出 |
| **系统键盘弹簧** | `CASpringAnimation(mass: 3, stiffness: 1000, damping: 500)` | `~250 ms`（Settling） | 过阻尼（无回弹） | `3.0` | `1000.0` | `4.564` | `500.0` | 软键盘弹起/收起、底部输入栏/Search Bar 随键盘联动 |
| **UIKit 标准缓入缓出** | `CAMediaTimingFunction(.easeInEaseOut)` | `200 ms` | `cubic-bezier(0.42, 0.00, 0.58, 1.00)` | — | — | — | — | 透明淡入淡出、列表项高亮消退 |
| **UIKit 默认非线性曲线** | `CAMediaTimingFunction(.default)` | `250 ms` | `cubic-bezier(0.25, 0.10, 0.25, 1.00)` | — | — | — | — | 次级遮罩显隐、辅助文字渐显 |

---

### 3.2 分场景动画规格矩阵

| 交互场景 | 触发时机 | 时长 / 弹簧参数 | Android 物理参数 `(dampingRatio, stiffness)` | 属性变化量（位移 / 缩放 / 透明度） |
|---|---|---|---|---|
| **按钮按下** | `ACTION_DOWN` | `90 ms`，`cubic-bezier(0.20, 0.00, 0.00, 1.00)` | — | `scale: 1.00 → 0.96`（大按钮 `0.98`）；高光 Alpha `+0.20` |
| **按钮松手** | `ACTION_UP` / `CANCEL` | `.snappy(duration: 0.30)` | `ζ = 0.85, k = 438.65` | `scale: 0.96 → 1.00`；高光 Alpha 归零 |
| **Switch 拖拽按住** | 手指按下滑块 | `160 ms`，`.snappy(duration: 0.20, extraBounce: 0)` | `ζ = 0.90, k = 986.96` | 滑块 `scale: 1.00 → 1.35`（宽 `38 → 42 dp`），实体转透明透镜 |
| **Switch 状态切换/松手** | 点击或释放滑块 | `.spring(duration: 0.35, bounce: 0.30)`（参考响应 `0.35, ζ=0.70`） | `ζ = 0.70, k = 322.27` | 滑块水平位移至对侧，轨道色 `180 ms` 渐变过渡，透镜回缩 `1.35 → 1.00` |
| **Slider 拇指按压/释放** | 按住/释放拇指 | `.spring(duration: 0.35, bounce: 0.25)` | `ζ = 0.75, k = 322.27` | `scale: 1.00 ↔ 1.25`，触发 `Glass.transient` 折射 |
| **Tab Bar 选中切换** | 点击 Tab | `.snappy(duration: 0.35)` | `ζ = 0.85, k = 322.27` | 选中胶囊水平滑动并形变匹配文字宽度，图标短促微弹 `1.00 → 1.12 → 1.00` |
| **Tab Bar 滚动折叠/展开** | 列表滚动 `> 24 dp` | `.bouncy(duration: 0.45)` / `.snappy(0.40)` | `ζ = 0.75, k = 194.96` | 宽胶囊收缩为紧凑胶囊，标题淡出 `150 ms`，右侧搜索圆钮保持 `48 × 48 dp` |
| **导航页面 Push / Pop** | 进入/退出二级页 | `.smooth(duration: 0.35)` | `ζ = 1.00, k = 322.27` | 水平推进位移 `100%`（Android 系统内嵌卡片/预测返回最大视差 `18%`），底页向左视差 `-25%` 并叠加 `10%` 暗遮罩 |
| **Sheet 弹出与 Detent 吸附** | 展示 Sheet 或释放拖拽 | `.smooth(duration: 0.45)`（可注入初始速度） | `ζ = 0.92, k = 194.96` | Sheet 从底端滑入，底页 `scale: 1.00 → 0.93`，圆角 `0 → 16 dp` |
| **Context Menu 长按展开** | 长按 `350 ms` 触发 | `.spring(duration: 0.38, bounce: 0.22)` | `ζ = 0.78, k = 273.40` | 目标项 `scale: 1.00 → 1.03`，菜单从触发端 `scale: 0.65 → 1.00`、`alpha: 0 → 1`，背景模糊 `0 → 20 dp` |
| **Alert 弹窗入场 / 退场** | 触发确认或警告 | 入场：`.snappy(duration: 0.32)`<br>退场：`180 ms` `easeOut` | 入场：`ζ = 0.85, k = 385.53` | 入场：`scale: 1.08 → 1.00, alpha: 0 → 1`；退场：`scale: 1.00 → 0.94, alpha: 1 → 0` |
| **Toast / 状态条进出** | 成功/失败/脏状态提示 | `220 ms`，`.smooth(duration: 0.25)` | `ζ = 1.00, k = 631.65` | 垂直位移 `±8 dp`（严禁超过 `8 dp`）+ `alpha: 0 ↔ 1` |
| **表单校验错误抖动** | 非法字段提交拦截 | `280 ms`（3 次衰减震荡） | `ζ = 0.45, k = 800.0`（或关键帧序列） | 水平位移 `0 → -6 → +6 → -4 → +4 → 0 dp` |
| **键盘联动底部输入栏** | 键盘显隐 | 系统键盘弹簧 | `mass = 3.0, ζ = 4.564, k = 1000.0`（~`250 ms`） | 输入栏 `translationY` 与键盘顶边精确同步 |
| **消息发送气泡 Morph** | 点击发送按钮 | `.snappy(duration: 0.38)` | `ζ = 0.82, k = 273.40` | 文本从输入框位置上移至列表底部，外框由透明矩形过渡为 `18 dp` 圆角绿/蓝气泡 |

### 3.3 可打断性与无障碍降级规则

1. **全程可打断（Interruptible）**：所有弹簧动画必须支持手势中断与状态反转（例如 Sheet 弹出途中立即下拉、Tab 滑到一半改点另一个 Tab），保留当前瞬时速度（`initialVelocity`）接续新目标，严禁锁死 UI 或等动画播完再响应点击。
2. **系统动画关闭 / 减弱动态效果（Reduce Motion / `ANIMATOR_DURATION_SCALE == 0`）**：
   - 自动取消全部位移、缩放、旋转、弹性过冲与动态模糊半径动画。
   - 所有显隐、页面切换、弹窗与状态变化仅保留最长 `100 ms` 的纯透明度淡入淡出（`alpha 0 ↔ 1`）。
3. **触觉反馈映射（Haptics）**：
   - 开关切换 / Slider 跨刻度 / 按钮成功提交 → Android `HapticFeedbackConstants.CONFIRM` 或 `CLOCK_TICK`。
   - 长按触发 Context Menu → `LONG_PRESS`。
   - 表单错误 / 发送失败 → `REJECT`。

---

## 4. 布局规则（尺寸档位、安全区、间距网格）

### 4.1 间距网格系统（Spacing Grid）

全局唯一允许使用的间距阶梯（禁止出现 `5 / 7 / 13 / 15 dp` 等零散数值；分隔线厚度与开关内边距 `2 dp` 除外）：

| Token | 数值（`dp`） | 典型应用场景 |
|---|---|---|
| `space_xxs` | `2 dp` | 连续同向消息气泡垂直间距；Switch 内部滑块与轨道边距；Segmented 内部滑块边距 |
| `space_xs` | `4 dp` | 图标与紧邻小字间距；Tab Bar 外壳内边距；紧凑按钮组内间距 |
| `space_sm` | `8 dp` | 表单标签与输入框间距；并排胶囊按钮间距；芯片/Badge 间距 |
| `space_md` | `12 dp` | 不同发送者气泡垂直间距；卡片内部元素行距；列表头像与主文字水平间距 |
| `space_lg` | `16 dp` | 标准页面左右安全边距（Compact 宽度）；分组卡片内部左右内边距；卡片间默认垂直间距 |
| `space_xl` | `20 dp` | 宽屏 Compact（`≥ 400 dp`）页边距；分组 Section 上方间距；弹窗内边距 |
| `space_2xl` | `24 dp` | 独立大区块垂直分割；Sheet 顶部内容间距；空状态插画上下间距 |
| `space_3xl` | `32 dp` | 页面级大标题上方留白；引导页/空状态安全留白 |

---

### 4.2 控件尺寸档位（`ControlSize` Tiers）

严格对应 SwiftUI `.controlSize` 五档体系，所有可点击控件外层热区均确保不小于 `48 × 48 dp`（视觉外观可为 `28–44 dp`，热区向外扩展）：

| 档位 `ControlSize` | 视觉高度 (`dp`) | 最小点击热区 (`dp`) | 水平内边距 (`dp`) | 字号 / 字重 | 圆角 (`dp`) | 图标尺寸 (`dp`) | 适用场景 |
|---|---|---|---|---|---|---|---|
| **`.mini`** | `24 dp` | `48 × 48 dp` | `10 dp` | `12 sp` Medium | `12 dp`（胶囊） | `14 dp` | 历史记录内联小标签、「重试」微型胶囊、状态 Pill |
| **`.small`** | `32 dp` | `48 × 48 dp` | `12 dp` | `14 sp` Medium | `16 dp`（胶囊） | `16 dp` | 紧凑工具栏按钮、测试反馈辅按钮、筛选芯片 |
| **`.regular`** | `40 dp` | `48 × 48 dp` | `16 dp` | `15 sp` Semibold | `20 dp`（胶囊）或 `12 dp` | `20 dp` | 导航栏玻璃按钮（`40×40 dp`）、表单次级操作、对话框按钮 |
| **`.large`** | `50 dp` | `50 × 48+ dp` | `20 dp` | `17 sp` Semibold | `25 dp`（胶囊）或 `16 dp` | `22 dp` | 主操作按钮（「保存设置」「发送测试邮件」「清除并停用」） |
| **`.extraLarge`** | `56 dp` | `56 × 48+ dp` | `24 dp` | `17 sp` Bold | `28 dp`（胶囊） | `24 dp` | 引导页主 CTA、全宽底部唯一强操作按钮 |

---

### 4.3 核心容器与组件精确度量（Component Metrics）

| 组件 | 关键尺寸（`dp`） | 内外边距（`dp`） | 说明 |
|---|---|---|---|
| **Floating Tab Bar** | 胶囊总高 `62 dp`；内部选中胶囊高 `54 dp`；独立搜索圆钮 `54–62 dp`（热区 `≥ 48 dp`） | 距底部系统导航栏/安全区上沿 `12–16 dp`；距左右屏幕边缘 `16–20 dp`；外壳内边距 `4 dp`；与搜索圆钮间距 `12 dp` | 最多容纳 `3–5` 个 Tab；图标 `22 dp`，文字 `11 sp Caption 2` |
| **Navigation Bar（常规 / 大标题）** | 常规顶栏 `44–52 dp`；大标题拓展区附加 `+52 dp`（总 `96–104 dp`）；浮空圆形按钮视觉 `40 × 40 dp`（热区 `48 × 48 dp`） | 左右安全边距 `16 dp`；多按钮玻璃胶囊内距 `4 dp`，按钮间距 `8 dp` | 大标题使用 `34 sp Bold`，滚出后转为 `17 sp Semibold` |
| **Search Bar（胶囊）** | 高 `44–48 dp` | 左右距边缘 `16 dp`；内部放大镜距左 `12–14 dp`，文字距图标 `8 dp` | 在会话主页可直接位于底部 Tab Bar 旁，或在顶部大标题下方 |
| **Switch（液态开关）** | 轨道 `64 × 28 dp`；滑块 `38 × 24 dp`（按住拉长 `42 × 24 dp` 放大 `1.35x`） | 滑块距轨道上下左右边距 `2 dp`；组件外包热区至少 `64 × 48 dp` | 仅置于 Inset Grouped 列表行右侧，左侧由文字提供完整标签 |
| **Segmented Control** | 槽高 `34 dp`（大尺寸 `40 dp`）；内部选中胶囊高 `30 dp` | 槽内边距 `2 dp`；左右距容器 `16 dp` | 最多 `2–4` 个分段，单段文字 `13–14 sp Semibold` |
| **Slider** | 轨道高 `6 dp`；拇指 `38 × 24 dp`；整体交互高度 `44–48 dp` | 轨道两端对齐容器内边距 `16 dp` | 按下时拇指转向透明折射玻璃态 |
| **Inset Grouped List（分组列表）** | 单行最小高度 `44 dp`（标准文字行建议 `52 dp`，双行摘要行 `64–72 dp`） | 分组卡片距屏幕左右 `16 dp`（大屏 `20 dp`）；行内左右边距 `16 dp`；分隔线左缩进 `16 dp`（带图标时缩进 `52–60 dp`）；Section 标题上下间距：上 `20 dp`、下 `8 dp` | 分组卡片圆角 `26 dp`，首尾行无额外外间距 |
| **会话列表行（Conversation Row）** | 最小行高 `72–76 dp`；头像直径 `48–52 dp`（圆形）；未读数字胶囊高 `20 dp`（最小宽 `20 dp`） | 左右边距 `16 dp`；头像与文字间距 `12 dp`；上下内边距 `12 dp`；标题与摘要垂直间距 `2–4 dp` | 右上角时间戳 `15 sp`，右下角置顶图标 `16 dp` / 未读徽章 |
| **消息气泡（Message Bubble）** | 最大宽度为屏宽 `75%`–`78%`（单行不截断）；最小高度 `36 dp` | 气泡内边距：水平 `14 dp`、垂直 `8–10 dp`；屏幕左右边距 `12–16 dp`；连续气泡间距 `2 dp`，分组间距 `12 dp` | 收到气泡可紧贴 `28 dp` 头像（头像距气泡 `8 dp`） |
| **底部发送输入条（Compose Bar）** | 容器最小高 `44–48 dp`（随多行文本最高撑至 `5–6` 行约 `140 dp`）；右侧发送圆钮 `32–34 dp`（热区 `48 dp`）；左侧 `+` 附件按钮 `36–40 dp` 玻璃圆钮（热区 `48 dp`） | 整体距键盘或底部安全区 `8 dp`；输入框内部水平 `14 dp`、垂直 `8–10 dp` | 输入框采用胶囊圆角（单行 `22 dp`），多行保持 `22 dp` 连续圆角 |
| **Bottom Sheet** | `.medium` 高度 `50%` 屏高；`.large` 距顶部状态栏下沿 `10 dp`；Grabber 手柄 `36 × 5 dp`（距顶 `6 dp`） | 内容左右边距 `16–20 dp`；顶部标题区高 `56 dp` | 顶角 `38 dp`（浮动模式可左右内缩 `8 dp`） |

---

### 4.4 屏幕宽度档位与系统安全区适配（Responsive & Edge-to-Edge）

| 宽度档位 | 宽度范围 (`dp`) | 页面左右边距 | 列表 / 表单最大内容宽 | 导航结构 |
|---|---|---|---|---|
| **Compact-Narrow**（小屏手机） | `320 – 379 dp`（含 `360 dp` 基准测试宽） | `16 dp` | `100%` | 底部浮空 Tab Bar + 单栏推进 |
| **Compact-Standard**（主流手机） | `380 – 599 dp` | `16 dp`（分组外边距 `16–20 dp`） | `100%` | 底部浮空 Tab Bar + 单栏推进 |
| **Medium / Expanded**（折叠屏展开 / 平板） | `≥ 600 dp` | `24 dp` | 表单与设置页居中限制最大宽 `600 dp`；会话页可启用左列表 `340 dp` + 右详情分栏 | 左侧自适应 Sidebar 或底部居中浮空胶囊 Tab Bar（最大宽 `480 dp`） |

**Edge-to-Edge 安全区铁律**：
1. 必须启用 `WindowCompat.setDecorFitsSystemWindows(window, false)`，状态栏与系统导航条全透明。
2. 列表容器（`RecyclerView` / `LazyColumn`）设置 `clipToPadding = false`，其顶部 `contentPadding` 至少预留 `statusBarHeight + 导航栏高`，底部 `contentPadding` 至少预留 `max(navigationBarHeight, imeHeight) + 浮空底栏高 + 16 dp`，确保最后一条记录永远不会被浮空玻璃栏或输入键盘遮挡。

---

## 5. SmsRelay 现有前端重构映射矩阵

本节将 `main` 分支当前基于 Fossify XML / ViewBinding 与命令式 `RelaySettingsActivity` 的前端结构，精准映射到本规范组件，**不改动任何后端广播接收、Room Outbox、Keystore 加密、SMTP 投递与过滤逻辑**：

| 现有文件 / 页面 | 当前实现痛点 | 重构目标（iOS 26 Liquid Glass 映射） | 关键量化要求 |
|---|---|---|---|
| [MainActivity.kt](../app/src/main/kotlin/org/fossify/messages/activities/MainActivity.kt) & `activity_main.xml` / `item_conversation.xml` | 传统 Material 实色搜索顶栏 + 平铺列表 | 1. 顶部 `Large Title`「信息」（`34 sp Bold`）滚动折叠为 `17 sp` 内联标题；<br>2. 右上角「设置 / 转发」「新建」收拢进 `Glass.regular` 胶囊按钮组；<br>3. 底部可配浮空搜索胶囊（`44–48 dp`）+ 滚动边缘渐隐；<br>4. 会话行 `72 dp` 高、`50 dp` 圆形头像、`10 dp` 未读蓝点、`0.5 dp` 左缩进分隔线 | 行间距内边距 `16 dp`；未读徽章 `#007AFF` / `#0A84FF` |
| [ThreadActivity.kt](../app/src/main/kotlin/org/fossify/messages/activities/ThreadActivity.kt) & `activity_thread.xml` / `item_message.xml` / `layout_thread_send_message_holder.xml` | 传统实色 Toolbar + 固定底部输入条 | 1. 顶部浮空 `Glass.regular` 联系人胶囊栏（头像 + 姓名 + 返回胶囊 + 更多胶囊）；<br>2. 消息气泡采用 `#E9E9EB`/`#262629`（收）与 `#34C759`/`#30D158`（SMS 发），`18 dp` 圆角 + 连续气泡 `2 dp`/`5 dp` 合并；<br>3. 底部浮空玻璃输入胶囊 + 键盘同步弹簧（`mass=3, k=1000, c=500`）+ 发送飞入 Morph | 气泡最大宽 `76%`；输入框高 `44 dp` 起；安全区动态避让 IME |
| [SettingsActivity.kt](../app/src/main/kotlin/org/fossify/messages/activities/SettingsActivity.kt) & `activity_settings.xml` | 顶部普通 Button 跳转转发设置 + 传统扁平分栏设置 | 1. 整页采用 `systemGroupedBackground`（`#F2F2F7` / `#000000`）；<br>2. 顶部「短信转发」设为显眼 `26 dp` 圆角卡片入口（带实时转发状态胶囊 `已启用/已停用`）；<br>3. 全量设置项收编为 `26 dp` 圆角 `Inset Grouped` 白色/深灰卡片 + `64 × 28 dp` 液态开关 | Section 上边距 `20 dp`、下边距 `8 dp`；行高 `≥ 52 dp` |
| [RelaySettingsActivity.kt](../app/src/main/java/com/raku/smsrelay/RelaySettingsActivity.kt) | 纯代码堆叠 `LinearLayout`、`CheckBox`、原生 `EditText`、`AlertDialog` 与无容器 25 条纯文本历史 | 1. **头部与脏状态**：顶栏返回按钮 + 标题「短信转发」+ 脏状态 `StatusPill`（`#FF9500` 胶囊）；<br>2. **主开关与表单分组**：`Inset Grouped`（`26 dp` 圆角）卡片内放 `64 × 28 dp`「启用邮件转发」开关 + 发件 QQ 邮箱 / 收件邮箱 / SMTP 授权码输入框（含可见性切换与错误抖动 `±6 dp, 280 ms`）；<br>3. **主操作与链路测试**：`50 dp` 高 `.glassProminent`「保存设置」胶囊按钮 +「发送测试邮件」卡片（实时观测 `QUEUED/SENDING/SENT/FAILED` 语义色胶囊）；<br>4. **后台运行与高级设置**：独立 `26 dp` 分组放两个 `64 × 28 dp` 液态开关与「高级设置」Sheet/ActionSheet 入口（二次确认保持 `systemRed`）；<br>5. **最近转发记录**：每条记录独立展示或同组分隔，带类型标签（`测试`/`短信`）、时间、语义状态胶囊与 `24 dp` `.mini`「重新投递」胶囊按钮 | 不得更改 `SmtpSettingsPolicy.hasUnsavedTestSettings` 判定、`SecureCredentialStore` 清空与 `runtime.retry` 幂等保护逻辑 |
| 次级页面与弹窗（`dialogs/`、`NewConversationActivity` 等） | 原生 `AlertDialog` 与直角弹框 | 统一迁移至 `38 dp` 圆角 `Bottom Sheet`（支持 `.medium`/`.large` Detents）与 `34 dp` 圆角 `Glass.regular` 弹窗，按钮一律胶囊化且热区 `≥ 48 dp` | 弹窗入场 `.snappy(320 ms)`，退场 `180 ms` |
