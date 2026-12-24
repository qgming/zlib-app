# AGENTS.md

本文件是给 AI coding agent 与协作者的**硬约束**。开始任何改动前，先读：

1. `AGENTS.md`（本文件）
2. `docs/ARCHITECTURE.md`
3. `docs/EAPI.md`
4. `docs/DECISIONS.md`

改书单时另读 `docs/PAPI.md`。

如果代码与文档冲突，以 `docs/DECISIONS.md` 为准；要改决策，先加一条 ADR，再改代码。

---

## 1. 项目是什么

`芝士读书`（项目名 `Zlib`）是一个面向 Android、供自己和朋友使用的 **Z-Library 非官方客户端**。它用 Kotlin 重写 `heartleo/zlib` CLI 的 EAPI 行为，不是把 Go 程序打包进 APK，也不调用任何“官方 API”。中文显示名以 ADR-053 为准；包名、签名及内部数据标识保持不变。

- 平台：Android，`minSdk 33`，`targetSdk 37`，`compileSdk 37.2`
- UI：Kotlin + Jetpack Compose + Miuix `0.9.5-rc06`（全应用 Glass 风格优先，见 ADR-116/132）
- 数据：Z-Library 移动端 EAPI；书单与图书评论使用已记录的 PAPI 接口（非公开契约，随时可能变）
- 分发：`https://github.com/qgming/zlib-app` 的 GitHub Releases 侧载 APK；不上 Google Play
- 许可证：MIT + `NOTICE` 归属声明
- 隐私：零遥测、零统计、零广告

**范围**：多账号登录/手动切换、域名体检/切换、搜索、详情、只读查看图书评论、下载队列/续传、Z-Library 云端下载记录与图书收藏、云端下载记录删除、从设置浏览「我的书单」、在详情加入／移除或新建书单（ADR-079/084/093/094/100/113）、图书及自有书单的浅色／深色图片分享与 SAF 保存（ADR-101/114）、本机文件系统分享。
**不做**：应用备份/恢复、独立本地书库/书单及其导入导出、公开书单发现与搜索、关联／延展书单（已按 ADR-099 取消）、书单收藏／编辑／删除、评论写入、书单目录的外部浏览器入口、本地电子书元数据编辑及第三方查源、内置阅读器、Kindle、微信读书导入、多书源、MCP、TUI、静默自更新。元数据范围见 ADR-030/120（仅允许本机 EPUB 只读书名、作者和内嵌封面展示）；云端图书馆与取消备份见 ADR-031；书架按 ADR-049/084 只保留“本机 / 收藏”，本机仅映射设置的下载目录实际文件，不维护独立本地书库；云端下载记录从下载管理右上角进入。登录 Cookie 导入继续保留；详情页仍展示 EAPI 图书信息。

---

## 2. 不可协商的工具链

| 组件 | 版本 |
|---|---|
| JDK | 21 |
| Gradle | 9.9.2 |
| AGP | 9.5.3 |
| Kotlin / Compose compiler | 2.5.0 |
| Compose（Miuix 传递） | 1.13.0 |
| Miuix | 0.9.5-rc06 |
| compileSdk | 37.2 |
| build-tools | 37.0.0 |
| targetSdk | 37 |
| minSdk | 33 |
| jvmTarget | 21 |

规则：

- **不要**擅自升级/降级上述版本。Miuix beta 的 API 会变；升级必须单独提交，并更新 `gradle/libs.versions.toml` 与本文件。
- `gradle.properties` 初始必须包含：
  ```properties
  android.builtInKotlin=false
  android.newDsl=false
  org.gradle.jvmargs=-Xmx6g -Dfile.encoding=UTF-8
  ```
  AGP 9 的 new DSL 与 `org.jetbrains.kotlin.android` 目前不兼容；`newDsl=false` 不是可选项。迁移到 AGP 内置 Kotlin 之前不要删除。
- `compileSdk` 必须写成 `compileSdk = 37` + `compileSdkMinor = 2`（经典 DSL）；只写 37 会停在 37.0，Miuix AAR 会拒绝。
- `miuix-blur` 的 manifest 要求 **minSdk 33**；这是本项目 minSdk 不是 31 的原因。
- 应用 `org.jetbrains.kotlin.android` 时**必须**关闭 AGP 内置 Kotlin；否则 KGP/KSP 会被拒绝。
- Java/Kotlin 目标均为 **21**（`miuix-nav` 含 JVM 21 字节码）。
- Miuix 依赖用**根坐标**（`top.yukonga.miuix.kmp:miuix-ui`），**不要**同时加 `miuix-ui-android`，否则 duplicate class。
- 不要混用 `org.jetbrains.compose.*` 与 `androidx.compose.*` 的不同版本；Compose 版本由 Miuix 的 POM 决定。
- `miuix-window` 是 Desktop JVM，**禁止**加入 Android 依赖。
- `miuix-navigation3-*` v1 不使用；导航统一用 `miuix-nav`。

### 已知构建陷阱

- 本机 `C:\Users\31645\.gradle\init.gradle` 会把 Maven Central 重定向到阿里云。Miuix beta03 是新发布，阿里云可能未同步；构建时用 `repo.maven.apache.org` 或 `exclusiveContent` 绕过，并在 `settings.gradle.kts` 里写明原因。
- `settings.gradle.kts` 显式加入了阿里云 `public` / `gradle-plugin`（国内加速），随后是 Google 与 Maven Central 回退；Miuix beta03 实际由回退仓库解析。
- `gradle-wrapper.properties` 目前用腾讯镜像下载 Gradle 9.9.2；对外发布前可切回 `services.gradle.org`，或保留并在 README 说明。
- 本机 SDK 默认只有 `platforms/android-37.0` 与 build-tools 35/36。先安装（新版 CLI 一次一个包）：
  ```powershell
  D:\Android\Sdk\cmdline-tools\latest\bin\android.exe sdk install "platforms;android-37.2"
  D:\Android\Sdk\cmdline-tools\latest\bin\android.exe sdk install "build-tools;37.0.0"
  ```
- 构建脚本用 `compileSdk = 37` + `compileSdkMinor = 2`；`android-37.0` 不能满足 Miuix 的 AAR 元数据要求。

---

## 3. 网络与凭据（安全红线）

### 3.1 EAPI 为主，书单和评论使用限定的 PAPI

只允许 `docs/EAPI.md` 和 `docs/PAPI.md` 已记录的端点。EAPI 处理登录和图书主业务；ADR-084/093/094 只允许通过 PAPI 浏览自己的书单、在详情加入或新建书单、只读查看本书评论，不抓取网页、不执行脚本、不使用 WebView 或绕过验证。ADR-099 已取消书页 HTML 解析与公开书单读取。独立预览与用户手动人机验证仅限以下明确的 WebView 例外，不作为其它数据接口或网页登录的备用通道。ADR-055/056 允许冷启动及用户手动通过独立无凭据客户端读取 GitHub Releases JSON，并按明确操作下载本项目 APK；不得复用 EAPI 会话／Cookie 或将 GitHub 加入图书域名 allowlist。

ADR-088/091 仅允许独立预览页用 WebView 渲染原站阅读页。进入或刷新时从当前镜像的 EAPI 详情实时取链接，不改写签名或主机；不注入 `remix_userid` / `remix_userkey` 或任何账号 Cookie，不限制阅读器页面及其资源 CDN 域名，预览退出清空 Cookie。预览页不参与玻璃背景采样，避免 WebView 被 `layerBackdrop` 反复捕获造成闪烁。不抓网页提取数据，不恢复网页登录。

ADR-108/109/110 另允许被标记为人机验证的可信域名打开非导出的独立进程验证页（`:domain_verification` 与独立 WebView 数据目录），由隔离进程内的 Chromium WebView 原生加载并由用户手动完成挑战；界面采用 Compose + Miuix 复刻预览页（禁用玻璃背景采样，不拦截挑战资源）。不注入、读取或回传 `remix_*` 等账号凭据，进入与退出均清理隔离 WebView Cookie 与存储，不自动求解。完成后仅提取白名单防壁垒 Cookie（`__diamwall`、`cf_clearance`、`__cf_bm`、`ddos_guard`、`_dd_`、`__ddg1_`、`__ddg2_`）及当前 WebView `User-Agent` 交回主进程，按精确主机和当前网络在内存保存最多 15 分钟，只用于同域 `/eapi/`、`/papi/` 与匿名体检；不流向图片、预览、下载 CDN 或 GitHub。重新体检原主机成功才切换。

### 3.2 域名 allowlist

只允许 HTTPS，且 host 属于以下 34 个官方后缀（含子域）、内置 32 个社区镜像精确主机或用户显式添加的精确镜像（ADR-138）：

```
1lib.sk, article.sk, articles.sk, bookabooki.fi, bookabooki.tw, czechbooks.sk,
frenchbooks.sk, german-books.sk, italian-books.sk, japanese-books.sk, lexlib.fi,
lexlib.tw, library-access.sk, librella.fi, librella.tw, portuguese-books.sk,
spanish-books.sk, thai-books.sk, urdu-books.sk, z-lib.by, z-lib.bz, z-lib.fo,
z-lib.gd, z-lib.gl, z-lib.sk, z-library.ec, z-library.gy, z-library.hn,
z-library.im, z-library.qa, z-library.sk, z-library.website, z101.by, zlib.bz
```

- 禁止 `http://`、端口、路径、查询串、userinfo、IP、单标签主机。
- 内置社区镜像与用户镜像均只信任精确 host，不扩展到子域。
- 每次启动（完成下载目录配置后）先验证上次使用的有效允许域名：健康则直接复用并进入；锁定域不可用则停在恢复页；未锁定且上次域不可用时并发探测其余允许镜像，首个健康镜像返回即立即选中并进入。进入主壳后在后台执行一次性剩余镜像探测以收集延迟与排序权重，不常驻轮询；开启自动切换（未锁定域名）时，若后台探测到显著更快的健康允许镜像会实时切换，整轮结束后收敛到实测最快的健康允许镜像并同步更新会话域（保留 Cookie）；已锁定或手动操作期间绝不自动切换（ADR-111/115/138）。体检记录每次往返延迟（`latencyMs`），健康镜像优先按实测延迟升序排序与自动选路，非健康项保留原分组顺序。
- ADR-102：体检可以匿名探测跳转目标的标准 HTTPS `/eapi/info/domains`，但域名家族的自报结果只说明接口兼容。已允许的目标可作为切换候选；其它未知发现域必须经用户明确添加，不能因体检通过或旧版曾锁定就接收 Cookie／remix 凭据或密码。
- ADR-107/111/138：域名管理直接内置 34 个官方与 32 个社区镜像（共 66 个），两组卡片均可直接体检、选择并参与启动／自动恢复与自动切换，无需首次二次授权确认或撤销授权；社区镜像按精确主机纳入 allowlist、不扩充可信后缀，来源及双线路复测见 `docs/MIRROR_AUDIT.md`。健康域名卡片展示实测延迟，用户手动添加的自定义域名保持精确主机校验与独立删除管理。
- DiamWall／防壁垒域名命中挑战页（如 `307` 自重定向 + `Server: DiamWall` + `Set-Cookie: __diamwall=…` 或其他网页验证）时，体检按 `DIAMWALL` / `CHALLENGED` 呈现。用户可点击进入 ADR-108/110 的隔离网页验证；验证失败不改变当前选择，不自动切换为当前域名。

### 3.3 凭据

- 只持久化 `remix_userid` / `remix_userkey`（以及必要的 Cookie），用 Android Keystore 加密；**密码绝不落盘**。
- EAPI 请求同时带 Cookie 与 `remix-userid` / `remix-userkey` 头；在同域同网络存在有效防壁垒验证状态时，可附加白名单防壁垒 Cookie 与对应的 WebView `User-Agent`（ADR-109/110）。
- PAPI 只把当前会话的 `remix_userid` / `remix_userkey`（以及当前网络同精确主机的白名单防壁垒 Cookie 与对应 WebView `User-Agent`，见 ADR-109/110）发送给当前受信任 HTTPS 主机，不跟随重定向、不接受新的会话 Cookie，不因书单或评论请求拒绝而使 EAPI 会话失效；图片请求不带凭据。仅 ADR-096 限定的读取允许暂时性失败后自动重试，写入绝不自动重发。
- **绝不**把凭据发给 allowlist 之外的 host 或转发到另一个来源。发送前校验 HTTPS 协议、主机、标准端口且无 userinfo；密码请求不跟随跳转。下载转入 CDN 或跟随 JSON 文件链接时切至无凭据通道，跳转不恢复 `Cookie`、`remix-userid`、`remix-userkey`。
- 日志、崩溃信息、Analytics 中不得出现 Cookie、密码、remix key、完整下载 URL 的签名参数。禁止接入任何统计 SDK。
- 登录只保留邮箱密码和 Cookie 导入；不向 WebView 写入或从中导入账号 Cookie（ADR-052/088）。
- ADR-105：手动检查更新与日志的连接失败／明确限流使用短 Toast「网络环境异常，请关闭或开启 VPN 后重试。」；启动失败静默。更新客户端只读取系统默认网络标识来区分限流等待，服务端等待时间在同一网络继续有效；网络变化不自动请求，缓存不能作为最新或可下载的依据。

### 3.4 会话

- 多账号保存加密会话，只激活一个当前账号，密码不落盘。退出指定账号清理其内存/加密会话，不清除其它账号；切换前暂停并等待当前写入停止。旧版单会话不兼容、不迁移，见 ADR-051/052。
- 额度耗尽自动切换默认关闭；显式开启后，仅明确额度错误且 profile 确认已耗尽时检查其它账号，只选择有效且剩余额度已知大于 0 的会话，每任务每账号至多一次。认证、网络及风控错误不轮换，无可用账号时暂停剩余队列；不承诺平台不会限制多账号。
- 400 `Invalid credentials` / `Please login` 视为会话过期：允许重试的读取在当前域重试一次，再提示重新登录；单次写入不重发。CDN 的通用 401/403 不能判定账号过期。
- 登录端点对部分账号会返回 `Authorization failed`；必须保留 Cookie 导入通道。

---

## 4. EAPI 契约

完整字段见 `docs/EAPI.md`。这里只列不可破坏的行为：

- 所有 POST 用 `application/x-www-form-urlencoded`；`Accept: application/json`；固定桌面 Chrome UA。
- 列表接口的 `limit` 用 50；搜索分页从 1 开始。
- 响应统一是 `{ "success": 0|1, "error": "...", ... }`；**先解析 envelope，再判断 HTTP 状态**，否则会丢掉服务端错误文本。
- 下载：`GET /eapi/book/{id}/{hash}/file` → 302 到 CDN；必须跟随，但按 §3.3 剥离凭据；文件名优先 `Content-Disposition`，其次 URL 末段。
- 图书引用统一 `id:hash`；只有数字 ID 的历史删除用 `/eapi/user/book/{id}/delete`。
- ISBN 规范化：去 `-`/空格、转大写；ISBN-10 校验含 `X`；无效值置空；`identifier` 可能包含多个值或 ASIN。
- 全文本搜索 EAPI 不支持；不要假装支持。

---

## 5. 下载与存储

- 只写用户通过 SAF 选择的目录树；持久化 URI 权限。`.part` 与最终文件同目录；先记录待交付文件及完整性证据，再 rename 或 copy+delete。进程恢复先核对交付记录；未确认完成的目标不进书架（ADR-103）。
- 队列顺序执行，并发固定 **1**；暂停/取消/恢复必须跨进程存活（Room 持久化）。
- 下载任务在“下载中”状态旁显示实时速度，约每秒更新，按 1024 进制切换 KB/s／MB/s 并保留一位小数；仅统计本次传输新增字节，续传重新计速、无新增字节时为零。速度仅在内存保存，停止传输即清除，见 ADR-128。
- 前台 `Service`（`dataSync`）+ 通知；Android 13+ 处理 `POST_NOTIFICATIONS`，Android 14+ 声明前台服务类型；受限或超时时停止并保留用户可恢复的任务状态。
- 图书下载在 Android 16+ 且系统允许时请求标准 `ProgressStyle` 实时通知，已知总量显示百分比短文字，通知同步下载速度并保留暂停／取消；其它情况回退普通前台通知。用户移除后不因进度或自动重试重新发布，任务结束停止刷新，见 ADR-129。
- 续传：仅对确认是同一资源的强验证器使用 `Range` 与 `If-Range`；206 须校验来源、验证器、范围及长度，200 从零写入。没有验证器或无法确认资源同一时不得拼接。
- 配额：从 `/eapi/user/profile` 读 `daily_amount` / `daily_allowed` / `daily_remaining`；配额错误不自动重试，显示重置提示。
- 重试：仅网络错误、502/503/504，指数退避（1s/2s/4s），最多 3 次；其它 4xx 不重试。
- 下载完成后写入 Room，并触发媒体扫描/分享 URI（`FileProvider`）。不要用 MediaStore 双写。
- 下载管理“已完成”按完成确认时间从新到旧展示，使用完成时写入的 `updatedAt`，未完成队列顺序不变，见 ADR-124。已完成卡片点击按精确任务引用与当前 SAF 文档重验后交外部应用打开；缺文件用短 Toast“文件没有找到，可能已被删除”。本机 EPUB 在后台渐进读取只读书名、作者和内嵌封面，按 URI／大小／修改时间缓存，手动刷新重读，解析失败回退文件名／已知资料／占位封面；不改写文件、不查源，见 ADR-120。

---

## 6. 架构规则

### 6.1 模块图

```
:app
:core:common        :core:model        :core:designsystem
:core:network       :core:database     :core:data
:feature:search     :feature:detail    :feature:downloads
:feature:library    :feature:account   :feature:settings
```

允许的依赖方向：

- `:app` → 所有 `:feature:*` + `:core:designsystem`
- `:feature:*` → `:core:data` / `:core:designsystem` / `:core:model` / `:core:common`
- `:core:data` → `:core:network` / `:core:database` / `:core:model`
- `:core:network` / `:core:database` → `:core:model` / `:core:common`
- `:core:designsystem` → `:core:model` / `:core:common`
- **禁止** feature 之间互相依赖；**禁止** core 反向依赖 feature/app；**禁止**循环依赖。

### 6.2 UI

- 所有 Miuix 依赖与主题封装在 `:core:designsystem`；feature 只通过 `ZlibTheme`、设计系统组件使用，不直接 import Miuix 的内部实现。
- MVVM + `StateFlow`；`UiState` 不可变；Composable 不做业务逻辑与网络请求。
- 每个 feature 一个 `ViewModel`（必要时拆分）；一次性事件用 `Channel`/`SharedFlow`，不要塞进 `UiState`。
- 导航用 `miuix-nav`；底部 3 tab：发现 / 书架 / 设置（英文 Discover / Bookshelf / Settings，ADR-073/084）；发现顶部“热门 / 推荐”，首次默认热门，列表与滚动位置独立，双击底部发现入口将当前来源回到顶部（ADR-069）。书架顶部“本机 / 收藏”，首次默认本机。设置账号下方的「我的书单」打开无分组、无搜索入口的独立页面，只读展示当前账号自有书单，保留四封面卡片及单内分页。图书搜索、下载管理从发现页顶栏进入，账号和域名体检从设置进入。下载管理“下载任务 / 已完成”卡片右侧用至少 48dp 触摸区域的纯图标操作，云端下载记录从右上角云图标进入；本机文件打开／分享／真实删除在书架本机，长按菜单动作间距 12dp，见 ADR-049/051。
- 主 tab 切换使用 150ms 整页横向滑动，标题／顶栏分组与内容共同移动，底部导航固定，各页滚动状态独立，见 ADR-041。设置按“账号 → 我的书单 → 外观 → 下载目录 → 域名管理 → 关于”排列（ADR-057/084），所有选项无左侧图标及预留空间，卡片内部无行间分割线。设置分组和下载任务卡片使用 24dp 圆角；下载卡片无封面，右侧水平排列暂停／继续／重试及 X，X 仅移除任务记录，活动任务先停止写入，已完成文件保留，见 ADR-050。图书详情例外使用非导出的 `BookDetailActivity` 接入 ITGSA SharedView Kit `1.0.0.5`；SDK 仅 app 依赖，默认尝试 ROM 能力、不提供设置项，不支持时普通 Activity 转场，见 ADR-040/041 与 `docs/ANIMATIONS.md`。
- 发现页与书架的图书网格仅“2:3 封面 + 单行书名”，超长末尾省略，无整项卡片；设置支持自动/2/3/4/5 列，默认“自动”，小于 360dp 为 2 列、360–599dp 为 3 列、600–839dp 为 4 列、840dp 及以上为 5 列。缺图或加载失败使用书名和作者的经典排版书封，见 ADR-034/036。搜索结果页使用单列图文列表，左侧 2:3 封面（保留经典缺图封面与 SharedView Kit 转场来源），右侧依次展示书名、出版社普通只读文字、作者／译者及双评分、出版年份、内容语言、格式、文件大小共最多 5 项只读胶囊（自动换行、缺项不占位）；出版社缺失不留空。不可下载图书在元信息行首位显示「不可下载」状态胶囊，见 ADR-130。双评分作为首个普通胶囊显示“兴趣评分 / 下载质量”，依次为黄色／绿色，缺单项显示“—”，两项都缺失则隐藏；出版年份为空或数值零时隐藏。内容语言按应用有效中文／英文显示，未知值保留原文，不改写筛选值。搜索全部胶囊使用横向 4dp／纵向 2dp 内边距、4dp 胶囊间距与 2dp 图文间距，保留字号；详情胶囊尺寸不变，见 ADR-112/119/121–127/130。搜索序号按 ADR-130 以 `#1`、`#2`… 显示在右侧书名行右上角；书名占剩余宽度并最多两行省略，序号使用主题主色、13sp 字号／18sp 行高、半粗字重和等宽数字，单行不换行、顶对齐，不覆盖封面也不增加卡片高度。按实际展示结果从 1 连续编号，跨页接续。分页保留稳定图书标识和当前位置，等待新数据布局完成后再判断下一次预取，见 ADR-124。
- 外观默认跟随系统，也可手动选浅色或深色；不根据壁纸取色。支持的设备始终开启玻璃效果，不提供设置开关；不支持材质或低内存时自动降级。
- 登录与添加账号共用表单，Cookie 导入与登录按钮同宽；账号卡片仅用圆环展示额度，不显示底部“今日已用”文案。域名页最顶部为自动切换开关，右上角依次为全部体检和添加域名；添加及登录页更换域名使用玻璃底部面板，域名各自为 24dp 卡片，右侧切换／单独体检图标至少 48dp。关闭自动切换后锁定当前选择，手动切换更新锁定目标；单独体检不换域名。外观密度选项文案为“网络格数”，见 ADR-052。
- 设置移除组标题，各组与关于／账号／域名／下载管理卡片统一 24dp 圆角和 12dp 间距；设置／关于入口保留 Miuix 原生 56dp 最小行高，随内容自然伸展。下载目录与域名管理拆为独立卡片，入口和页面标题统一“域名管理”，见 ADR-057。设置末尾“关于”无副标题；关于页为居中透明图标、中文名称“芝士读书”和实际构建版本，下方提供检查更新、真实 GitHub Release 日志、协议与隐私、开放源代码许可，末尾“关于作者”交系统打开 `https://github.com/qgming`，无反馈及项目与开发者页面。每次冷启动检查一次 `qgming/zlib-app` 最新正式 Release，仅新版自动弹同一玻璃底部面板：上方日志、下方取消／更新。点击更新才通过独立无凭据客户端下载匹配 APK，显示进度，校验摘要／包名／签名／递增版本后保存到用户 SAF 下载目录，再由用户点击安装交系统确认；可按需引导未知来源授权，不静默安装、不后台轮询，见 ADR-053/055/056。
- 图标以用户提供的 `app/artwork/zhishi.svg` 为准，Android 矢量保留渐变与镂空；桌面为奶油色背景自适应图标，关于页仅显示透明图形、不加底板或裁切，见 ADR-054。

### 6.3 DI 与持久化

- 使用 Hilt + Room + KSP；工具链 spike 已通过并在当前代码落地，不再保留手写 `AppContainer` 回退计划，不混用第二套 DI。
- Z-Library 服务端是“我的图书馆”（云端已下载、收藏、书单）的数据真相；Room 保存下载队列、续传进度及已知文件元信息。本机文件列表以 SAF 当前下载目录及子目录扫描为准，按 URI 关联 Room 元信息；仅可见期间监听变化与定时核对，排除未交付文件，按精确 URI 重验操作对象，拒绝旧目录选择。云端数据如需缓存，必须按账号隔离并可重新拉取，不建立独立本地书单或收藏标记；DataStore 存设置与会话；Keystore 存凭据。
- 迁移必须写 `Migration` + 测试；禁止 `fallbackToDestructiveMigration` 进 release。
- 所有 IO 在 `Dispatchers.IO`；下载在 Service 的独立 scope；UI 只收集 Flow。

### 6.4 状态机

- 下载：`QUEUED → RESOLVING → DOWNLOADING → COMPLETED | FAILED | PAUSED | CANCELLED`。
- 域名：`UNKNOWN → PROBING → HEALTHY | CHALLENGED | DIAMWALL | REDIRECT_LOOP | HTTP_ERROR | NETWORK_ERROR | INVALID`。
- 登录：`LOGGED_OUT → AUTHENTICATING → LOGGED_IN | AUTH_FAILED`；会话过期回到 `LOGGED_OUT` 并保留提示。

---

## 7. 范围与分期

v1 交付：

- A 核心：搜索/筛选/分页、详情、下载队列/续传、云端图书馆、收藏/下载记录、推荐/热门、配额、域名体检、本机文件分享/删除
- D 云端下载记录删除、多账号管理、浏览自己的书单、详情内只读评论与加入／新建书单；不以本地书单代替

详情页顶栏右侧支持云端收藏/取消收藏，已收藏显示红心，状态与写入结果以服务端为准，见 ADR-033/088。作者下方按双评分、出版年份、当前文件格式和大小显示图标胶囊；兴趣评分为黄色、下载质量为绿色，同一胶囊内以“/”分隔，原位置与尺寸不变，其余字段缺项不占位，出版年份为空或数值零时隐藏，窄屏自动换行，见 ADR-121–123。简介本地处理 EAPI 的分段、换行和常见富文本，排版超过五行时默认收起，可展开并复制；上下箭头按钮与正文、卡片边缘等距（ADR-096）。「出版信息」在评论预览区下方展示已知的出版社、语言、版次、页数、ISBN 和完整分类，不重复胶囊字段；仅出版社为蓝色可点击搜索；书名、副标题、作者／贡献者及所有出版信息字段值均可长按选择复制，字段标签不进入选中区，见 ADR-092/130。下载右侧在支持时显示「预览」，见 ADR-085/087–089/091。版权受限图书将下载按钮替换为不可用状态，并在操作区与简介之间显示中英文引用卡片，见 ADR-130/131。用户于 2026-11-22 确认收藏功能及下载管理内云端下载记录真机验证成功；账号切换、多设备和异常路径仍需独立验收。

简介与出版信息之间预览 0–3 条主评论，下方「查看更多评论」进入列表；预览与列表的卡片均可直接打开评论详情。「加入书单」按 ADR-100 移到该按钮下方，使用相同宽度与样式，仍打开原四封面选择／创建面板，点击已加入的书单可直接移除（ADR-113）。评论列表无书名，正文最多三行，右下回复数和点赞数仅显示图标与数字；详情按回复层级显示全文，嵌套回复取消左侧缩进保持全宽展示，并用本地化的「回复@作者：」标注，见 ADR-093–096/113。

图书详情顶栏为收藏、分享，书单详情顶栏也提供分享；按 ADR-101/114 打开非导出的图片分享页，顶栏右侧支持切换浅色／深色分享图样式。图书使用当前详情的封面、书名、作者及已知信息（移除封面外层大卡片），自有书单使用名称、已知总数及最多六本已加载图书，优先复用全局无凭据图片缓存，不新增 EAPI/PAPI 请求或改变公开状态。分享图最底部居中放置当前软件图标和本地化名称；预览与导出为同一 PNG，通过 SAF 创建文档保存，或经独立 FileProvider 临时只读授权交系统分享。不携带账号凭据、私有路径或签名链接，不自动上传。

详情中作者／译者姓名独立为蓝色可点击文本，国籍、角色与分隔符仍为普通样式，整行统一比正文大 1sp；点击姓名通过 app 回调进入独立搜索状态并自动搜索单个姓名，见 ADR-043/087。用户于 2026-11-22 确认姓名搜索正常。详情书名字重 600，姓名链接字重 500。只读详情胶囊使用横向 8dp、纵向 3dp 内边距与自然高度，见 ADR-044/086。

详情“下载图书”按钮由竖线分隔为左侧约 30%／右侧约 70% 的独立点击区。左侧版本图标通过 EAPI `/formats` 打开原玻璃格式菜单，点选后以所选文件独立 `id:hash` 入队；空数组/错误保留已确认的当前格式，不自动下载或本地转换。成功直接列出选项，当前格式固定为第一项，不显示“未返回其他格式”小字；请求失败仍保留错误和重试。右侧直接下载当前详情已确认的文件，不请求 `/formats`；整个分区下载按钮与预览按钮等宽，内部仍为 30%／70%，窄屏可换行；两条路径共用入队防重、会话隔离及本机已有文件提示，见 ADR-045/048/092/121/122。云端下载记录长按直接弹出二次确认框（不再经过单按钮底部面板，ADR-117），确认后仅删除云端记录，成功再刷新分页；该写入 GET 禁止自动重试/重定向，不影响本机文件、任务和收藏，见 ADR-046。用户确认删除菜单安全区与短提示测试正常；真实多格式非空结果、账号切换及异常路径仍需专项验收。

玻璃底部面板由设计系统统一消费顶栏浮动内边距并预留导航栏／横向刘海安全区和 16dp 底部间距，支持顶栏左右两侧操作按钮（ADR-047/117），feature 不重复添加；所有底部短提示统一使用设计系统 Toast（系统 Toast 短样式、无按钮），不插入顶部卡片、不再使用 Snackbar，见 ADR-064/067/129。详情的加入下载队列、重复入队、重新下载和打开已有文件失败也使用 Toast，不在下载按钮下保留消息文字。提示随页面退出和会话变化清除，重新进入不重放。

GitHub 更新检查、真实发布日志与显式 APK 下载／安装按 ADR-055/056 提前纳入当前版本；不做后台轮询或静默安装。书单及图书评论只允许 ADR-084/093/094 与 [PAPI.md](docs/PAPI.md) 列出的请求；其它端点须另立 ADR。
应用备份/恢复及本地书库/书单导入导出已按 ADR-031 取消。
本地元数据编辑及其格式/查源扩展已取消，不自动延期；ADR-120 仅允许本机 EPUB 只读展示，进一步扩展需另立 ADR（见 ADR-030/120）。
v2+：不做内置阅读器；如要做，另立 ADR 和独立模块。

---

## 8. 签名与仓库卫生

- 本地签名复用 `C:\Users\31645\Desktop\qgming2026.jks`，alias `qgming`。在项目根目录用**不提交**的 `key.properties` 指向它。
- **禁止**提交：`key.properties`、`local.properties`、`*.jks`、`*.keystore`、任何密码/Token、`build/`、`.gradle/`。
- CI 用 GitHub Secrets 注入 base64 keystore 与密码；日志中不得打印 secret。
- 更换签名会导致朋友无法覆盖安装；不要随意换 key。
- 提交前跑 `git diff --cached` 检查是否混入 secrets；`.gitignore` 不是保险。

---

## 9. 构建、测试、完成定义

```powershell
# 正式通用版构建（ADR-074：日常打包不附带调试包或独立架构包）
.\gradlew.bat :app:prepareReleaseAssets

# 单测 + lint
.\gradlew.bat test lint

# 指定模块
.\gradlew.bat :core:network:testDebugUnitTest
```

完成定义（Definition of Done）：

1. 代码可编译，`:app:prepareReleaseAssets` 通过，生成沿用原签名的正式通用 APK。
2. 新增/修改逻辑有单测；网络映射用 MockWebServer；Room 变更带 migration 测试。
3. `lint` 无新增 error；无 secrets、无调试日志泄漏。
4. 更新 `docs/DECISIONS.md`（若改变决策）与相关文档。
5. 不破坏 §3 的安全红线与 §6 的依赖方向。

---

## 10. 代码地图

```
app/                       Application、MainActivity、导航壳、DI 入口
core/common/               结果类型、错误模型、dispatcher、扩展
core/model/                Book、Account、DownloadItem、Domain、UiState 共享模型
core/designsystem/         Miuix 主题、颜色、组件封装（唯一允许直接依赖 Miuix 的地方）
core/network/              OkHttp、EapiClient、PAPI、Cookie/重定向策略、域名探测
core/database/             Room entities/DAO/DB、迁移
core/data/                 Repository、下载队列、会话、设置
feature/search/            搜索 + 筛选 + 分页
feature/detail/            详情、评论、加入书单底部面板 + 下载/分享入口
feature/downloads/         队列／已完成 UI + 前台服务控制 + 云端下载记录图标入口
feature/library/           书架：本机文件打开/分享/删除 + 图书收藏；我的书单与云端下载记录页
feature/account/           登录（密码/Cookie）+ 多账号卡片/切换/退出 + 配额
feature/settings/          域名、目录、主题、关于、真实发布日志与更新面板
```

---

## 11. Agent 工作流

1. 读 §1–§7 与相关文档，确认改动属于 v1 范围。
2. 先写/改 ADR（若涉及决策），再改代码。
3. 小步提交；每个 commit 只做一件事。
4. 本地跑 `test lint :app:prepareReleaseAssets`；按 `docs/RELEASING.md` 校验正式通用 APK 的四种原生 ABI、签名和摘要。默认不生成调试包或独立架构包，只有用户明确要求时才另行打调试包（ADR-074）。启用 CI 后必须保持通过。
5. 不猜 API：字段以 `docs/EAPI.md`、`docs/PAPI.md` 和真实响应为准；失败时先加日志脱敏，再定位。
6. 不绕过安全红线；不在 feature 里直接发请求；不把 Miuix 泄漏到 core:data。
7. 文档与代码同 commit 更新。

---

## 12. 已知风险

- Miuix `0.9.5-rc06` 是预览候选版本，API 可能在下个版本微调；升级前先看 release notes。
- Compose `1.13.0` 由 Miuix 传递确定；不要同时引入不兼容版本的 Compose 第三方库。
- Hilt/KSP 已通过当前工具链构建；后续升级仍须独立验证，不混用第二套 DI。
- 阿里云镜像可能缺 beta03；构建失败先查仓库解析，不要改版本碰运气。
- Z-Library 域名/风控会变；任何“永久可用”的假设都是错的。

当前版本、发布资产与签名事实见 `docs/RELEASING.md` 和 `README.md`；验证边界见 `docs/TESTING.md`。打包只生成含四种 ABI 的正式通用 APK（ADR-071/074）。界面与交互行为以 `docs/DECISIONS.md` 的现行 ADR 为准，不在本文件重复记录发布流水账。
