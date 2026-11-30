# Android Studio Logcat：查询、显示与操作语义

分析对象：本机 `D:\AndroidStudio`，版本 `AI-261.26222.65.2614.16204760`；发行包 `plugins\android\lib\android.jar`，SHA-256 `d90db820776a070f3e31f59cd543af6051923a5e9b77522766341353e5190209`。REA retained Evidence：`ev_ab259117925e31d4de70bee2e3cf7c194f2449efb4a5ee4851bcbeca6e55cec2`，完整导出见本目录 `rea-evidence.json`。

主体证据是发行 class 的静态分析，不是 Android Studio 运行演示。另外对发行 `LogcatFilterLexer` 做了隔离方法调用，只传入固定的合成查询字符串、输出 token；没有启动 IDE、连设备或读取用户日志。探针和输出见 `work/LogcatLexerProbe.java`、`work/lexer-probe.txt`、`work/lexer-keys-probe.txt`。下面的源码行号均指本目录 `decompiled/fernflower/com/android/tools/idea/logcat/` 下 Fernflower 反编译结果，不是上游原始 Kotlin 文件。反编译失败的协程事件处理，以本目录 `work/mainpanel-service-events.javap.txt` 的原始 class 字节码补证。

## 查询语言

| 入口 | 静态确认的语义 | 证据文件与行号 |
|---|---|---|
| `tag:`、`package:`、`process:`、`message:`、`line:` | 对对应字段做包含匹配；不要求全值相同；`line` 是重建的完整日志行，包含时间、PID/TID、tag、包名、等级及正文 | `filters/LogcatFilterParserKt.java:96`；`filters/StringFilter.java:56`；`filters/LogcatMessageWrapper.java:57` |
| `tag~:` 等 | 正则 `containsMatchIn`，不是完整字符串匹配；完整匹配需用户显式 `^...$`；全局 match-case 控制 `IGNORE_CASE` | `filters/LogcatFilterParserKt.java:90`；`filters/RegexFilter.java:43`、`:77` |
| `tag=:` 等 | 对字段做相等匹配；同样支持 match-case | `filters/LogcatFilterParserKt.java:93`；`filters/ExactStringFilter.java:55` |
| `-tag:`、`-tag~:`、`-tag=:` 等 | 对字符串/正则/相等结果取反；否定前缀作用在字段 term 上，不是任意 AST 的通用 NOT 运算 | `filters/LogcatFilterParserKt.java:86`、`:138`；各 `Negated*Filter.java` 的 `matches` |
| 裸文本 | `IMPLICIT_LINE`，不是仅匹配 message；多个裸词默认逐项 AND，不自动拼接成短语；引号可以将短语作为一个值 | `filters/LogcatFilterParser.java:97`、`:347`、`:371`、`:505`；`filters/parser/PsiExtensionsKt.java:26` |
| `level:warn` 等 | 等级下限，即该等级及更严重等级；等级值解析时转小写 | `filters/LevelFilter.java:54`；`filters/LogcatFilterParserKt.java:178` |
| `age:5m` 等 | `now - timestamp <= duration`；支持十进制整数后缀 `s/m/h/d`；不是绝对日期区间；过滤重放时重新计算 | `filters/AgeFilter.java:49`、`:105`；`filters/LogcatFilterParserKt.java:205`、`:321` |
| `package:mine` | 只有 Android 项目且普通正向包含 term 时才变成项目应用包名过滤；独立客户端应自己定义“我的应用”的列表来源 | `filters/LogcatFilterParserKt.java:138` |
| `name:` | 命名查询的元信息，不过滤掉日志；可用于历史保存分类 | `filters/NameFilter.java`；`filters/AndroidLogcatFilterHistory.java:127`、`:161` |
| `is:` | 受 `LOGCAT_IS_FILTER` feature flag 控制；存在 crash、stacktrace、firebase，以及精确等级变体；不能仅凭存在 class 声称该安装设置一定启用 | `filters/LogcatFilterParserKt.java:160`、`:303` |

### 布尔组合规则

1. 明确的 `&` / `|` 对应 AND / OR，支持括号。生成的 parser 给 AND 更高优先级：`a | b & c` 为 `a | (b & c)`，见 `filters/parser/LogcatFilterParser.java:70`。
2. 顶层空白分开的正向同字段 term 默认 OR，不同字段组 AND。例如 `tag:Network tag:HTTP package:com.demo level:warn` 等价于 `(tag contains Network OR tag contains HTTP) AND package contains com.demo AND level >= WARN`。`LogcatMainPanel.java:329` 使用默认配置，`filters/LogcatFilterParser.java:99` 默认 `CombineWith.OR`，`:359`、`:387` 实现分组。
3. 这个隐式 OR 不是对所有 term 通用。裸词、否定 term、项目包名 filter、复合 AST 没有按字段 OR 分组，使用独立 index，因而在顶层形成 AND；`filters/LogcatFilterParserKt.java:253`。例如 `-tag:A -tag:B` 表示同时排除两种 tag。
4. 同字段正则、相等及普通包含正向 term 可属于同一 OR 组；`level`、精确等级也同组。显式括号 AST 的内部则按 `&` / `|` 计算，不套用顶层隐式同键 OR。
5. 查询错误不是直接零结果。`parse()` 捕获 `LogcatFilterParseException` 后把整串当作普通 `IMPLICIT_LINE` 文本；`isValid()` 返回 false，供错误标注使用。非法正则、未知键、无效年龄、无效等级走这个异常路径。见 `filters/LogcatFilterParser.java:115`、`:128`、`:215`。
6. 单/双引号值去掉外围引号并处理对应转义；非引用值处理转义字符；`filters/parser/PsiExtensionsKt.java:26`。

隔离 lexer 探针已确认：单个 `&`、`|` 分别产生 AND、OR token；`AND` / `OR`、小写 `and` / `or`、`&&` / `||` 都产生普通 VALUE，不能当布尔运算符。字符串字段的 `-` / `~` / `=` 变体已产生对应 key token；`-level:warn` 和 `level=:error` 却产生普通 VALUE，不能用来否定等级或精确等级；精确等级走受 flag 控制的 `is:error`。探针未运行完整 IntelliJ PSI parser；AST 优先级和组合语义由反编译方法体确认。

## Pause、Clear、重放与缓存

**Pause 在这个发行版本停止本面板的采集 Job，不是继续接收所有日志但只冻结屏幕。** `pauseLogcat()` 发送 PauseLogcat 事件并显示 paused banner（`LogcatMainPanel.java:1329`）。反编译器未能恢复事件消费协程，字节码 `LogcatMainPanel$8.invokeSuspend` 在每次事件开始先取消已有 `logcatServiceJob`（bytecode offset 276–287；保存文件第 177 行），Pause 分支把 paused 设置为 true，并让新 Job 为空（offset 586–618；保存文件第 330 行起）。`resumeLogcat()` 调 `restartLogcat()`（`:1368`），后者重新发送 StartLogcat（`:1557`）；Start 分支创建新采集 Job 并置 paused=false（字节码 offset 299–547）。Android 设备 logd 的环形缓存独立继续运作；恢复后具体能找回多少取决于服务启动参数和设备缓存，不把 UI pause 等同于日志无损录像。

**Clear 同时涉及设备缓存与本地视图。** `clearMessageView()` 对已连接设备调用 `logcatService.clearLogcat(serial)`，SDK=26 特例跳过设备 clear 并加入系统说明；超时加入警告。无论这些分支，本地 MessageBacklog 被替换、文档清空、系统说明被重新处理。见 `LogcatMainPanel.java:1420`–`:1549`。没有连接设备的文件视图则只清本地。构建自己客户端时，应把“清本地视图”和“清设备 logd”区分为明白的用户操作，这是一项设计建议，不是此版本的现成两个按钮。

**过滤改变不会重新采集设备。** `processMessages` 先把全量批次加入 MessageBacklog，再交给 MessageProcessor（`:960`）。`applyFilter()` 改处理器 filter 后 `reloadMessages()`；后者清文档，再用 backlog 原始记录重放（`:1126`、`:1152`）。格式和 soft-wrap 改动也走重放（`:1377`）。因此被过滤隐藏的记录只要尚未被本地缓存淘汰，就可改查询后恢复。

**缓存有上限而非永久历史。** `messages/MessageBacklog.java:53` 用正文 `String.length()` 累加而非 UTF-8 byte count，也不统计完整 Java 对象内存；超过上限删除最旧记录，超大批次只保留能容纳的尾段。`:106` 动态缩小上限继续淘汰；`:121` clear 复位。`getMessages()` 反编译失败，未在本报告声称其返回原表还是拷贝。`LogcatMainPanel.java:1388` 不可见模式还会换新 backlog、清最近 tag/package/process 建议数据、清文档；不能假设隐藏标签仍一直保留自己的无限日志。

## 日志显示与操作

| 功能 | 此发行版本静态行为 |
|---|---|
| Standard 预设 | 日期+时间、PID/TID、tag（23字符）、应用列（35字符）、等级、正文；process name 默认隐藏。应用显示优先包名，空包名时回退 process name；查询 package 始终匹配 ApplicationId。见 `messages/AndroidLogcatFormattingOptions.java:109`、`message/LogcatHeader.java:102` |
| Compact 预设 | 只保留时间、等级、正文；PID/TID、tag、应用列、process name 默认隐藏。见同文件 `:110` |
| 自定义格式 | 可开关日期、时间、PID/TID、tag、包名、process name、等级，调整宽度、tag 着色、重复字段隐藏。原始字段依然保留，不因隐藏列失去过滤能力。`messages/LogcatFormatDialog.java:142`–`:161`、`:249` |
| 多行 | formatter 在第一行写完整 header，多行正文根据 soft-wrap/formatter 缩进处理；等级和正文颜色由 LogcatColors 提供。`messages/MessageFormatter.java:76` |
| 自动跟随末尾 | append 前通过光标是否在末尾和 ignoreCaretAtBottom 判断是否跟随；用户滚轮/滚动条动作可抑制跟随，工具栏动作滚至结尾。`LogcatMainPanel.java:930`、`:1057`、`:1690`；`actions/LogcatScrollToTheEndToolbarAction.java:48` |
| 多标签及拆分 | LogcatToolWindowFactory 继承 SplittingTabsToolWindowFactory，每个 child 创建独立 LogcatMainPanel，配置含设备、查询、格式；提供 splitter actions。`LogcatToolWindowFactory.java:65`、`:221`、`:253`；`LogcatMainPanel.java:1289`。这里确认构造关系，未运行拖拽/并行设备行为 |
| 查询历史 | favorites、named、nonFavorites 与 MRU 持久化；命名由 name term 识别。`filters/AndroidLogcatFilterHistory.java:32`、`:127` |
| 栈与链接 | EditorHyperlinkDetector 和 FoldingDetector 在追加文本后扫描新行；存在 URL/源码/SDK重定向及异常折叠支持。`LogcatMainPanel.java:1064`–`:1078`；`hyperlinks/`、`folding/` 方法体。独立日志客户端无需复刻 IDE 工程导航依赖 |
| 忽略源 | MasterFilter 还排除设置里的 ignored tags / ignored apps；受 flag 控制忽略 `studio.` tag；SYSTEM_HEADER 的系统说明绕过用户查询。`filters/LogcatMasterFilter.java:67`、`:111` |

## 导入与导出

1. 工具栏的 Import/Save 受 `LOGCAT_EXPORT_IMPORT_ENABLED` flag 控制，`LogcatMainPanel.java:1278`。class 存在并不等于任何安装配置都一定显示按钮。Save 还要求已选设备且 backlog 非空；`actions/SaveLogcatAction.java:72`。
2. Save 导出 **backlog 原始列表**，不是当前过滤后的可见文本；同时带上当前 filter、设备信息、项目 application IDs。`actions/SaveLogcatAction.java:120`、`:145`。这对日志分享非常关键：页面只显示错误日志时，存档仍可能包括缓存内其他等级日志。
3. 输出为 UTF-8 JSON，结构 `LogcatFileData(metadata, logcatMessages)`，经 Gson 写入；`files/LogcatFileIo.java:62`–`:85`。metadata 含 device/filter/projectApplicationIds，`files/LogcatFileData.java:44`。UI 遵守 JSON 文件保存路径，未据这里推断其他纯文本导出菜单。
4. Import 按内容/扩展识别 JSON、threadtime、bugreport 文本、bugreport ZIP、Firebase 文本；ZIP 分支由 `.zip` 检测，其余看前10行里的首个非 `--------- beginning of ` 行。`files/LogcatFileIo.java:94`–`:148`。未知内容抛 Invalid Logcat file；不是“任意文本打开即结构化”。
5. 导入项成为 device selector 的 FileItem；选文件先发送 StopLogcat，再读文件；`LogcatMainPanel.java:534`–`:634`，`openLogcatFile()` `:1301`。保存元数据的 filter 可用于恢复文件查看查询；对无 metadata 的文本导入不声称拥有 Android 包名完整映射。

## 可用于独立客户端的最小合同（设计推导）

共用原始记录模型、过滤 AST、格式化和导入导出，不复制 JetBrains Editor/Swing/IDE 工程依赖。原始模型应至少存时间、等级、PID/TID、tag、package/process（可为空）、正文与特殊系统消息标志。缓存与过滤显示分层；实现可滚动的大列表、暂停状态、自动跟随、清视图、查询历史、多会话及 JSON/文本导入导出。手机与桌面获取全设备日志的权限/连接能力由采集层决定，不应靠 UI 仿照 Android Studio 宣称手机普通 App 获得 IDE 级全局 Logcat 权限。

未解决的边界：尚未打开 Android Studio 实测快捷键、split/tab 手势、feature flag 实际值；全部 class 之外的 IDE Editor 默认行为不在本次覆盖内；完整采集协议/断连重试属于另一个并行问题。本报告没有改动台球项目，也没有实现或发布日志客户端。

