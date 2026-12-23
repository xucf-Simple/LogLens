# 日志镜 · LogLens 0.8.56

**日志镜 · LogLens** 是一款面向移动端研发与测试工程师的一站式跨平台桌面调试工作台（Windows x64 / macOS Apple Silicon），集 **Android / iOS 实时日志采集、AI 日志诊断、HTTP/HTTPS/WebSocket 网络抓包与接口调试、JSON 编辑与语义对比、Xmind 脑图四视图预览与 26 项批处理工具箱、WebView 端内 DevTools 审查、富文本/在线文档随手笔记、测试清单、内置多标签终端** 等能力于一体，开箱即用，无需额外配置 Java / Python / ADB 环境。

---

## 核心亮点

- **全能日志工作台**：支持 Android USB/无线 ADB（含 Android 16+ Protobuf 二进制通道）及 iOS USB 日志接入测试版；多标签与左右/上下分屏、原生 Logcat 查询词法、自定义埋点/字段配色、R8 Proguard 堆栈反混淆、源码跳转、悬浮搜索栏、截图批注编辑与 MP4 录屏。
- **底部日志详情与 AI 诊断**：可调高度的底部浮层内置与 JSON 编辑器一致的文本/树形/表格三视图，支持一键「加入随手笔记」可视化定位插入；集成 AI 日志解析（LongCat / OpenAI 兼容模型），结构化输出结论、关键字段表与可点击一键套用的筛选建议。
- **网络抓包与 Postman 风格接口工作台**：内置 HTTP/1.1、HTTP/2、HTTPS MITM 解密代理与 WS/WSS 转发；抓包列表默认**最新置顶（时间倒序）**并支持一键切换正序，支持「编辑并重发」完整带入原请求参数/头/正文；涵盖代理连接与证书诊断、弱网模拟、本地/远程映射、请求与响应断点、接口结果对比及批量回归。
- **JSON 编辑器与对比工作台**：多标签文档自动持久化保存、粘贴自动美化、支持 `key: value` / 嵌套转义字符串片段智能解析、文本/树形/表格/结构大纲联动；独立 JSON 对比工作台支持双栏差异高亮、按键排序对齐、同步滚动与 F7 逐项跳转。
- **Xmind 工具箱（新增）**：内嵌四视图无限画布（**向右逻辑图 / 左右均衡导图 / 树状目录 / 大纲视图**），支持 F11 全屏沉浸与独立窗口浏览、彩虹分支、JSON 节点一键美化跳转、内嵌图灯箱与旧版 Xmind 8 XML 自动兼容；内置 **26 项 Win/Mac 通用批处理功能**（禅道 Excel、常规 Excel/CSV、Word、PPT 大纲、Markdown/OPML、交互离线 HTML、双版本 Diff、测试执行日报、图片批量提取、用例库全文检索、WinZip AES-256 加密解密），并可一键导入测试清单与随手笔记。
- **WebView 端内 DevTools 调试（新增）**：免打开浏览器，直接在 LogLens 窗口内发现手机 App 的 WebView 与 Chrome 页面，基于内嵌 JCEF + 离线官方 DevTools 前端进行 DOM / Console / Network 审查，支持自动 ADB 端口转发与远程打开网址。
- **随手笔记与测试清单（新增）**：随手笔记支持富文本与 Markdown/代码双模编辑、可视化表格与四色高亮块、一键内嵌钉钉/飞书/蓝湖等在线文档，以及从日志/邮件可视化选择位置插入；测试清单支持分类进度追踪、一键联动日志检索与 Markdown / Xmind 导入导出。
- **14 套浅色/深色主题、外部打开与入门同步**：内置 7 套浅色 + 7 套深色配色（含默认米绿浅色、Dracula、GitHub Dark、Atom One、Tokyo Night 等），免重启实时切换；支持系统双击 / 右键用 LogLens 打开 `.json` / `.md` / `.txt` / `.xmind` 及 `loglens://` 协议呼起；内置入门清单与交互引导，支持一键导入本机 Android Studio Logcat 过滤历史、收藏与标签页，以及 Postman 集合同步。

---

## 界面预览

### 1. 日志工作台与 AI 诊断

![日志工作台（浅色默认主题）](docs/screenshots/LogLens-0.8.56-Windows-preview.png)

- 左侧统一管理项目、当前会话与自定义数量的调试工具入口；顶部集成当前应用快捷操作栏（重启、安装测试包、复制包名、停止/卸载、查看当前 Activity 与诊断包）；日志正文支持自定义埋点/字段着色、URL 跳转与源码堆栈跳转。

![日志工作台（Dracula 深色主题与底部详情）](docs/screenshots/LogLens-0.8.56-Dark-theme.png)

- 支持 14 套浅色与深色主题免重启实时切换，搭配悬浮查找栏与可调高度底部日志详情浮层。

![底部日志详情 JSON 视图](docs/screenshots/LogLens-0.8.56-Detail-json.png)

- 底部日志详情自动识别日志中的 JSON 载荷，提供文本、树形、表格、JSONPath 与折叠视图，支持一键发送到 JSON 编辑器或可视化插入随手笔记。

![AI 日志诊断](docs/screenshots/LogLens-0.8.56-AI-diagnosis.png)

- 点击「AI 解析日志」在详情右侧分栏展示结构化诊断报告（结论摘要、关键字段对照表、原因分析与排查步骤），支持点击字段值直接套用到日志筛选框。

### 2. 网络抓包与接口调试

![网络会话抓包](docs/screenshots/LogLens-0.8.56-Network-capture.png)

- 网络会话默认**最新置顶（时间倒序）**并支持一键切换正序；内置概览、请求正文、响应正文与关联日志视图，点击「编辑并重发」可将完整 URL、参数、请求头与正文一键带入接口工作台。

![接口请求工作台](docs/screenshots/LogLens-0.8.56-api-workbench.png)

- Postman 风格左侧集合树与多标签请求编辑，支持环境变量、鉴权、语法高亮 JSON 编辑器、历史响应对比、cURL 与 Postman 导入。

![代理连接与证书诊断](docs/screenshots/LogLens-0.8.56-Network-connect.png)

- 支持本机或局域网监听、客户端 IP 白名单、HTTPS 调试 CA 导出与手机扫码引导页，右侧实时输出接入与 TLS 握手诊断事件。

![弱网模拟](docs/screenshots/LogLens-0.8.56-Network-throttle.png)

- 内置 2G / 3G / 4G / WiFi 及慢速/高延迟预设，支持自定义上下行带宽、往返延迟与抖动，按域名与客户端 IP 精准生效。

![请求与响应断点](docs/screenshots/LogLens-0.8.56-Tool-breakpoints.png)

- 按完整 URL 范围与客户端 IP 拦截请求或响应，支持修改状态码、头字段与正文后放行、原样放行或拒绝断开。

### 3. JSON 编辑器与对比工作台

![JSON 编辑器](docs/screenshots/LogLens-0.8.56-Json-editor.png)

- 多标签编辑与本地自动持久化恢复，支持文本/树形/表格三视图、右侧可筛选结构大纲、粘贴自动美化、重复键提示及 `key: value` / 转义片段智能解析。

![JSON 对比工作台](docs/screenshots/LogLens-0.8.56-Json-compare.png)

- 双栏语义对比，忽略对象键顺序与空白、按数值比较大整数；支持按键排序对齐、行内红黄绿差异高亮、同步滚动、F7/Shift+F7 逐项跳转与差异明细表。

### 4. Xmind 工具箱与四视图导图

![Xmind 交互式四视图导图](docs/screenshots/LogLens-0.8.56-Xmind-mindmap.png)

- 内嵌无限画布支持**向右逻辑图、左右均衡导图、树状目录、大纲**四种视图实时切换，支持拖拽平移/滚轮缩放、F11 全屏沉浸与独立窗口浏览、优先级/完成态筛选、JSON 节点一键美化与跳转，完整兼容新版 `.xmind` 与旧版 Xmind 8 XML。

![Xmind 26 项批处理工具箱](docs/screenshots/LogLens-0.8.56-Xmind-toolbox.png)

- 纯跨平台内置引擎提供 26 项批处理能力：禅道 Excel、常规 Excel/CSV、反向生成 Xmind、Word (`.docx`)、PPT 大纲 (`.pptx`)、Markdown/OPML、离线交互 HTML、双版本 Diff、测试执行日报、全量图片提取、用例库全文检索及标准 WinZip AES-256 加密解密，支持一键导入测试清单与随手笔记。

### 5. 研发测试效率工作台

![随手笔记](docs/screenshots/LogLens-0.8.56-Rich-notes.png)

- 支持富文本、Markdown/代码高亮与纯净预览三模切换，内置可视化表格、四色高亮块、置顶与日期倒序管理，并支持内嵌钉钉/飞书/蓝湖等在线文档同屏查看。

![测试清单](docs/screenshots/LogLens-0.8.56-Test-checklist.png)

- 按模块分组管理验收项与完成进度，每条检查项可绑定日志查询词一键跳转检索，支持从 Markdown 或 Xmind 脑图一键导入。

![WebView 端内 DevTools 调试](docs/screenshots/LogLens-0.8.56-WebView-devtools.png)

- 自动发现手机上可调试的 App WebView 与 Chrome 标签页，支持端内直接开启完整 DevTools 审查页面、前置/关闭页面及远程输入网址打开。

![内置终端](docs/screenshots/LogLens-0.8.56-Terminal.png)

- 原生多标签与分屏终端，自动注入当前所选设备序列号环境变量，完美支持中文输出与链接点击。

![异常中心](docs/screenshots/LogLens-0.8.56-Lab-exceptions.png)

- 自动聚合日志错误与网络失败/慢请求，支持定位来源、加载混淆映射、AI 异常解析与导出摘要。

![埋点查看与校验](docs/screenshots/LogLens-0.8.56-Lab-analytics.png)

- 支持日志与网络双数据源，自动识别 JSON、平铺 `key=value` 与 `onEvent()` 格式，可视化展示事件链路、属性规则对照与漏报检查。

![WebSocket 调试](docs/screenshots/LogLens-0.8.56-Lab-websocket.png)

- 支持直连或经 LogLens 代理连接 `ws://` / `wss://`，实时查看收发消息帧并格式化预览 JSON 载荷。

### 6. 外观主题与入门引导

![系统设置与 14 套外观主题](docs/screenshots/LogLens-0.8.56-Settings-themes.png)

- 内置 14 套浅色/深色主题卡片预览与一键切换，统一管理工作区目录、日志缓存预算、字体配色、AI 接口及终端/媒体配置。

![入门清单与 Android Studio / Postman 同步](docs/screenshots/LogLens-0.8.56-Onboarding.png)

- 首次启动或覆盖安装后自动呈现入门清单，可一键自动扫描并导入本机 Android Studio Logcat 过滤历史、收藏与标签页会话，同时支持连接 Postman 同步集合。

---

## 下载与安装

全部构建产物发布在 [GitHub Releases (`v0.8.56`)](https://github.com/xucf-Simple/LogLens/releases/tag/v0.8.56)：

### Windows（x64）
- **安装版（推荐）**：[LogLens-0.8.56-Windows-x64-Setup.exe](https://github.com/xucf-Simple/LogLens/releases/download/v0.8.56/LogLens-0.8.56-Windows-x64-Setup.exe)
  - 当前用户免管理员安装，自带 Java (JCEF)、Python 运行时、官方 ADB、R8 与 FFmpeg 工具链。
  - 自动注册 `.json` / `.md` / `.txt` / `.xmind` 系统外部打开与 `loglens://` 协议；覆盖更新时自动通知旧版保存配置并安全退出，保留旧版本备份。
- **便携版**：[LogLens-0.8.56-Windows-x64-Portable.zip](https://github.com/xucf-Simple/LogLens/releases/download/v0.8.56/LogLens-0.8.56-Windows-x64-Portable.zip)
  - 解压后直接运行 `LogLens.exe`。

### macOS（Apple Silicon / ARM64 测试版）
- **应用包**：[LogLens-0.8.56-mac-preview1-macOS-arm64.zip](https://github.com/xucf-Simple/LogLens/releases/download/v0.8.56/LogLens-0.8.56-mac-preview1-macOS-arm64.zip)
  - 适用于 macOS 14 及以上 Apple 芯片机型，解压后将 `LogLens.app` 拖入「应用程序」。
  - 内含 Java (JCEF)、Python、Xmind 跨平台引擎与设备工具，数据默认存放于 `~/Library/Application Support/LogLens`。尚未代码签名或公证，首次运行说明详见 [Mac 安装与限制](docs/MACOS.md)。

### 其他资料
- 校验清单：[LogLens-0.8.56-mac-preview1-macOS-arm64.zip.sha256](https://github.com/xucf-Simple/LogLens/releases/download/v0.8.56/LogLens-0.8.56-mac-preview1-macOS-arm64.zip.sha256) / [MACOS_MANIFEST.json](https://github.com/xucf-Simple/LogLens/releases/download/v0.8.56/LogLens-0.8.56-mac-preview1-MACOS_MANIFEST.json)
- 源码与文档归档：[LogLens-0.8.56-Source.zip](https://github.com/xucf-Simple/LogLens/releases/download/v0.8.56/LogLens-0.8.56-Source.zip)
- Android 端（可选）：项目支持构建 `LogLens-0.3.10-Android.apk`（Android 8.0 / API 26+，支持自身进程或 Shizuku 采集）。

---

## 主要功能说明

### 查询语法与日志导入导出

```text
package:com.example.app level:WARN
tag:Network tag:HTTP
(tag:Network | is:crash) & age:5m
-tag:Choreographer
tag~:"Net\w+"
tag=:Network
message:"连接超时"
name:network is:error
```

- 完整兼容 Android Studio Logcat 查询词法：同字段正向条件隐式 OR，不同字段隐式 AND，支持 `&` / `|` / 括号、精确匹配 `=:`、正则 `~:`、否定 `-` 以及 `is:crash` / `is:stacktrace` / `is:firebase` / `age:` / `package:mine`。
- 支持导出与导入 Studio 结构 UTF-8 JSON、LogLens NDJSON、`long`/`threadtime` 文本、Firebase、bugreport 文本及 ZIP。
- 支持 Proguard / R8 `mapping.txt` 堆栈行号还原、源码目录关联跳转、截图批注编辑（箭头/框选/马赛克/水印/离线 OCR）及固定 30fps H.264 MP4 录屏。
- iPhone / iPad USB 日志接入测试版说明见 [docs/IOS_SUPPORT.md](docs/IOS_SUPPORT.md)；应用快捷工具见 [docs/APPLICATION_TOOLS.md](docs/APPLICATION_TOOLS.md)。

### 网络抓包、弱网与调试工具

- 代理默认仅监听本机 `127.0.0.1`；手机 Wi-Fi 抓包时在「代理连接与证书」选择局域网监听并配置允许的手机 IP，手机浏览器访问 `http://电脑IP:端口/` 即可下载公开调试 CA 并查看配置引导。
- 支持 HTTP/1.1、TLS ALPN HTTP/2、经典 WS/WSS 转发与客户端收发、本地映射、远程映射、请求/响应断点、超时/断连/自定义响应故障场景、接口结果对比及顺序批量回归。
- 详细操作说明见 [网络工具说明](docs/NETWORK_TOOLS.md)、[调试工作台说明](docs/DEBUG_LAB.md) 与 [埋点校验指南](docs/ANALYTICS_GUIDE.md)。

### 外部打开与自定义协议

- Windows 安装版与 macOS `.app` 均支持双击或右键「打开方式」直接用 LogLens 打开 `.json`、`.md`、`.txt`、`.xmind` 等文件并路由到对应工具页（JSON 编辑器 / 随手笔记 / Xmind 工具箱）。
- 支持 `loglens://` 协议唤醒（如 `loglens://json?...`、`loglens://notes?url=...`、`loglens://xmind?path=...`），并可在多显示器热插拔后自动将窗口安全拉回可见屏幕区域。

---

## 本地一键构建

仓库提供 Windows + macOS 双端一键打包脚本，详见 [build_win_mac打包说明.md](build_win_mac打包说明.md)：

```bat
:: 同时构建 Windows（安装版 + 便携版）与 macOS ARM64 应用包，并执行全套回归测试
build_win_mac.bat

:: 仅打包 Windows 并自动静默安装到本机
python -u tools\build_all.py --win-only --install

:: 仅打包 macOS ARM64（需已存在 Windows 便携包产物）
python -u tools\build_all.py --mac-only
```

构建前如需拉取第三方运行时与工具链，可按需运行 `tools/fetch_dependencies.py`、`tools/fetch_jcef.py`、`tools/fetch_qr.py`、`tools/fetch_recording_tools.py`、`tools/fetch_capture_tools.py` 与 `tools/fetch_macos.py`。支持通过环境变量 `LOGLENS_JDK`、`LOGLENS_R8`、`LOGLENS_ADB`、`LOGLENS_PYTHON` 覆盖默认路径。

---

## 验证与许可说明

- 每次打包均自动执行全量回归验证：包含核心词法与协议断言、桌面日志/分屏/滚动/内存压力测试、网络代理/HTTP2/WebSocket/断点/弱网集成与 UI 断言、JSON 编辑器与对比测试、随手笔记与测试清单测试、WebView 审查器测试、Xmind 引擎与 26 项功能单元测试、14 主题与引导同步测试、多显示器窗口保护测试及 macOS 产物完整性与主机回归测试。
- 客户端完全独立实现，不包含任何反编译源码或第三方受限图标。第三方组件与开源许可见 [THIRD_PARTY.md](THIRD_PARTY.md)，单次构建清单与哈希见 `dist/BUILD_MANIFEST.json`。
