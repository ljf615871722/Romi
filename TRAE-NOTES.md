# TRAE 协作 notes（Rumi ↔ TRAE）

> Boss 指令：Rumi 在本文件写任务，TRAE 读本文件干活，结果写回本文件「结果」节。Boss 只需对 TRAE 说一句「读 TRAE-NOTES.md 干活」。

## 当前任务（2026-12-15，枫漫 4.7.4 基线 cf74afc）

在 E:\fengman 里改：顶栏右上玻璃胶囊和展开菜单，质感跟底栏不匹配。

- 底栏是 Kyant 官方 LiquidBottomTabs（单引擎），照它的玻璃配方统一胶囊和菜单：同一 tint、blur、lens、高光、雾玫瑰（浅 #9E5563 / 深 #E3B7BC，克制不艳俗）。
- 菜单别重影、别大椭圆、底弧铺满；展开/收回动画单层。
- 玻璃件必须在记录层（layerBackdrop）外 overlay 采样，层内采自己必崩（4.6.98 教训）；一个视觉效果一个引擎，别叠采样（三个引擎教训）。
- 按钮大小按枫漫顶栏比例，别照搬 vivo 相册大尺寸。
- 长文本设置面实色，玻璃只给导航/短弹窗；书架卡片实色。

## 铁律

- **别推代码、别构建发布、别打 tag**，只本地改。推/发由 Boss 说了算，Rumi 验收后走 GitHub。
- 改完把结果写回本文件下方「结果」节：改了哪些文件、每处改了什么、怎么验证的、没验证什么。
- 不确定的先写进「结果」节提问，别猜着改大。

## 结果

### 验收修正（p72b，按 Rumi 2026-12-15 三条执行）

仍只本地改：未 push、未构建发布、未打 tag。

#### 三方数值（浅色 / 深色）

| 位置 | tint 色 | tint alpha | blur | lens |
| --- | --- | --- | --- | --- |
| 底栏 | #FAFAFA / #121212 | 0.40 | 8dp | 24dp |
| 顶栏胶囊 | #FAFAFA / #121212 | 0.40 | 8dp | 10dp |
| 溢出菜单 | #FAFAFA / #121212 | 0.82 / 0.86 | 18dp | 0（关） |

#### 改动文件

1. `app/src/main/java/eu/kanade/presentation/theme/AppDesignTokens.kt`
   - 恢复菜单专用：`MenuGlassTintAlphaLight = 0.82f`、`MenuGlassTintAlphaDark = 0.86f`、`MenuBlur = 18.dp`、`MenuOverscan = 28.dp`。
   - 新增胶囊专用：`TopBarCapsuleBlur = 8.dp`、`TopBarCapsuleLens = 10.dp`。
   - 新增 `liquidGlassTintColor()`（只给 tint 色）；底栏 `LiquidGlass*` 数值保持 0.4 / 8dp / 24dp 不变。

2. `app/src/main/java/eu/kanade/tachiyomi/ui/home/GlassBlur.kt`
   - `liquidGlassSurface()` 增加 `tint / blurRadius / lensRadius` 参数；胶囊改为 tint 0.4、blur 8dp、lens 10dp，仍是 `Highlight.Default`。
   - `glassDialogSurface()` 增加 `blurRadius` 参数（默认 `DialogBlur` 18dp）。
   - 恢复 `InsetRoundedShape`（只做 inset + corner，不带 reveal）。
   - `GlassMenuOverlay` 恢复 overscan：元素四边各放大 28dp；采样形 `RoundedCornerShape(内圆角 + 28dp)` 与裁剪形 `InsetRoundedShape` 同心；可见菜单裁回菜单矩形；tint 色与底栏相同、alpha 0.82/0.86；blur 18dp；lens 关；底边不内缩，底弧和玫瑰描边完整。动画仍只做 alpha 淡入 + 圆角 32dp→22dp，不 scale 含 `drawBackdrop` 的层。

3. `app/src/main/java/eu/kanade/tachiyomi/ui/home/liquid/LiquidBottomTabs.kt`
   - 未再改；仍读 `LiquidGlass*`，数值与改动前逐项一致。

4. `app/src/main/java/eu/kanade/presentation/components/AppBar.kt`
   - 未再改；胶囊调用、胶囊内玫瑰图标、更多按钮按下态沿用上一轮。

#### 怎么验证

- 白框/内框：overscan 28dp > 菜单 blur 18dp，衰减带落在裁剪外。真机停在纯白/纯黑封面页打开菜单，浅深各一次，看菜单边缘内侧 0–20dp 是否出现比中心更亮/更暗的一圈；同时看底弧是否连续、有没有被裁平。
- 重影/蛋形：展开/收回录屏逐帧，确认只有一层封面；圆角最大 32dp（不是 64dp 大圆角），底边不被 reveal 裁掉。
- 动画：起收只有淡入淡出 + 圆角变化，无缩放。
- 胶囊：与底栏同屏对比 tint 色/高光；lens 10dp 不再有半高折射的夸张环。

#### 没验证

- 未真机跑、未构建（本机无 JDK/Gradle 缓存），以上靠逐行核对 Kyant 调用与几何关系。
- 菜单 0.82/0.86 压纯白/纯黑封面的 4.5:1 未实测（沿用旧版验收值）。
- 若真机仍见内框：下一步只把 `MenuOverscan` 从 28dp 提到 32–36dp（blur 18dp 的 1.5–2 倍），不动 tint/blur/lens。

## Boss 真机反馈修正（2026-12-15，4.7.5 已发布后）

Boss 看了 4.7.5 录屏，两条必须改：

1. **胶囊点击气泡跟底栏气泡不一样**：顶栏右上胶囊里按钮按下/展开时的气泡，要跟底栏选中气泡同一套——同形状、同 tint/alpha、同高光、同雾玫瑰选中色、同按下形变/缩放感。不要现在这种单独的圆片底色。照底栏指示器（LiquidBottomTabs indicator）的做法对齐，数值同源，别另起一套。
2. **菜单玫瑰边框不要**：展开菜单的全周雾玫瑰描边去掉。菜单边缘只留玻璃自身高光/细边，跟底栏一致，不要一圈粉边。雾玫瑰只留图标/选中强调，面雾可保留克制。

其余不动：菜单 alpha 浅 0.82/深 0.86、blur 18、lens 关、overscan 同心、底弧铺满、无重影；底栏数值不变；玻璃件在记录层外 overlay，单 Kyant 引擎；别推代码，改完结果写回本文件「结果」节，报改了哪些文件和数值。

## 结果（p72c，Boss 4.7.5 反馈修正）

仍只本地改：未 push、未构建发布、未打 tag。

### 改了哪些文件

1. `app/src/main/java/eu/kanade/presentation/components/AppBar.kt`
   - 胶囊玻璃改为独立一层 `Box(matchParentSize).layerBackdrop(capsuleBackdrop).glassActionCapsule(...)`；胶囊内按钮气泡采样 `rememberCombinedBackdrop(contentBackdrop, capsuleBackdrop)`，与 `LiquidBottomTabs` 的 `combinedBackdrop` 同构。录制层与气泡是兄弟节点，气泡仍在记录层外，不在层内采自己。
   - 新增 `CapsuleActionIcon`：照底栏 indicator 同一套——`RoundedCornerShape(percent = 50)`、浅黑/深白 0.10 底、`Highlight.Default.copy(alpha = press)`、`Shadow(alpha = press)`、`InnerShadow(radius = 8dp*press, alpha = press)`、`lens(10dp*press, 14dp*press, chromaticAberration = true)`；气泡 `scale = 1 + 0.4*press`（1.4，同 `pressedScale = 70/50`），图标 `scale = 1 + 0.2*press`（1.2，同底栏 tab 内容）。
   - 菜单展开时按钮保持 0.10 选中气泡；按下时按 indicator 公式让位给 lens/高光。删掉原来的 `surfaceContainerHigh` 圆片和单独的 1.12 缩放。
   - 不活跃（未按下、未展开）时不组合气泡，避免 `drawBackdrop` 把 combined layer 重复画一遍。
   - 无胶囊 / 非玻璃屏 / SDK<33 回落普通 `IconButton`，不动详情、图源等未迁屏。

2. `app/src/main/java/eu/kanade/tachiyomi/ui/home/GlassBlur.kt`
   - `glassDialogSurface` 的 outline 分支：雾玫瑰全周 stroke 改为白色 `verticalGradient` 中性细边（`rimAlpha*0.55 → rimAlpha*0.18`），底弧仍与裁剪形同心铺满；菜单不再有一圈粉边。
   - 菜单其余不变：overscan 28dp、采样形外圆角 = 内圆角 + 28dp、tint 0.82/0.86、blur 18dp、lens 关、面雾保留。

3. `app/src/main/java/eu/kanade/presentation/theme/AppDesignTokens.kt`
   - 删除 `MenuRoseOutlineAlphaLight/Dark`（不再使用）；保留 `MenuRoseMistAlphaLight/Dark`、图标/分隔线雾玫瑰。
   - 底栏、胶囊、菜单其余 token 数值不变。

4. `LiquidBottomTabs.kt` 未改；底栏仍是 0.4 tint / 8dp blur / 24dp lens。

### 这次后的数值

| 位置 | tint 色 | tint alpha（浅/深） | blur | lens | 气泡/指示器 |
| --- | --- | --- | --- | --- | --- |
| 底栏 | #FAFAFA / #121212 | 0.40 / 0.40 | 8dp | 24dp | 0.10 黑/白底 + 按下 1.4 缩放 |
| 顶栏胶囊玻璃 | #FAFAFA / #121212 | 0.40 / 0.40 | 8dp | 10dp | — |
| 胶囊按钮气泡 | 同底栏 | 0.10 黑/白（选中/展开） | 采样 combined layer | 10dp/14dp chromatic（按下） | 1.4 气泡 / 1.2 图标 |
| 溢出菜单 | #FAFAFA / #121212 | 0.82 / 0.86 | 18dp | 0（关） | 中性白色高光细边，无粉边 |

### 没验证

- 未构建、未真机（本机无 JDK / Gradle 缓存）；只逐行核对 Kyant 调用、层顺序与数值。
- 胶囊气泡依赖「胶囊玻璃层先画、按钮气泡后画」的兄弟顺序（与底栏 shell→indicator 相同）；真机需看按下时有无重影/双采样异常。
- 菜单边缘白色细边在浅色纯白封面下的可见度、以及深色纯黑封面下的对比度，未真机实测。
- 若真机胶囊气泡仍显厚，优先调 `innerShadow`/`Highlight` 的 alpha，不动底栏数值。

## Boss 追加修正（2026-12-15 14:15，玫瑰发丝线全去掉）

Boss 原话：「你把顶栏和菜单栏的玫瑰发丝线都去掉」。

1. **顶栏**：玻璃顶栏底部的雾玫瑰发丝线（hairline）去掉。顶栏只留玻璃自身高光/中性细边，跟底栏一致，不要粉线。
2. **菜单**：`glassDialogSurface` 通用层顶部 y=1dp 的雾玫瑰发丝线（alpha 0.35）去掉。菜单全周中性细边保留，雾玫瑰只留图标/选中强调、分隔线和克制面雾，不要任何粉色边线。

其余不动：胶囊气泡、菜单 alpha 浅 0.82/深 0.86、blur 18、lens 关、overscan 同心、底弧铺满、无重影；底栏数值不变；玻璃件在记录层外 overlay，单 Kyant 引擎；别推代码，改完结果写回本文件「结果」节，报改了哪些文件。

## 结果（p72d，玫瑰发丝线全去掉）

只本地改：未 push、未构建发布、未打 tag。

### 改了哪些文件

1. `app/src/main/java/eu/kanade/tachiyomi/ui/home/GlassBlur.kt`
   - `glassTopBar`（Kyant）：删除 `onDrawSurface` 底部 `size.height - 1dp` 的雾玫瑰发丝线（原 `TopBarRoseHairlineAlpha`）；顶栏只剩 tint 渐变 + 白色顶部高光 + 中性玻璃边。
   - `glassDialogSurface`：删除降级面和真实玻璃面顶部 `y = 1dp` 的雾玫瑰发丝线（原 `DialogRoseHairlineAlpha`）；菜单全周中性 white 渐变细边保留，底弧仍同心铺满。
   - 菜单雾玫瑰面雾保留（`MenuRoseMistAlphaLight/Dark`），图标/分隔线雾玫瑰保留。

2. `app/src/main/java/eu/kanade/presentation/theme/AppDesignTokens.kt`
   - 删除 `TopBarRoseHairlineAlpha`。
   - `DialogRoseHairlineAlpha` 保留：仍被 `AdaptiveSheet` / `KeywordBlockSheet` 使用，不属于顶栏/菜单。

3. 其余未动：胶囊按钮气泡、菜单 tint 0.82/0.86、blur 18dp、lens 关、overscan 28dp、底栏 0.4/8/24。

### 没验证

- 未构建、未真机（本机无 JDK / Gradle 缓存）。
- 需真机确认：顶栏底边、菜单四边和顶部不再有任何粉色线；菜单只剩中性白细边、克制面雾和玫瑰图标/分隔线。

---

## 最新任务：书架重构（2026-12-15 16:17，Boss 定）

Boss 原话：「枫漫继续下个改动」→「弹窗过了，下一个书架」；追加：「颜色同步雾玫瑰」「统一规范别忘」。

**只执行本节。** 上面底栏/顶栏/弹窗各轮已经完成并验收，不要重做、不要回退。本节是整站改版第四块：**书架**。顺序仍是一块一块来：底栏、顶栏、弹窗已过；本轮只做书架，详情、阅读器、设置、图源的布局重构不在本轮。

### 工作区与边界

- 工作目录：`E:\fengman`。当前本地基线是 `cf74afc`（4.7.4），工作区已有 4 个未提交改动文件（AppBar / AppDesignTokens / GlassBlur / LiquidBottomTabs），它们已经进入已发布的 4.7.5/4.7.6。**保留这些改动，在其上继续做书架；不要 pull、reset、checkout、stash、丢弃或覆盖它们。**
- **不要 push、不要构建发布、不要打 tag、不要发 Release。** 改完把结果写回本文件末尾「结果（书架重构）」节，Rumi 验收后再落到已发布基线、同步 verify、等 Boss 点头才推。
- `TRAE-NOTES.md` 是接力文件，不入仓。
- 功能逻辑不动：书架分组、作者分组、中文备注名、搜索、筛选、排序、关键词屏蔽、选择模式、长按菜单、翻译“译”角标、下载/未读状态、图片加载与缓存，行为和数据一律不变，只换视觉与颜色。
- 已验收的玻璃顶栏、顶栏胶囊、溢出菜单、悬浮底栏不要改数值、不要改层结构。尤其：玻璃件必须在 `layerBackdrop` 记录层外 overlay，禁止在记录层内采自己（4.6.98 闪退教训）；一个视觉效果一个引擎，禁止再叠 Haze/Miuix/Kyant 三套采样。

### 先查调用链，再动手（硬要求）

4.6.44 的教训是改到了书架没用到的组件、Boss 手机上毫无变化。本轮动手前先查清并在结果里写明真实调用链，至少覆盖：

- 书架入口 `LibraryTab` 实际渲染的网格/列表组件（包括 `LibraryContent` / dynamic content / `CommonMangaItem` / 作者分组 / 单列列表等，以代码为准）；
- Boss 实际在用的显示模式：网格、列表、紧凑/舒适、只封面等现有模式都要套同一规范，不能只改其中一个模式；
- 分组标题、分类/筛选/排序入口、搜索态、空状态、选择态、徽章（未读/已下载/译/本地等）分别由哪个组件渲染；
- 哪些组件是死代码或别的页面共用。共用组件可以改，但必须在结果里列出影响面；不要为了书架顺手重构详情/阅读器/设置布局。

验收口径：打开 App 第一眼必须能看出书架变了；如果改动落在 Boss 看不见的组件上，等于没做完。

### 统一规范（全程套用，不许东拼西凑）

设计语言定死：**Material 3 Expressive 唯一框架 + 液态玻璃为导航/浮层视觉核心 + 内容层实色 + 雾玫瑰主色。** 一句话：奶油实色内容层上，浮一层透着雾玫瑰的液态玻璃导航——克制、通透、字永远读得清。

- 所有颜色、字号、间距、圆角、动效数字只从 `AppDesignTokens.kt` 与 `MaterialTheme.colorScheme` / `AppTypography` / `AppShapes` 取。新增数值先补 token 再使用；组件里不许散落新的硬编码颜色和尺寸（已有且与规范一致的除外，但要顺手收敛）。
- 同一语义全 App 一种长相：选中、徽章、芯片、分组标题、空状态、进度/加载指示，在书架内不许出现第二套样式。
- 间距只用 **4 / 8 / 12 / 16 / 24 / 32dp**；屏幕边距 16dp，网格 gutter 12dp；触控目标至少 48dp（下限 44dp）。
- 圆角：封面 12dp，卡片 16dp（与 `AppShapes.medium` 对齐），弹窗/底弹维持已验收的 28dp，按钮/芯片 pill。同屏不混方角与大圆角。
- 字阶只用现有 `AppTypography`：分组标题 16sp/500 一档，卡片书名 14sp/500、最多 2 行，作者/备注 12sp，元信息不低于 11sp。书架屏最多 3 种字号，不引入新字体。
- 动效用 `MotionScheme.standard()` 思路：按压轻微缩放（大元素约 0.97）或中性 ripple，二选一保持一致；不搞全场弹簧，不给玻璃参数做动画，不改变翻页/列表滚动行为。选中态变化不能引起布局跳动。
- 参考只借思路与参数（vivo 分组卡片/大标题/克制玻璃），落地必须翻译成本规范 token，不许搬单个控件样式。

### 颜色同步雾玫瑰（本轮重点）

现状已核：`AppDesignTokens` 已有雾玫瑰 token，但默认主题 `TachiyomiColorScheme` 仍是整套旧紫（浅 primary `#6D41C8`、深 primary `#C9B8F0`，secondary/tertiary/容器/surfaceTint 也都是紫），而书架大量组件走 `MaterialTheme.colorScheme.primary / primaryContainer / tertiaryContainer / secondary`。所以只在书架局部硬涂玫瑰色是错的，必须把**默认主题色板同步成雾玫瑰**，书架自然跟随，这才叫统一规范。

定死色值（浅 / 深）：

| 角色 | 浅色 | 深色 |
|---|---|---|
| primary | `#9E5563` | `#E3B7BC` |
| onPrimary | `#FFFFFF` | `#4A2129` |
| primaryContainer | `#F3DEE0` | `#6E3B44` |
| onPrimaryContainer | `#5C2E36` | `#F6E3E5` |
| secondary（玫瑰灰褐） | `#8A6D6B` | `#C9A9A4` |
| 按下/链接深一档 | `#8C4653` | 同深色 primary |
| surface / background | `#F4F1EA` 奶油米 | `#171512` 一带深暖灰（非纯黑） |

要求：

1. `TachiyomiColorScheme`（默认主题）浅/深两套的 primary、onPrimary、primaryContainer、onPrimaryContainer、inversePrimary、secondary、onSecondary、secondaryContainer、onSecondaryContainer、tertiary、onTertiary、tertiaryContainer、onTertiaryContainer、surfaceTint 全部去紫，换成上表雾玫瑰/玫瑰灰褐/中性暖灰的和谐阶梯。tertiary 不要再是紫，也不要引入新的高饱和色；已下载等次要徽章用玫瑰灰褐容器或中性容器，与未读/选中拉开层级即可。
2. 色值单点来源：优先让色板引用 `AppDesignTokens` 已有 Rose token（注意包与可见性，别造成循环依赖）；缺的角色先补进 token 再引用。不要在色板和组件里各写一份相同 hex。文件头注释同步更新，删掉“品牌紫”说法，写清雾玫瑰与对比度依据。
3. 可选主题不动：`LavenderColorScheme`（用户可选的紫色主题）和 Monet 动态取色保持原样；本轮只同步默认主题。结果里要写清这一点，以及默认色板变更会让其他页面（详情/设置等）的 primary 点缀色一并变玫瑰——这是颜色统一的预期效果，但那些页面的布局本轮不重构。
4. 书架范围内全局搜旧紫：`6D41C8`、`C9B8F0` 及其紫色阶梯、硬编码紫色 `Color(0x...)`、用 `secondary/tertiary` 冒充选中色的旧写法，逐处改到语义正确的 colorScheme 角色或 Rose token。改完在结果里报 grep 结果：默认色板与书架代码里旧紫应为零（Lavender 可选主题除外，要单独说明）。
5. 雾玫瑰占比克制：全屏点缀 ≤5%，只用在选中态、激活的筛选/排序、未读/更新徽章、“译”角标、进度与关键图标上。禁止大面积铺 primaryContainer 当背景，禁止紫粉渐变，禁止热粉 `#D83995` 当主色，禁止整块玻璃染粉。玻璃本体保持奶油/深灰中性 tint，只在选中指示里透玫瑰。
6. 对比度硬线：正文/标题 ≥4.5:1，大标题/图标 ≥3:1。徽章压在封面上时必须有实色底，不许靠封面颜色蒙混；纯白、纯黑封面下都要读得清。

### 书架视觉重构（卡片实色）

- **卡片实色，明确不做玻璃卡片。** 平面底色上折射不可见、每卡采样烧帧率，Boss 已定。禁止给每张卡加 `drawBackdrop`/blur/lens，禁止半透明卡片透出底下内容。玻璃只保留已验收的顶栏、胶囊、菜单、底栏（同屏玻璃层数 ≤3、一屏一个采样源的预算不许破）。
- 内容底：浅色奶油 `#F4F1EA`，深色深暖灰；卡片用 `surfaceContainerLow` 一档实色（暖白/深灰），不用纯白/纯黑卡。卡片与底色靠一档色差 + 细描边（outline 低 alpha）或极轻阴影分界，二选一、全书架统一，不要每卡重阴影（2121 本书快速滑动不能掉帧）。
- 网格：手机 3 列，≥600dp 4 列，≥840dp 5–6 列（若现有列数设置/自适应逻辑已存在，保留用户设置，只把默认值与间距/圆角/字号套规范，不要剥夺已有选项）。封面 2:3、圆角 12dp；卡片圆角 16dp；卡内边距走 8/12dp 档；标题区高度稳定，长标题截断不撑高、不错位。
- 列表模式与网格模式同一套颜色/圆角/字阶/徽章，只是排布不同；作者分组、分类分组的标题行统一：16sp/500 标题 + 12sp 数量/元信息 + 展开收起图标中性色，激活/选中才用雾玫瑰。分组之间用 16/24dp 间距分段，不用重分隔线堆砌。
- 中文备注名是书架核心：备注名作主标题优先显示（现有逻辑不变），原名/作者作次级信息；不要因为改版把备注名降级或截断得更厉害。
- 芯片与入口：筛选/排序/分类芯片实色容器，未选中中性（surfaceContainer 一档 + onSurfaceVariant 字），选中用 primaryContainer 玫瑰雾底 + onPrimaryContainer 字（或 primary 图标），pill 圆角，触控高度达标。顶栏胶囊已是玻璃，不要在内容区再造一排玻璃芯片。
- 徽章统一小 pill 实色：未读/更新用雾玫瑰系（primary 或 primaryContainer，按对比度选），已下载/本地用中性或玫瑰灰褐容器，“译”角标用玫瑰容器；字号 11sp 档、内边距走 4/8dp。徽章位置全模式一致，不遮挡标题，不随封面颜色变色。
- 选择模式：选中卡片雾玫瑰描边（约 2dp）+ 选中标记（primary 底白勾或深色对应角色），未选中卡片可轻微压暗但文字仍可读；长按进入、点选、退出行为不变；顶部选择栏颜色同步玫瑰，不留紫。
- 搜索态/空状态/无结果/加载：实色底，图标中性、关键动作雾玫瑰，文案保持中文且不改原意；加载指示用 primary 雾玫瑰。快速滚动条/字母索引（如有）thumb 用雾玫瑰或中性，选中字母用玫瑰容器，不留紫。
- 浮动按钮（如书架有筛选/排序悬浮入口）：本轮只同步颜色与圆角到规范，**不要扩大玻璃覆盖面**（胶囊按钮全覆盖 Boss 还没拍板）；已有材质保持，只去紫、套 token。
- 深浅色两套都要成立：深色卡片实色深灰、文字高对比、玫瑰用浅雾粉 `#E3B7BC` 一档；不要深色下还用浅色玫瑰容器大面积铺底。

### 性能与结构红线

- 书架 2121 本：懒加载网格/列表的 key、图片请求、预取逻辑不动；不新增每项 blur、阴影动画或逐项 backdrop 采样；不引入新依赖；不改数据库与偏好存储。
- 不改导航结构，不改顶栏/底栏的 backdrop 记录层位置；书架内容仍在原记录层内供顶/底玻璃采样，卡片本身不采样。
- 不顺手改详情、阅读器、设置、图源布局；默认色板变玫瑰带来的点缀色变化除外，且要在结果里声明影响面。

### 交付与自检（写回结果节）

改完在本文件末尾追加「结果（书架重构）」，至少写清：

1. 真实调用链与改动文件清单（每个文件改了什么、影响哪些显示模式/页面）；
2. 默认色板同步明细：哪些角色从什么紫换成什么玫瑰，Lavender/Monet 未动的声明，旧紫 grep 结果；
3. 书架各表面对照：网格/列表/分组标题/芯片/徽章/选择态/空状态/搜索态分别套了什么 token；
4. 没验证什么：本机无 JDK/Gradle 就明说未编译、未真机，不要声称已验证；列出真机要看的点（浅/深色、纯白/纯黑封面徽章可读性、2121 本快速滑动帧率、长备注名截断、选择模式、筛选激活态、顶/底玻璃无回归）；
5. 明确声明：未 push、未发布、未打 tag。

Boss 真机验收口径：打开书架第一眼是奶油实色卡 + 雾玫瑰点缀、没有紫色残留、卡片不玻璃、顶/底栏玻璃质感不变、滑动不卡。验收通过才进下一块（详情）。

---

## 枫漫设计规范 v1（2026-12-15 20:12 Boss 定，后续每块改版都套用）

### 0. 总原则

- 内容区用奶油实色卡；玻璃只给记录层外悬浮控制件（顶栏、底栏、总数胶囊、溢出菜单）；内容层内按钮一律实色；雾玫瑰只做小面积点缀；**不让 Material 默认皮肤（灰 ripple、灰影、紫灰 tonal 表面）外露**。
- Material 保留的是骨架（无障碍、触控尺寸、语义、组件结构），换掉的是皮肤。

### 1. 表面层次（由底到顶）

1. 内容底：浅色奶油 `#F4F1EA`，深色深暖灰；不用纯白/纯黑铺底。
2. 卡片 / 分组吸顶条：`surfaceContainerLow` 一档实色，卡片圆角 16dp；分界只用细描边（outline 低 alpha）或极轻阴影，二选一，不叠重阴影。
3. 弹窗 / 底部面板：28dp 大圆角实色奶油/深灰，不用 M3 默认 tonal 紫灰。
4. 悬浮控制件（顶栏、底栏、总数胶囊、溢出菜单）：真采样玻璃，必须在 `layerBackdrop` 记录层外 overlay。
5. 内容层内按钮（分组箭头钮、详情「开始」钮、阅读器栏/页码/快调 FAB）：一律实色/描边（`primaryContainer`、`surfaceContainerLow`、`surface` 等），**不做任何仿玻璃面**。

### 2. 玻璃规则

- 真采样（`liquidGlassSurface` / `drawBackdrop`）：只在记录层外 overlay 用；单 Kyant 引擎；同屏玻璃层 ≤3；禁止在记录层内采自己（4.6.98 闪退教训）。
- **没有“静态玻璃”**：`roseLiquidGlass` 及其配方（4.7.8 的仿玻璃面）已被 Boss 否决并在 4.7.9 回退；4.7.12 曾短暂复用，2026-12-15 21:09 再次全部删除，并由守门脚本 `scripts/fengman_design_check.py` 禁止再引入。
- 玻璃只给记录层外悬浮控制件；内容层内按钮、卡片、角标、数量胶囊、文字标签、分隔线一律实色/描边，不包玻璃。

### 3. 颜色

- 只从 `MaterialTheme.colorScheme`、`GlassTokens`、`BookshelfTokens` 取；组件里禁止新写 `Color(0xFF...)`。
- 默认主题 `AppTheme.DEFAULT`（雾玫瑰）；Monet 只在用户主动选择时生效（已做一次性迁移）；Lavender 保留不动。
- 旧紫全部退场：激活/选中/主按钮/进度一律 `primary`（浅 `#9E5563` / 深 `#E3B7BC`）；`AppTheme` 亮色下 `ColorScheme.active` 跟 `primary`。
- 雾玫瑰只做小面积点缀（图标激活、选中态、主按钮、小徽章），不大面积铺底。浅色用玫瑰底深玫瑰字，深色反过来。

### 4. 形状、字号、间距

- 四档圆角：卡片 16dp、封面 12dp、弹窗/底弹 28dp、按钮/芯片/胶囊全圆（percent 50）；小标签/输入框 8–12dp。
- 字阶：分组标题/页面标题 `titleMedium` 16sp/SemiBold；正文 14sp；元信息 `labelMedium` 12sp；徽章 11sp。
- 间距只用 4 / 8 / 12 / 16 / 24 / 32 档；触控区 ≥44dp（视觉尺寸可以更小）。

### 5. 交互反馈

- 目标：全 App 统一一种轻反馈——主题级 `LocalIndication` 替换 Material 灰 ripple（按压叠加极轻雾玫瑰/亮度 + 轻微缩放，约 120ms 回弹），不再逐页打补丁。
- 过渡期：凡是改到/新做的区域，显式去掉默认 ripple（`clickableNoIndication` 或 `clickable(interactionSource = null, indication = null)`），**不允许出现整条灰色 ripple 或灰影**。
- 去掉灰 ripple 后要保留可见反馈（选中底色、切换动效、轻微按压），不能纯裸点。

### 6. Material 默认皮肤清退口径

- 保留：无障碍语义、触控尺寸、状态语义、组件结构。
- 替换：水波纹、`tonalElevation` / `shadowElevation` 灰影、默认紫灰表面、默认形状、默认灰底芯片/按钮。
- 每块改完对照本规范自检，列出新旧不一致处及补丁位置。

### 7. 改版块顺序与红线

- 顺序：底栏 / 顶栏 / 弹窗（已验收）→ 书架（4.7.10–4.7.12）→ **详情页** → 阅读器 → 设置 → 图源。
- 红线：不改导航结构；不动已验收玻璃数值与层结构；卡片不做玻璃；不新增依赖；不删已有用户设置/偏好；改 Kotlin 删导入前先确认类型注解仍引用。

### 8. 发布流程（Boss 2026-12-15 20:12 追加）

- **发布必须写更新详情**：草稿转正式（draft=false）时，同步把 Release body 写成「## 枫漫 V4.7.x」+ 改动要点 + 覆盖安装说明，格式同 v4.7.9；不能留「构建产物直传，待发布」占位。
- 4.7.10、4.7.11 已补写更新详情；4.7.12 及其后每版发布都按此执行。

---

## 结果（4.7.12：四块一起收口，2026-12-15 20:30）

### 改动清单

1. **全局交互反馈（主题级）**
   - 新增 `presentation/theme/RoseIndication.kt`：`RosePressIndication`（IndicationNodeFactory + DrawModifierNode），按下叠 10% 雾玫瑰圆角色块，90ms 淡入 / 140ms 淡出，不扩散、不铺灰。
   - `TachiyomiTheme.kt`：主题内提供 `LocalIndication`（自定义轻反馈）与 `LocalRippleConfiguration`（同色低透明度），M3 组件显式 ripple 也统一成雾玫瑰。全 App（含设置、图源、阅读器、弹窗）不再出现 Material 灰 ripple。
2. **详情页**
   - 上一轮已做：章节行/章节头/相关漫画/下载指示器/底部动作栏去灰 ripple，标签芯片改奶油全圆胶囊，动作按钮改奶油胶囊卡。
   - 本轮：`MangaBottomActionMenu` 两处表面改 `surfaceContainerLow`；`MangaToolbar` 背景由 `surfaceColorAtElevation(3.dp)` 改 `surfaceContainerLow`，不再带 M3 抬升灰紫调。
3. **阅读器**
   - `ReaderTopBar` / `ReaderBottomBar` / `ReaderAppBars`：保留半透明 `surface`（0.88）实底 + 淡描边平铺卡，顶栏书签激活色改 `primary`。
   - `ReaderPageIndicator`：实色小牌 + 发丝描边。
   - `ReaderQuickSettings`：悬浮按钮回雾玫瑰实色 FAB（`primaryContainer`）；背景主题芯片换 `FengmanFilterChip`。
   - 阅读器页面/图片本身不染色；阅读器控制件不做玻璃（21:09 修正，详见下方“静态玻璃撤回”）。
4. **设置 / 更多**
   - `TextPreferenceWidget`：去掉副标题残留的 `FontFamily.Serif` 宋体，改标准无衬线 bodyMedium。
   - 全局 ripple 替换后，设置行、返回钮、开关、搜索等按压反馈统一为淡雾玫瑰（不再逐行打补丁）。
5. **图源 / 浏览**
   - 新增 `presentation/browse/components/FengmanFilterChip.kt`：全圆实色胶囊筛选芯片（未选奶油底次要字 / 选中雾玫瑰容器底深玫字，无描边）。
   - `GlobalSearchToolbar`、`GlobalSearchScreen`、`ReaderQuickSettings` 所有 FilterChip 改用该芯片。
   - `SourcesScreen`：图源卡改 16dp 圆角 + 0.5dp 淡描边；「最新」由 M3 TextButton 改雾玫瑰胶囊按钮（无水波纹）。
   - `ExtensionStoresContent`：`ElevatedCard` 改奶油实色卡 16dp + 淡描边，去 M3 灰影。

### 未验证 / 风险

- 本机无 JDK/Gradle 缓存，**未编译、未真机**；改动涉及 Kotlin API（IndicationNodeFactory、RippleConfiguration、DrawModifierNode），已推后看 CI。
- 需真机确认：全 App 按压反馈是否柔和、阅读器玻璃栏在黑白漫画面上的可读性、图源芯片选中/未选中对比、详情动作入口。

### 红线

- 未 push、未发布、未打 tag；版本号已为 4.7.12（155）。

### 追加（20:45）：更多页拆出顶层 Tab

- 根因：`TopLevelRoute.More` 不在底栏 `TABS`（只有 4 格）里，进入更多页时 `TABS.indexOf(...).coerceAtLeast(0)` 兜底成 0，误点亮「书架」；`tabIcon` 的 `else -> 书架图标` 是同类兜底。
- 修法（Boss 选方案 2）：
  - `core/navigation/AppRoutes.kt` 新增 `MoreRoute : NavKey`；`AppNavGraph.appEntries()` 注册 `entry<MoreRoute> { MoreRouteScreen() }`。
  - `HomeScreen`：删除 `TopLevelRoute.More` 与 tab 内 `entry`；`TabEvent.More` 改为根导航 `navigator.push(MoreRoute)`（快捷方式「下载」继续紧接 push `DownloadQueueRoute`，保持 更多 → 下载队列 返回栈）；`tabIcon` / `tabBadge` 改为对 4 个路由穷举，删掉 `else` 兜底。
  - `MoreTab.kt`：`MoreTab()` 改名 `MoreRouteScreen()`，删掉底栏重选事件；`MoreScreen` 增加返回箭头与玻璃顶栏（AppBar + `rememberGlassHazeState` / `hazeSource`，同 StatsScreen），不再录 `glassContentBackdrop`。
- 效果：更多页成为普通二级页，底栏不在该页显示，返回回书架；`TopLevelRoute` 与 `TABS` 一一对应，选中索引不再有兜底错位。未推送、未编译。

---

## 设计系统 v2：UI 架构升级（4.7.12 追加，Boss 2026-12-15 20:53 指定 1/2/3/5/6 一起做）

### 1. 单一 token 与组件入口

- 新增 `presentation/theme/FengmanTokens.kt`：间距（4/8/12/16/24/32）、圆角（标签 8 / 输入 12 / 封面 12 / 卡片 16 / 弹窗 28 / 胶囊全圆）、尺寸（触控 44、芯片图标 18、芯片高 32）、动效（三档 120/200/300ms；按压 90/140ms 为例外，底栏指示器保持 spring）、雾玫瑰色板与玻璃透明度、品牌/阅读器功能色。
- `GlassTokens` / `BookshelfTokens` 的颜色、圆角、间距值全部改为引用 `FengmanTokens`（值不变，调用方零改动）；`AppShapes`、`RoseIndication`、`TachiyomiTheme` 的按压透明度与时长也改读 token。
- 新增组件层 `presentation/components/`：
  - `FengmanCard`：奶油实色卡（surfaceContainerLow + 16dp + 0.5dp 淡描边），已替换 `CategoryListItem`、`MigrationConfigScreen`、`ExtensionStoresContent`、`SourcesScreen` 里的 `ElevatedCard`/手写卡片。
  - `FengmanChip`：全圆实色筛选芯片（旧 `FengmanFilterChip` 迁入并保留同名兼容函数）；全 App 11 个文件、53 处 FilterChip 全部迁到该组件。
  - `FengmanPillButton`：雾玫瑰实色胶囊按钮（Sources 页「最新」已用）。
  - `FengmanGlassIconButton`：静态雾玫瑰玻璃圆钮 + ≥44dp 触控区 + semantics（书架分组箭头已用）。
- 全 App 不再有 theme 包外的 `Color(0x...)` 硬编码（原 6 个文件 10 处全部迁进 token）。

### 2. 二级页壳层

- 新增 `FengmanSecondaryPage`（`presentation/components/FengmanPage.kt`）：统一 Scaffold + 玻璃 AppBar（返回箭头/操作区/滚动行为）+ Haze 模糊采样源 + FAB 槽；支持 String / StringResource / 自定义 titleContent 三种标题。
- 已迁移：`StatsScreen`、`DownloadQueueScreen`、`MoreScreen`、`PreferenceScaffold`（覆盖所有设置子页）。页面不再各自 rememberGlassHazeState / 手拼 AppBar / 手包 hazeSource。

### 3. 设计守门（零新增依赖）

- 新增 `scripts/fengman_design_check.py`：
  1) 禁止 theme 包外硬编码 `Color(0x...)`；
  2) `FilterChip` / `FilterChipDefaults` 只允许出现在 `FengmanChip.kt`；
  3) 禁止 `ElevatedCard`；
  4) 禁止 `FontFamily.Serif`；
  5) 禁止非零 literal `tonalElevation`/`shadowElevation`（白名单 CategoryHopper、ReaderActivity 的存量拖拽/阅读器层级）；
  6) 解析 `TachiyomiColorScheme.kt` 亮/暗色板 + `FengmanTokens.kt` 雾玫瑰 token，校验关键前景/背景对 WCAG 对比度 ≥ 4.5:1。
- 已接入 `.github/workflows/build-fork.yml`，push main 时在 Gradle 之前先跑；本地已通过。
- 截图基线（Roborazzi/Paparazzi）本轮未加：需新增依赖/测试设施，与「不新增依赖」红线冲突，留待后续讨论。

### 4. 自适应断点统一（对应原第 5 条）

- 新增 `presentation/theme/FengmanAdaptive.kt`：`FengmanBreakpoints`（Compact <600 / Medium 600–719 / Expanded ≥720）、`FengmanWindowClass`、`Configuration.isFengmanTwoPane()`、`rememberFengmanWindowClass()`、`rememberFengmanTwoPane()`。
- 全部 `isTabletUi()` 调用点（HomeScreen、SettingsMainScreen、MoreTab、MainActivity、MangaScreen、OnboardingScreen、AdaptiveSheet、ChapterNavigator、UpcomingScreenContent、DisplayExtensions）改走统一入口，分界仍与上游 720dp 等价。

### 5. 文案资源收口（对应原第 6 条）

- `MoreScreen` 全部用户可见硬编码中文迁入 moko-resources：`fengman_my_qr_code`、`fengman_qr_support_message`、`fengman_qr_load_failed`、`fengman_more_section_content`、`fengman_more_section_other`（base 英文 + zh-rCN + zh-rTW）；「关闭」复用现有 `action_close`。
- 其余存量中文（书架/搜索/设置等早期 fork 页面）仍在代码里，属已知债务，后续按页面逐步迁移；本轮不一次性大改以控制编译风险。

### 未验证 / 风险

- 本机无 JDK/Gradle，UI 架构升级仅做了静态检查（设计守门脚本通过、括号/导入人工抽查），**未编译未真机**；推 4.7.12 后由 CI 验证 Kotlin 编译。
- 涉及 Compose 签名风险点：`FengmanSecondaryPage` 三个重载、`FengmanCard`/`FengmanChip`/`FengmanGlassIconButton` 的 Compose API、`FengmanAdaptive` 的 `@ReadOnlyComposable` 调用位置；若 CI 报错按日志修正。
- `MigrationConfigScreen.kt` 原提交是历史 CRLF blob，改写后 diff 显示整文件行尾变化，属正常。

---

## 修正（2026-12-15 21:09 Boss 指正）：撤回静态仿玻璃 `roseLiquidGlass`

- Boss 指出 4.7.8 已否决的 `roseLiquidGlass`（静态仿玻璃）在 4.7.11/4.7.12 被重新带回并写进了规范。处理：
  - 删除 `GlassBlur.kt` 的 `Modifier.roseLiquidGlass` 定义，以及 `FengmanTokens` / `AppDesignTokens` 中的 `RoseGlass*` 令牌。
  - 书架分组箭头圆钮：`FengmanGlassIconButton` 改为实色 `FengmanRoseIconButton`（`primaryContainer` 圆钮，44dp 触控区保留）。
  - 详情页两处“开始”FAB：改回雾玫瑰实色胶囊（`primaryContainer` / `onPrimaryContainer`）。
  - 阅读器顶栏/底栏：恢复半透明 `surface`（0.88）实底 + 淡描边平铺卡；页码回实色小牌 + 发丝描边；快调 FAB 回 `primaryContainer` 实色。
  - 设计守门脚本新增规则：禁止 `roseLiquidGlass` / `RoseGlass` 出现，防止再引入。
  - 规范第 0/1/2 节同步改为“只有记录层外真采样玻璃，内容层内一律实色”。
- 4.7.12 本地 7 个提交（含本次修正），未推未编译。

---

## 动效 token（M4，Boss 2026-12-15 21:14 定）

### 三档固定时长（只给非按压的过渡）
- `Motion.InstantMs = 120`：即时档，小状态切换（开关、芯片选中、图标态变化）。
- `Motion.StandardMs = 200`：标准档，常规过渡（页签淡入淡出、列表/内容显隐）。
- `Motion.EmphasizedMs = 300`：强调档，大过渡（弹窗、底部面板、列表展开）。

### 例外：按压反馈不归入三档
- `Motion.PressInMs = 90` / `Motion.PressOutMs = 140`，只由 `RosePressIndication` 使用。
- 按压不是“即时档”，也不拿 `InstantMs` 去改按压；两者各管各的，避免打架。

### 不动：底栏指示器
- 底栏指示器（`DampedDragAnimation` / `LiquidBottomTabs`）是指针驱动的**弹簧回弹**，已验收通过。
- **不映射到任何固定时长 token，不改成 tween**；本轮及后续动效整理都不动这块。

### 未做 / 待定
- 系统“减少动态效果”降级本轮未接入（Boss 未拍板降级方式）；后续要加时只影响上表三档固定时长与按压淡入淡出，底栏弹簧按原样保留。
- 存量零散 `tween(200)` 等本地时长暂不逐处替换，后续改到对应页面时再换 `StandardMs`。

---

## 4.7.12 发布结果（2026-12-15 21:46）

- 推送后 CI 前两轮编译失败并修复：`TextPreferenceWidget` 缺逗号；`FengmanTokens.CircleShape` 自引用、`FengmanChip` 参数名 `iconColor`、`LiquidBottomTabs` 补 `kotlin.math.abs` 导入。
- run `49550998114`（commit `8087b26`）构建成功；v4.7.12 已发布正式版（release `483282047`），更新详情已写，产物 `fengman-4.7.12-arm64-v8a.apk` + debug 包。

---

## 4.7.13：修复搜索返回记忆——图源列表经书架返回后落成“筛选”页

- 现象：浏览 → 图源“最近更新” → 点开漫画 → 标签菜单“搜索书架” → 书架顶部“返回《xxx》” → 再返回，图源列表页落到筛选页，而不是原来的“最近更新”及滚动位置。
- 根因：`popDoubleIfFromSource` 把详情页 + 图源列表页一起弹掉，图源页 ViewModel 销毁；书架返回时 `BrowseSourceRoute(sourceId, null)` 重建，`Listing.valueOf(null)` 落成 `Listing.Search(query = null)`（即筛选页），原页签、搜索词、筛选器、滚动位置全丢。
- 修法：
  - 新增 `BrowseSourceSnapshot` / `BrowseSourceSnapshotStore`（进程内内存快照，不落盘）：点封面进详情前，把图源页的页签（热门/最近更新/搜索）、搜索词、筛选器状态、输入框文本、网格/列表滚动 index+offset 按 sourceId 存一份。
  - `BrowseSourceRoute` 增加 `restoreFromSnapshot: Boolean = false`；书架“返回《xxx》”重建图源页时带 `true`，ViewModel 在构造期读取快照还原初始状态，并在首屏数据到齐后按快照滚动定位（不足则触发翻页再定位），定位完清掉一次性还原标记。
  - 没有快照的兜底（例如漫画是从书架/全局搜索打开的）：返回图源页时落到图源默认列表（有最近更新落最近更新，否则热门），不再落成 `Search(query = null)` 的筛选页。
  - 正常从浏览页进图源（非还原）会清掉该图源的旧快照，避免还原过期位置。
  - 书架返回的详情页改为 `MangaRoute(mangaId, fromSource = true)`，与点封面进入详情一致（标签区默认展开）。
  - 列表状态（`LazyGridState` / `LazyListState`）从各列表组件内部提到 `BrowseSourceScreen`，供快照记录与还原定位共用；`BrowseSourceContent` 增加对应可选参数。
- 版本号：`versionCode 156` / `versionName 4.7.13`。本地 `:app:compileDebugKotlin` 通过、设计守门脚本通过；未推送未构建。
- 4.7.13 发布：推送 `e6a5828` 后 CI run `49722354100` 成功，草稿产物 `fengman-4.7.13-arm64-v8a.apk` + debug；已转正式版（release `484292545`，draft=false，更新详情已写，含修复说明与覆盖安装说明）。本条纯记录，不推 main。

---

## 4.7.14：关键词深度标签屏蔽 + 标签搜索竞态修复

- 基线 4.7.13 / versionCode 156，本版升 `versionCode 157` / `versionName 4.7.14`；按《枫漫 4.7.14 方法说明：关键词深度屏蔽 + 标签搜索竞态》执行，范围只做 A/B/C 三件。
- A 深度标签屏蔽（分页层预检，不做骨架占位）：
  - 新增 `KeywordDeepFilter`（单例，Semaphore 并发上限 4，单本 10 秒超时）：先用 `KeywordBlockState.isBlocked` 判标题/作者/画师/已有标签，命中直接去掉不发请求；`genre == null`（未查过）的才并发拉详情取标签，已有标签（含缓存）直接判定；查到后用标签再判一次，命中移除；单本失败/超时放行且不缓存；只记条数（本页/查详情/标签命中/基础命中/失败），不记标题与关键词。
  - 取标签走 `source.getMangaUpdate(... fetchDetails = true, fetchChapters = false)` 取 `.manga.getGenres()`，不调用 `UpdateMangaFromRemote`。
  - 新增 `KeywordDeepPagingSource` 委托包装器，包在 `BrowseSourceViewModel` 的 `getRemoteManga(...)` 外面，保留 prevKey/nextKey/itemsBefore/itemsAfter，delegate 失效时同步失效；原 pagingData `filter` 保留作兜底。
  - 全局搜索 `SearchViewModel` 主路径、retrySource、loadMore 三处接入同一检查器（多源共用同一个 Semaphore）。
  - `SourcePreferences.keywordBlockDeepEnabled`（key `browse_keyword_block_deep_enabled`，默认 true）；`KeywordBlockState.deepEnabled`；深度开关与屏蔽总开关、规则共同进 `BrowseSourceViewModel` 重拉条件；`SearchViewModel` 监听深度开关变化即时刷新。`KeywordBlockSheet` 新增「深度标签屏蔽」开关行 + 说明「读取详情标签再屏蔽，列表加载会慢一点」；全局开关/无规则/深度关任一不满足即原样返回，零额外请求。
- B 标签缓存：复用 manga 表 `remote_genre`，不建新表不加迁移。manga.sq 新增专用 `updateGenre`（只更新 `remote_genre`，且 `WHERE user_favorite_at IS NULL` 不改收藏书），`MangaRepository.updateGenre` / `MangaRepositoryImpl.updateGenre` 落地。不改 `initialized`、不碰其它列。缓存语义：`remote_genre IS NULL` = 没查过；空列表经 `StringListColumnAdapter` 编码为 `""`（非 NULL），读取解码回 `emptyList()`，表示「查过但详情没标签」，不再重查。
- C 标签搜索竞态：`BrowseSourceViewModel` 新增 `pendingGenreSearch`（带锁，存/取并清空原子）；`searchGenre()` 时 source 未就绪就存 pending 返回，init 里 source 加载完并 state 更新后 `drainPendingGenreSearch()` 补执行一次。执行时机在 4.7.13 快照还原之后，刚点的标签搜索优先于还原 listing。source 已就绪时行为不变；标签找不到回退文字搜的旧行为保留。
- 验证：本地 `:app:compileDebugKotlin` 通过（EXIT=0）；`scripts/fengman_design_check.py` 通过；仓库内无独立 verify 脚本。未推送、未构建、未打 tag、未发 Release，等 Boss 点头。

### 4.7.14 修订（Rumi 核 819cb0d 后补，推前一起改，不分两版）

- 修订一：迁移搜索豁免全部关键词屏蔽。`SearchViewModel` 新增构造参数 `keywordBlockExempt: Boolean = false` 并同步到 `State.keywordBlockExempt`；`MigrateSearchViewModel` 传 `true`，`GlobalSearchViewModel` 用默认 `false`。豁免时：①三处深度过滤调用直接跳过（零额外详情请求）；②`filteredItems` 不做 `filterNot isBlocked`；③`keywordBlockedCount` 恒为 0。
- 修订二：全局搜索关深度开关即时恢复 + 图源列表关开关真恢复。
  - `KeywordBlockState.isBlocked()`：`genre` 只在 `deepEnabled == true` 时参与匹配，深度关时只查标题/作者/画师（图源列表分页层兜底 filter 与全局搜索 filteredItems 同时受益）。
  - `KeywordDeepFilter` 新增 `enrich(mangas, block)` 非破坏性补全：基础已命中或已有标签的条目不查详情，其余并发查详情、写缓存、把 genre 填回，全部返回（无补全时返回原列表实例）；删除只由 `filteredItems` 的 `isBlocked` 做。全局搜索三处调用从 `filter` 改为 `deepEnrich`（内部调 `enrich`）；图源列表分页层保持破坏性 `filter` + 开关变化重拉 Pager 不变。
  - `SearchViewModel` 深度开关收集：记录上次值，由关到开时对现有 items 里 `genre == null` 的条目按源并发补跑 `enrich` 并回写（期间结果被新搜索替换则跳过覆盖），不必重搜；由开到关不做事，`filteredItems` 按 isBlocked 自动放行。迁移搜索豁免不补跑。
- 4.7.14 推送：`ae5fa4c` 推上 main，CI run `49740486831` completed success；草稿 Release v4.7.14（id `484396358`）产物 `fengman-4.7.14-arm64-v8a.apk` + debug 都在。本条纯记录，不单独推 main。
- 4.7.14 发布：草稿 release `484396358` 已转正式版（draft=false，published_at 2026-12-16T07:15:57Z），更新详情已写（深度标签屏蔽、开关即时生效、迁移搜索豁免、标签搜索修复、覆盖安装说明）；资产 `fengman-4.7.14-arm64-v8a.apk` + debug。本条纯记录，不推 main。

---

## 4.7.15：修切 Tab 重影（页面交叉 + 底栏双影）

- 先核时序（反编译 material-motion-compose-core 2.0.1 `MaterialFadeThroughKt`）：`getForOutgoing(200)=(200*0.35).toInt()=70ms`（fadeOut，FastOutLinearIn）；`getForIncoming=200-70=130ms`，fadeIn/scaleIn 的 `delayMillis=70`（LinearOutSlowIn），`initialScale=1f` 无缩放。即 soup 的 fadeThrough 本身是「0–70ms 旧页退、70–200ms 新页进」，画面 alpha 不重叠；但 200ms 转场期间新旧两页**同时组合**，各自把 Scaffold content 用 `layerBackdrop(contentBackdrop)` 录进同一采样源，玻璃采到混层，顶/底栏放大成双份标题与列表。另页面重叠感来自两页同时在场（新页 70ms 内 alpha=0 也在录制）。
- 第 1 步（已做）：`HomeScreen.kt` 的 `spec` 改为 `EnterTransition.None togetherWith ExitTransition.None`，`transitionSpec` / `popTransitionSpec` / `predictivePopTransitionSpec` 三处共用；删除 `TabFadeDuration` 与 `materialFadeThroughIn/Out` 导入。切页瞬时完成，动效交给底栏液态指示器。
- 第 2 步（未做）：瞬时转场下不存在新旧两页同帧在场/同帧录制，按说明「没有残影就跳过」，未改记录层结构，自采样红线不动。
- 第 3 步（量得 0dp，未改）：基础 Row 外高 58dp + 四周 4dp padding → 内容高 50dp，图标/文字中心在栏顶下 29dp；染色副本 Row 高 50dp（`BottomBarIndicatorHeight`）+ 仅水平 4dp padding，Box 高 58dp 内 `CenterStart` 垂直居中 → 顶 4dp、中心同为 29dp；水平两侧均为 4dp 边距、`weight(1f)` 等分一致（与官方 64/56 等比，差值同为 8=2×4）。两层静止时缩放均为 1（按压缩放 1→1.2 只作用于副本，为官方原样）。故两层图标中心差 0dp，无需调整，未动官方结构/`DampedDragAnimation` 弹簧参数。
- 色散 `chromaticAberration = true` 暂保留：说明要求对齐后仍见彩边双影、录屏对比后再关，本地无法录屏；真机若点按/滑动仍有彩边，再把指示器 lens 的 `chromaticAberration` 改 `false`（只关色散，折射保留）。
- 版本号：`versionCode 158` / `versionName 4.7.15`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、设计守门脚本通过；未推送、未构建。
- 4.7.15 推送：`b2780f1` 推上 main，CI run `49746169117` completed success；草稿 Release v4.7.15（id `484432868`）产物 `fengman-4.7.15-arm64-v8a.apk` + debug 都在。本条纯记录，不单独推 main。
- 4.7.15 发布：草稿 release `484432868` 已转正式版（draft=false，published_at 2026-12-16T07:55:37Z），更新详情已写（修复说明、底栏说明、覆盖安装说明）；资产 `fengman-4.7.15-arm64-v8a.apk` + debug。本条纯记录，不推 main。

---

## 4.7.16：底栏指示器点按重影收小（治双轮廓与发虚，色散保留）

- Boss 圈图口径：点「历史」时指示器内时钟图标边缘呈双、文字发虚要改；上下彩虹边正常，保留色散不关。4.7.15 瞬时转场与此无关，不碰。
- 根因（`LiquidBottomTabs.kt` 指示器 Box）：点按 pressProgress→1 时，染色副本缩放 `1→1.2` 压在原色图标/文字上露双份轮廓，叠加 lens 折射位移 `10dp/14dp` 把边缘推偏发虚，`chromaticAberration=true` 出彩虹边。
- 改动（只动两处）：
  - `LocalLiquidBottomTabScale`：`lerp(1f, 1.2f, pressProgress)` → `lerp(1f, 1.08f, pressProgress)`（收双轮廓）。
  - 指示器 `lens`：`10.dp / 14.dp` → `6.dp / 8.dp`（仍乘 pressProgress），`chromaticAberration = true` 原样保留。
- 未动：胶囊基础层 blur/tint/lens（Blur 8dp、TintAlpha 0.4、Lens 24dp）、官方三层结构、DampedDragAnimation 弹簧参数、顶栏/弹窗/菜单玻璃、记录层 overlay 位置。
- 版本号：`versionCode 159` / `versionName 4.7.16`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送、未构建。待 Boss 真机验收：点住「历史」「更新」看单份清晰不发虚且彩虹边仍在；四 Tab 切换/连点/拖动吸附正常；若收小+减 lens 后仍有双轮廓，先报截图再议（候选：点按时基础层选中图标淡出），不自行叠加改动。
- 4.7.16 推送：`9b63078` 推上 main，CI run `49755564554` completed success；草稿 Release v4.7.16（id `484494459`）产物 `fengman-4.7.16-arm64-v8a.apk` + debug 都在。本条纯记录，不单独推 main。
- 4.7.16 发布：草稿 release `484494459` 已转正式版（draft=false，published_at 2026-12-16T08:50:02Z），更新详情已写（点按重影修复说明、保留色散/手感说明、覆盖安装说明）；资产 `fengman-4.7.16-arm64-v8a.apk` + debug。本条纯记录，不推 main。

---

## 4.7.17：底栏指示器重影根治（指示器只折射内容背景，染色副本实画在其上并裁剪）

- Boss 真机录屏定性：4.7.16 收放大/减 lens 后点按仍发虚，根因是结构——指示器 Box 用 lens 折射 combinedBackdrop，里面含染色副本的选中图标/文字，字在玻璃下被折射必然发虚。对照 IT之家/bilipai：玻璃只折射背景，图标/字画在玻璃上方。
- 改法（`LiquidBottomTabs.kt` / `LiquidBottomTab.kt`）：
  - 指示器 Box `drawBackdrop(backdrop = backdrop)`（原 combinedBackdrop），lens 恢复 `10.dp / 14.dp`（乘 pressProgress），`chromaticAberration = true` 保留；删除 `tabsBackdrop` / `combinedBackdrop` 及其 remember 与 `layerBackdrop/rememberCombinedBackdrop/rememberLayerBackdrop` 导入。
  - 染色副本 Row 删除 `.alpha(0f)`、`.layerBackdrop(tabsBackdrop)`、整个 `drawBackdrop` 块与 `interactiveHighlight.modifier`；保留 `clearAndSetSemantics`、`graphicsLayer { translationX = panelOffset }`、高度 `BottomBarIndicatorHeight`、水平 4dp padding、`graphicsLayer(colorFilter = tint(accentColor))`；新增 `drawWithContent` 按指示器圆角矩形裁剪（x = edgePaddingPx + value*tabWidth（RTL 镜像 `size.width - edgePaddingPx - (value+1)*tabWidth`），y=0，宽 tabWidth，高 50dp，圆角 25dp），拖动时随 `dampedDragAnimation.value` 实时移动；整行挪到指示器 Box 之后（绘制在玻璃之上）。
  - 副本缩放改 `LocalLiquidBottomTabScale provides { 1f }`（不再放大）。
  - 为不挡住指示器手势：`LiquidBottomTab.kt` 新增 `LocalLiquidBottomTabInteractive`（默认 true），副本 Row provide false，`LiquidBottomTab` 在非交互时不再挂 `clickable`（无指针节点，事件穿透到指示器 Box/基础层，点按/拖动行为与改前一致）。
  - 角标：选「基础层保留角标」（副本 `ShowsBadge=false` 沿用现状）——副本整行带 accent 染色滤镜，若把角标挪到副本会被染成玫瑰色；待真机确认指示器玻璃/裁剪未盖住角标，若被盖再按说明改副本层并处理染色与裁剪外扩。
- 未动：胶囊基础层 blur/tint/lens（8dp/0.4/24dp）、官方三层结构、DampedDragAnimation 弹簧参数、顶栏/弹窗/菜单玻璃、记录层 overlay 位置、指示器手势 modifier。
- 版本号：`versionCode 160` / `versionName 4.7.17`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送、未构建。
- 4.7.17 推送：`a50167e` 推上 main，CI run `49760380914` completed success；草稿 Release v4.7.17（id `484527313`）产物 `fengman-4.7.17-arm64-v8a.apk` + debug 都在。本条纯记录，不单独推 main。
- 4.7.17 发布：草稿 release `484527313` 已转正式版（draft=false，published_at 2026-12-16T09:17:28Z），更新详情已写（底栏重影根治说明、手感一致、顶栏/弹窗一致、覆盖安装说明）；资产 `fengman-4.7.17-arm64-v8a.apk` + debug。本条纯记录，不推 main。

---

## 4.7.18：底栏重影根治第一步——单内容层结构（先不要彩虹边）

- 按 4.7.17 后给小K 出的方案执行 Step 1：图标/文字只画一份，始终在玻璃之上，不进任何折射/模糊/裁剪副本。
- `LiquidBottomTabs.kt` 重排为四层（从下到上）：
  1) 胶囊玻璃 Box（drawBackdrop backdrop=backdrop，vibrancy/blur/Lens 24dp 原参数；去掉原 layerBlock 点按 16dp 整行放大）；
  2) 指示器玻璃 Box（只画玻璃，drawBackdrop backdrop=backdrop、lens 10/14dp × pressProgress、chromaticAberration=true 保留，位置/缩放/阴影逻辑未动；不再挂手势）；
  3) 唯一内容 Row（高度 50dp、宽全栏、水平 4dp padding、translationX=panelOffset，`content = content`；选中态沿用 HomeScreen 已有 Filled 图标 + 雾玫瑰色）；
  4) 顶层透明手势层 Box（指示器同尺寸/同定位公式，挂 interactiveHighlight.gestureModifier + dampedDragAnimation.modifier，不参与绘制；点按穿到下层 clickable、拖动吸附沿用原机制）。
- 删除整个染色副本 Row、副本裁剪（drawWithContent/clipPath）、`LocalLiquidBottomTabInteractive`（`LiquidBottomTab` 恢复始终 clickable）、副本 tint(accentColor) 与 accentColor 变量、未用导入。角标因内容层在玻璃之上现天然可见（不再被指示器玻璃盖/裁剪），仍只在可见层绘制一次。
- 未动：胶囊玻璃参数（8dp/0.4/24dp）、弹簧与手势判定、顶栏/弹窗/菜单玻璃、记录层 overlay 位置。
- 本版无彩虹边属预期，Step 2（4.7.19）再加回（方案 A：指示器边缘棱镜带）。
- 版本号：`versionCode 161` / `versionName 4.7.18`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送、未构建。
- 4.7.18 推送：`ff18f57` 推上 main，CI run `49769117152` completed success；草稿 Release v4.7.18（id `484585818`）产物 `fengman-4.7.18-arm64-v8a.apk` + debug 都在。本条纯记录，不单独推 main。
- 4.7.18 发布：草稿 Release v4.7.18（id `484585818`）转正（draft=false，make_latest=true），更新详情已写（从“构建产物直传，待发布”替换为正式说明，含本版暂去边缘彩虹带、4.7.19 恢复的说明）。资产 `fengman-4.7.18-arm64-v8a.apk` + debug 保留。本条纯记录，不单独推 main。
- 4.7.19（Step 2）：加回底栏彩虹边（方案 A 指示器边缘棱镜带）。`GlassTokens` 新增 PrismBand 色（青/蓝/紫/暖橙/薄荷，首尾闭合）与宽度 1.25dp、浅/深基准 alpha 0.72/0.64；`LiquidBottomTabs.kt` 指示器 Box 内叠 `Canvas(matchParentSize)` 画胶囊描边 `sweepGradient`（中心透明，只画最外一圈），alpha 随 `pressProgress` +|velocity|略增（上限 0.95）。随指示器层 layerBlock 缩放/平移；不采样内容、不进内容层，不影响单份图标文字清晰度。未动：胶囊玻璃参数、弹簧/手势、顶栏/弹窗/菜单玻璃。版本号 `versionCode 162` / `versionName 4.7.19`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送、未构建。
- 4.7.19 推送：`4055623` 推上 main，CI run `49776231225` completed success；草稿 Release v4.7.19（id `484633482`）产物 `fengman-4.7.19-arm64-v8a.apk` + debug 都在。本条纯记录，不单独推 main。
- 4.7.19 发布：草稿 Release v4.7.19（id `484633482`）转正（draft=false，make_latest=true），更新详情已写（底栏指示器边缘棱镜彩虹带、随按压/拖动略增、不影响单份清晰图标文字）。资产 `fengman-4.7.19-arm64-v8a.apk` + debug 保留。本条纯记录，不单独推 main。
- 4.7.20（Step A）弹窗统一：新增 `presentation/components/FengmanDialog.kt`：`FengmanDialog`（包 `BasicAlertDialog`，28dp 圆角，默认雾面 = surfaceContainerHigh 0.85/0.88 + 顶部白高光 + 1dp 白 rim + 1dp 淡雾玫瑰发丝线；`solid = true` 走不透明同色面、不加装饰；tonal/shadow 归零）与 `FengmanBottomSheet`（ModalBottomSheet 28dp 上圆角 + 同款雾面/实色 + 装饰，`skipPartiallyExpanded` 可配）。53 处 `AlertDialog` 全量迁到 `FengmanDialog`，删除各自 shape/containerColor/tonal 覆写；长列表/长文本/输入表单共 13 处标 `solid = true`（设置列表/多选/三态、编辑文本、扩展商店添加与确认、跟踪登录、译文日志/编辑接口、术语表、WebGPU 错误日志、迁移选项、阅读快调）。5 处 `ModalBottomSheet` 迁到 `FengmanBottomSheet`（分组跳转/分组选择/全局搜索/关键词屏蔽走雾面，阅读快调实色），删除 KeywordBlockSheet 自绘装饰与 GlobalSearch/CategoryPicker 的 `frostedTopHighlight`。密集内容 `AdaptiveSheet`/`TabbedDialog` 改实色：书架搜索构建、重复漫画弹窗、图源筛选、捐赠说明、追踪页、迁移配置、书架设置、章节设置、更新筛选、即将更新筛选。`MangaBottomActionMenu` 与 `LibraryBottomActionMenu` 改 28dp 上圆角雾面 + 装饰（去 24dp 实色旧样）。保留 AdaptiveSheet 现有雾面实现（只读同一视觉）；未动菜单（Step B）。版本号 `versionCode 163` / `versionName 4.7.20`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送、未构建。
- 4.7.20 推送：`ad27798` 推上 main，CI run `49795881141` completed success；草稿 Release v4.7.20（id `484772605`）产物 `fengman-4.7.20-arm64-v8a.apk` + debug 都在。本条纯记录，不单独推 main。
- 4.7.20 发布：草稿 Release v4.7.20（id `484772605`）转正（draft=false，make_latest=true），更新详情已写（弹窗与底弹统一 28dp；短弹窗/短底弹换算轻雾面带高光/白边/淡玫瑰发丝线，长列表/密集设置/表单实色；五处 ModalBottomSheet 与长按底部操作条归并；含覆盖安装说明）。资产 `fengman-4.7.20-arm64-v8a.apk` + debug 保留。本条纯记录，不单独推 main。
- 4.7.21（Step B）菜单统一：三份重复菜单配方收口到共享 `presentation/components/DropdownMenu.kt`（22dp 圆角 / 宽 188-240 / surfaceContainerHigh 0.88 / tonal+shadow 归零 / 独立 Popup 降级面雾）。`AppBar.kt` 回落分支删去内联的 widthIn/shape/containerColor/tonal/shadow 参数与注释，改走共享默认；`TabbedDialog.kt` 的 `MoreMenu` 改走共享 `DropdownMenu`，删掉 material3.DropdownMenu 导入及重复参数；`MigrationListScreenContent.kt` 原直接导入 `androidx.compose.material3.DropdownMenu`（未上样式）改为共享 `DropdownMenu`（该文件行尾由 CRLF 归一为 LF，内容 diff 仅 2 行）；Home 顶栏溢出菜单 `GlassMenuOverlay` 真采样玻璃参数未动。`GlassTokens` 颜色/宽度 token 保持，设计守门通过；`scripts/fengman_design_check.py` 通过。版本号 `versionCode 164` / `versionName 4.7.21`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）；未推送、未构建。
- 4.7.21 推送：`a3c1be3` 推上 main，CI run `49803833216` completed success；草稿 Release v4.7.21（id `484828541`）产物 `fengman-4.7.21-arm64-v8a.apk` + debug 都在。本条纯记录，不单独推 main。
- 4.7.21 发布：草稿 Release v4.7.21（id `484828541`）转正（draft=false，make_latest=true），更新详情已写（三份菜单样式合并为共享配方：22dp 圆角/宽 188-240/面雾 0.88/去阴影漂色；全应用非 Home 下拉与二级菜单统一；Home 溢出菜单真玻璃保持；含覆盖安装说明）。资产 `fengman-4.7.21-arm64-v8a.apk` + debug 保留。本条纯记录，不单独推 main。
- 4.7.22（底栏磨砂第一步）：按 `bottombar-frost-and-bubble-spec-20261216.md` 只调两个底栏参数：`GlassTokens.LiquidGlassBlur` 8dp→18dp、`LiquidGlassTintAlpha` 0.4→0.6；为保持顶栏胶囊完全不动，新增 `TopBarCapsuleTintAlpha = 0.4f` 并在 `glassActionCapsule` 显式传入（原共享色默认值变了会影响顶栏胶囊）。未动单内容层结构、指示器、棱镜彩虹带、弹簧手势、顶栏/弹窗/菜单。版本号 `versionCode 165` / `versionName 4.7.22`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送、未构建。气泡彩虹只做评估，未改代码。
- 4.7.23（底栏气泡，路线 A）：新增 `ui/home/liquid/BubbleLens.kt`：Kyant backdrop 2.0.2 `BackdropEffectScope.runtimeShaderEffect` 接入 7-tap 光谱色散折射 shader（思路/着色器来自仓内 LiquidLens.kt 的 miuix/BiliPai 版本，Apache-2.0；坐标/offset/圆角沿用 Kyant lens 约定），色散只在形状边缘一圈（SDF 距边距离平滑淡出），中心不分色。指示器 effects 从按下才有的 Kyant lens 改为 `bubbleLens`：静止常驻 3dp/2.5dp 折射 + 色散 0.55，按住到 10dp/14dp + 0.85；静止高光 0.45→按下 1.0。SDK33+ 撤掉 4.7.19 Canvas 棱镜描边（避免双彩虹），SDK<33 静态降级仍保留原 Canvas 棱镜带。单内容层结构、手势/弹簧、胶囊磨砂 18dp/0.6、顶栏/弹窗/菜单未动。版本号 `versionCode 166` / `versionName 4.7.23`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送、未构建。含 4.7.22 磨砂提交共两条本地提交未推。
- 4.7.22 + 4.7.23 一起推送：`40fb175` 推上 main（含 `e4b7b50` 磨砂调参），CI run `49972058367` completed success；草稿 Release v4.7.23（id `485823295`）产物 `fengman-4.7.23-arm64-v8a.apk` + debug 都在（4.7.22 未单独出包，合并在此草稿里）。本条纯记录，不单独推 main。
- 4.7.23 发布：草稿 Release v4.7.23（id `485823295`）转正（draft=false，make_latest=true），更新详情已写（4.7.22 磨砂 18dp/0.6 顶栏不变 + 4.7.23 指示器真边缘色散气泡、静止基础折射/高光、按压增强、SDK33+ 撤描边彩带、老系统降级保留；含覆盖安装说明）。资产 `fengman-4.7.23-arm64-v8a.apk` + debug 保留。本条纯记录，不单独推 main。
- 4.7.24（4.7.23 闪退修复）：真机打开闪退 `Corner size in Px can't be negative (NaN)`，根因是首帧/布局过渡里 `BackdropEffectScope.size` 可能为 NaN，`<= 0f` 判断对 NaN 为 false 放行，进入 `createOutline -> CornerSize.toPx` 的 require 抛出。修：`BubbleLens.kt` 的 `bubbleLens` 对 size(宽高)/refractionHeight/refractionAmount/chromaticAberration/padding 全部先 `isFinite` 守卫并 coerceIn（位移量不超过元素尺寸、色散 0..1、高度不超半短边），异常直接跳过本帧；`cornerRadii` 校验 size/圆角 isFinite，createOutline 用 runCatching 兜底，非法圆角回落 maxRadius 或返回 null。`LiquidBottomTabs.kt`：tabWidth 非正/非有限兜底 1f；panelOffset 对 maxWidth<=0/NaN 返回 0f；指示器与手势层 translationX 对 value/width 做 isFinite+coerceIn 守卫；effects 里 progress/lensHeight/lensAmount/chromatic 全走 safeUnit/lerpSafe；highlight alpha / onDrawSurface alpha / SDK<33 Canvas press+speed+alpha+band 均加 isFinite 守卫与 coerceIn；layerBlock 抽出 `applyDampedDragScale`，对 scale/velocity 做 isFinite+coerceIn(0.25..3 / ±0.2)，分母下限 0.1。`DampedDragAnimation.kt` 的 `progress` 与 `updateVelocity` 对区间 span=0/非有限直接返回/0，不让除零出 NaN。`InteractiveHighlight.kt` drawWithContent 的 progress/size/position/radius 全加 isFinite，非法位置回落 0。未动磨砂参数、结构、手势语义、顶栏/弹窗/菜单。版本号 `versionCode 167` / `versionName 4.7.24`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送，等 Boss 点头。
- 4.7.24 推送：`fd8caf8` 推上 main，CI run `49976535858` completed success；草稿 Release v4.7.24（id `485846339`）产物 `fengman-4.7.24-arm64-v8a.apk` + debug 都在。本条纯记录，不单独推 main。
- 4.7.24 发布：草稿 Release v4.7.24（id `485846339`）转正（draft=false，make_latest=true），更新详情已写（修复 4.7.23 首帧 NaN 闪退 + 一并包含 4.7.22 磨砂 18dp/0.6 与 4.7.23 指示器真色散气泡；已装 4.7.23 可直接覆盖）。资产 `fengman-4.7.24-arm64-v8a.apk` + debug 保留。本条纯记录，不单独推 main。
- 4.7.25（4.7.24 首帧底栏灰框）：真机打开头几帧底栏胶囊外出现比胶囊大一圈的直角灰色框、约 1s 后消失。排查：Kyant `drawBackdrop` 默认 `Shadow.Default` 阴影层（按 blur*4 外扩的矩形层）首帧 mask/RenderEffect 未就绪时以灰色直角层漏出；且 `drawBackdrop` 的 lens padding 外扩层在首帧尺寸未稳时也可能越出胶囊；此前调用只省了 pressed shadow/innerShadow 参数，默认 shadow 实际仍生效。修：`LiquidBottomTabs.kt` 新增 `NoDropShadow`（radius 0 / Transparent / alpha 0 的 Shadow）显式传给胶囊玻璃与指示器玻璃的 `drawBackdrop(shadow = { NoDropShadow })`，彻底关掉默认灰影；底栏根 `BoxWithConstraints` 加 `onSizeChanged` 记录 `barSize`，`hasValidBarSize` 为假（首帧未量出宽高）时两处 `drawBackdrop` 玻璃层先不画，等实际尺寸出来再画；胶囊玻璃外层 `graphicsLayer` 增加 `shape = capsuleShape; clip = true` 显式按胶囊形状裁剪，任何首帧外扩层都裁回胶囊轮廓。指示器气泡/单内容层/手势/磨砂参数/顶栏弹窗菜单未动。版本号 `versionCode 168` / `versionName 4.7.25`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送，等 Boss 点头。
- 4.7.25 推送：`4e3630f` 推上 main，CI run `49983585903` completed success；草稿 Release v4.7.25（id `485887255`）产物 `fengman-4.7.25-arm64-v8a.apk` + debug 都在，等 Boss 验首帧灰框后点头发布。本条纯记录，不单独推 main。
- 4.7.26（底栏玫瑰实心图标+气泡，参考 Boss 2026-12-17 发的什么值得买视频）：`FengmanTokens` 新增 `TabSolidRoseLight = #9E5563`、`TabSolidRoseDark = #8F4A58`、`TabOnSolidRose = 白`，`GlassTokens` 透出；`HomeScreen.kt` 底栏 Tab 选中图标改为 30dp 圆角 10dp 实心玫瑰块 + 20dp 白图标（深色换深玫瑰），未选中透明块保持布局不跳；选中文字颜色改玫瑰（浅 `RoseIconLight` / 深 `RoseIconDark`，`animateColorAsState` 过渡）。气泡放大一点：`pressedScale` 70/50→76/50，`BubblePressRefractionHeight/Amount` 10/14→12/16dp（保持 Kyant bubbleLens、静止参数与所有 NaN 守卫）。新增点按肥皂泡反馈：`LiquidBottomTabs` 内容 Row 的 `pointerInput` 在 Initial 轮次旁听不消费，位移未超 touchSlop 才触发；`Canvas(matchParentSize)` 画在内容层之上（纯绘制不采样不碰单内容层），520ms EaseOut：玫瑰描边外圈+白高光内圈+淡填充+右下小水珠，随泡扩散淡出；触点坐标补内容 Row 垂直居中偏移。未动胶囊磨砂/单内容层/手势吸附/顶栏弹窗菜单。版本号 `versionCode 169` / `versionName 4.7.26`。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送、未构建，等 Boss 点头。
- 4.7.25 发布：草稿 Release v4.7.25（id `485887255`）转正（draft=false，make_latest=true），更新详情已写（修复启动头几帧底栏胶囊外灰色直角框：显式关默认阴影、首帧尺寸未就绪先不画、胶囊外层裁剪；含覆盖安装说明）。资产 `fengman-4.7.25-arm64-v8a.apk` + debug 保留。本条纯记录，不单独推 main。
- 4.7.26 推送：`da0c697`（含 `cf6a99c` 功能提交 + 两条记录提交）推上 main，CI run `49987220129` 已排队（head da0c697），待跑完后查草稿 Release 产物。本条纯记录，不单独推 main。
- 4.7.26 发布：CI run `49987220129` completed success；草稿 Release v4.7.26（id `485906917`）转正（draft=false，make_latest=true），更新详情已写（选中图标雾玫瑰实心块+白图标深色深玫瑰、文字玫瑰色、按压气泡放大 76/50 与折射 12/16dp、点按肥皂泡+小水珠反馈；含覆盖安装说明）。资产 `fengman-4.7.26-arm64-v8a.apk` + debug 保留。本条纯记录，不单独推 main。
- 4.7.27（Boss 要求 4.7.26 效果退回 4.7.25）：四个源文件（HomeScreen.kt / LiquidBottomTabs.kt / AppDesignTokens.kt / FengmanTokens.kt）整文件恢复到 `4e3630f`（4.7.25）版本，撤掉雾玫瑰实心图标块/玫瑰文字/气泡放大 76-50 与 12-16dp/点按肥皂泡；版本号 `versionCode 170` / `versionName 4.7.27`（接在 4.7.26 之后不回退版本号）。本地 `:app:compileDebugKotlin` 通过（EXIT=0）、`scripts/fengman_design_check.py` 通过；未推送、未构建，等 Boss 点头。
