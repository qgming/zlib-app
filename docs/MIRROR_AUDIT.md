# 镜像检查记录

## 2026-12-24 全量双路复测与扩充（ADR-138）

本次审计覆盖原有全部 **51** 个内置域名（17 官方 + 34 社区）与 **44** 个新增候选（来自一方官方 `GET https://zlib.bz/eapi/info/domains/singlelogin`、Lib-Talk 官方访问说明及 `open-slum.org`），在 Windows 严格 SChannel TLS 校验证书（不跳过证书）下分别经 VPN 代理与 `--noproxy '*'` 直连发起无凭据 `GET /eapi/info/domains` 探测；全部拟新增官方域名另行验证 `GET /eapi/book/most-popular` 返回 HTTP 200、`success:1` 与 100 本全球书目。

更新后内置目录为 **66 个镜像：34 个官方 + 32 个社区**（其中 7 个官方与 24 个社区支持免 VPN 直连）。

### 移除的 4 个不可用旧域

| 主机 | 原分组 | VPN 实测 | 直连实测 | 移除原因 |
|---|---|---|---|---|
| `z-lib.fm` | 官方 | TLS 证书过期（`SEC_E_CERT_EXPIRED`，2026-11-12 过期） | 超时 | 证书已过期超过一月 |
| `zlib.re` | 官方 | `301 → https://z-lib.by/`（剥离路径） | `302 → https://zh.fuckanthropic.ru/` / 超时 | 已被官方下线（不再出现在 `/eapi/info/domains/singlelogin`） |
| `ireadhuang.sbs` | 社区 | TLS 握手失败（`curl 35`） | DNS NXDOMAIN（`curl 6`） | 双路彻底失效 |
| `adsblaze.com` | 社区 | 超时 | HTTP 200 Caddy HTML 非 EAPI 站点 | 已不再承载 Z-Library EAPI |

### 新增的 19 个已验证一方官方域名

全部 19 个域名来源自官方 `https://zlib.bz/eapi/info/domains/singlelogin` 或官方公告（Lib-Talk / `open-slum.org`），严格 TLS 下 `/eapi/info/domains` 与 `/eapi/book/most-popular`（100 本书目）均返回 HTTP 200 `success:1`：

| 主机 | 类型 | VPN RTT | 直连 RTT | 备注 |
|---|---|---|---|---|
| `librella.tw` | 官方（双路） | 2025ms | 1535ms | 直连 + VPN 均可用 |
| `lexlib.tw` | 官方（双路） | 2801ms | 1647ms | 直连 + VPN 均可用 |
| `lexlib.fi` | 官方（双路） | 1988ms | 1787ms | 直连 + VPN 均可用 |
| `bookabooki.fi` | 官方（双路） | 3123ms | 2164ms | 直连 + VPN 均可用 |
| `librella.fi` | 官方（双路） | 3053ms | 2180ms | 直连 + VPN 均可用 |
| `bookabooki.tw` | 官方（双路） | 2588ms | 2377ms | 直连 + VPN 均可用 |
| `japanese-books.sk` | 官方区域入口 | 1471ms | 超时 | 返回完整全球 EAPI 书目 |
| `urdu-books.sk` | 官方区域入口 | 1475ms | 超时 | 返回完整全球 EAPI 书目 |
| `thai-books.sk` | 官方区域入口 | 1499ms | 超时 | 返回完整全球 EAPI 书目 |
| `frenchbooks.sk` | 官方区域入口 | 1523ms | 超时 | 返回完整全球 EAPI 书目 |
| `german-books.sk` | 官方区域入口 | 1659ms | 超时 | 返回完整全球 EAPI 书目 |
| `spanish-books.sk` | 官方区域入口 | 1710ms | 超时 | 返回完整全球 EAPI 书目 |
| `italian-books.sk` | 官方区域入口 | 1716ms | 超时 | 返回完整全球 EAPI 书目 |
| `portuguese-books.sk` | 官方区域入口 | 1742ms | 超时 | 返回完整全球 EAPI 书目 |
| `czechbooks.sk` | 官方区域入口 | 1769ms | 超时 | 返回完整全球 EAPI 书目 |
| `z-lib.fo` | 官方 | 2320ms | 超时 | 官方 `singlelogin` 列表 |
| `z-library.hn` | 官方 | 2545ms | 超时 | 官方 `singlelogin` 列表 |
| `z-lib.bz` | 官方 | 2835ms | 超时 | 官方 `singlelogin` 列表（`support@z-lib.bz`） |
| `library-access.sk` | 官方 | 2941ms | 超时 | 官方 Lib-Talk / `open-slum.org` |

### 明确排除的候选

- **安全红线排除**：`z-library.biz`、`zlib.li` / `en.zlib.li` 在 `r/zlibrary` 社区存在钓鱼／诈骗告警，即便能透传 EAPI JSON 也**绝不纳入 allowlist**。
- **仅 DiamWall 拦截不重复新增**：`z-lib.do`（513）、`z-library.la`（517）、`go-to-library.sk`（517）、`proxy.zlibraryproxies.workers.dev`（517）。
- **失效／非 EAPI／停放**：`zlib.tw`（301/302）、`zliq.online`（HTML）、`singlelogin.re` / `z-library.se`（停放跳转）、`z-lib.gs` / `z-library.rs`（TLS 失败）、`z-library.do`（超时）、`1lib.to` / `1lib.domains`（HTML）、`z-lib.cc`（403）及 2026-11-26 排除的 7 个 `zlibx` 失效域（复测仍全部失效）。

### 保留的原内置域名复测摘要

- **保留 15 个原有官方域**：`zlib.bz`（双路：VPN 1161ms / 直连 1060ms）、`z-lib.by`、`z-library.ec`、`z-library.website`、`z101.by`、`z-lib.gl`、`z-library.gy`、`articles.sk`、`article.sk`、`z-lib.gd`、`z-library.qa`（VPN 均 EAPI 200），以及 4 个活跃 DiamWall 官方域 `z-library.im`、`z-lib.sk`、`z-library.sk`、`1lib.sk`（保留在默认探测末尾供 ADR-108/110 手动验证）。
- **保留 32 个社区镜像**：除移除 `ireadhuang.sbs` 与 `adsblaze.com` 外，其余 32 个均在本次复测中至少一路返回有效 EAPI HTTP 200 JSON（其中 24 个在直连无 VPN 下亦返回有效 EAPI JSON，含复测确认双路 200 的 `interflow.ch`）。

---

## 2026-11-26 历史初查记录（ADR-107）

初查日期为 2026-11-26。当时内置目录共 51 个主机，按「官方镜像」17 个与「社区镜像」34 个展示（后由 ADR-111 与 ADR-138 更新）。

## 来源与方法

- 用户指定的 `D:\dev\zlibx-ref`，提交 `a4c9f13cc7ec07b62c03e8b07a68d4d8044fc0e3`，`lib/providers/domain_provider.dart` 的全部 41 个默认主机。
- 官方域名公告：[Lib-Talk](https://lib-talk.io/viewtopic.php?p=478#p478)，用于补充 `z-library.gy`。
- 团队定制镜像公告：[Z-Library Mastodon](https://mastodon.social/@Z_Lib_official/114844833170738691)，用于补充社区镜像 `libb.la`，不据此扩大其子域权限。

本机开启 VPN 时，以本地代理为 VPN 路径、显式不使用代理为直连路径，检查确认两路出口不同。每个域名分别发送无账号、无 Cookie 的标准 HTTPS `GET /eapi/info/domains`，校验证书，不将重定向目标的响应归给原主机。只有 HTTP 200 的有效 EAPI JSON（`success:1`、`domains` 数组）记为 `eapi`；其中任一路成功即可进入新增目录。超时、DNS 或 TLS 失败只说明本次网络观测，不认定域名永久失效。

基础检查覆盖 56 个不同主机、112 次双线路请求（参考 41 个与原官方 16 个有一个重合）；外部补充再检查 5 个主机、10 次请求。原始无凭据分类结果保存在本地 `build/qa/mirror-audit-dual-route.json` 与 `build/qa/mirror-audit-external.json`，不把临时构建目录提交进源码。

## 参考项目全部 41 个主机

`eapi` 为本次接口检查成功，`timeout` 为超时，`dns` 为解析失败，`tls` 为 TLS 握手或证书失败，`diamwall` 为人机验证。以下顺序与参考项目一致。

| 主机 | VPN | 直连 | 纳入情况 |
|---|---|---|---|
| bookroom.lifestyle | eapi | eapi | 社区 |
| bibliotheca.world | eapi | timeout | 社区 |
| bibliotheca.study | eapi | eapi | 社区 |
| bibliotheca.lifestyle | eapi | timeout | 社区 |
| luto.top | eapi | eapi | 社区 |
| bibliotheca.life | eapi | timeout | 社区 |
| anthology.lifestyle | eapi | timeout | 社区 |
| elaborate.monster | eapi | eapi | 社区 |
| s0u1.top | eapi | eapi | 社区 |
| 26h2.tech | eapi | eapi | 社区 |
| orangerain.space | eapi | eapi | 社区 |
| zouwu.top | eapi | timeout | 社区 |
| xn--t8j0bxa8hymnb.jp | eapi | timeout | 社区 |
| 553211.xyz | eapi | eapi | 社区 |
| loves.works | eapi | eapi | 社区 |
| z-library.im | diamwall | diamwall | 保留在官方组，提供手动验证 |
| ireadhuang.sbs | eapi | timeout | 社区 |
| elaborate.quest | eapi | timeout | 社区 |
| elaborate.wtf | eapi | eapi | 社区 |
| 9libmirror.tech | eapi | eapi | 社区 |
| shunfei.shop | eapi | eapi | 社区 |
| elaboratethinking.online | eapi | timeout | 社区 |
| bookorg.tech | eapi | eapi | 社区 |
| booook.me | eapi | eapi | 社区 |
| 95427279.xyz | eapi | timeout | 社区 |
| zkoo.site | eapi | eapi | 社区 |
| adsblaze.com | eapi | timeout | 社区 |
| 817523.xyz | eapi | timeout | 社区 |
| toffeeboba.com | eapi | eapi | 社区 |
| interflow.ch | eapi | timeout | 社区 |
| free2read.cc | tls | dns | 两路均失败，不新增 |
| 8964520.xyz | timeout | timeout | 两路均失败，不新增 |
| umq.me | tls | dns | 两路均失败，不新增 |
| 110434.xyz | eapi | timeout | 社区 |
| frank9527.site | timeout | timeout | 两路均失败，不新增 |
| freebooks.lol | tls | dns | 两路均失败，不新增 |
| 226272.xyz | eapi | eapi | 社区 |
| jdbooks.xyz | tls | dns | 两路均失败，不新增 |
| arcfoxxxxxx.site | tls | dns | 两路均失败，不新增 |
| 86110101.xyz | eapi | eapi | 社区 |
| 909190.xyz | eapi | eapi | 社区 |

结果为新增社区 33 个，保留已在官方组的人机验证域 1 个，排除两路均失败的 7 个。

## 网络调研补充

| 主机 | VPN | 直连 | 处理 |
|---|---|---|---|
| z-library.gy | eapi | timeout | 加入官方组；有效空 `domains` 数组 |
| libb.la | eapi | eapi | 加入社区组；有效空 `domains` 数组 |
| zh.z101.by | eapi | timeout | 已属官方后缀，不额外重复内置 |
| zlib.tw | 301 → z-lib.by | timeout | 无原主机 EAPI 成功，不新增 |
| zliq.online | HTTP 200 非 EAPI | HTTP 200 非 EAPI | 不新增 |

## 使用边界

分类依据既有目录、公告和本次兼容性检查，不将社区镜像的自报结果当作归属认证。真实账号的登录、搜索、书单、评论、下载及镜像长期可用性未通过这批匿名请求验证。

人机验证通过独立网页让用户手动操作，只回传同域 `__diamwall`，返回后原主机 EAPI 成功才切换。跨域、表单或其它未支持的挑战可能无法完成；是否通过由真机与原站实际响应决定，网页打开或测试打包通过均不能代表挑战已解除。
