# Android Studio Logcat：采集链路专项逆向

分析日期：2026-10-13。仅分析 Logcat，不分析编辑器、Gradle、布局设计或其他 IDE 功能。

## 分析对象与证据

- 本机安装：`D:\AndroidStudio`。
- product-info.json / build.txt：`AI-261.26222.65.2614.16204760`，数据目录 `AndroidStudio2026.1.4`。
- 主要发行包：`plugins/android/lib/android.jar`，68,703,405 字节，SHA256 `d90db820776a070f3e31f59cd543af6051923a5e9b77522766341353e5190209`。
- REA 包检查：`ev_ab259117925e31d4de70bee2e3cf7c194f2449efb4a5ee4851bcbeca6e55cec2`；包清单：`ev_bdd06e902edd3240be5b416985b40de89dc1520feaed6f823ec71a3b2346674a`。完整记录在 `rea-evidence.json`。REA 的大响应超出传输预算，但结果完整保留后成功导出，未重复分析。
- 从上述 JAR 仅提取 `com/android/tools/idea/logcat/` 下 476 个非目录条目；`class-inventory.json` 逐项保存原成员名、大小和 SHA256，子集位于 `work/logcat-classes.jar`。
- 使用安装自带 Fernflower 与 Maven Central 的 CFR 0.152 静态反编译，分别在 `decompiled/fernflower`、`decompiled/cfr`。CFR JAR SHA256：`f686e8f3ded377d7bc87d216a90e9e9512df4156e75b06c655a16648ae8765b2`。
- 关键失败方法以 JBR 自带 `javap -p -c -constants` 补证。`work/LogcatServiceImpl.bytecode.txt`、`work/readLogcatText.bytecode.txt` 是字节码输出，而不是猜测出的源代码。

这里的“确认”表示发行物静态代码/字节码中可见；本次未运行 Android Studio Logcat UI，也未读取用户手机日志。反编译结果不保证可编译、与原 Kotlin 源码相同或协程控制流全部恢复。

## 1. 核心结构

```mermaid
flowchart LR
  D[设备选择：serialNumber] --> A[AdbLibService / AdbDeviceServices]
  A --> S[设备 shell 的 logcat]
  S --> T[long 文本解析与多行组装]
  S --> P[Protobuf 分帧解析]
  N[ProcessNameMonitor] --> T
  N --> P
  T --> M[LogcatMessage + LogcatHeader]
  P --> M
  M --> B[消息缓存]
  B --> F[查询过滤]
  F --> V[格式化与界面显示]
```

`LogcatServiceImpl` 构造器取得项目 `AdbLibService` 的 session/deviceServices，以及 `ProcessNameMonitor`。接口 `LogcatService.readLogcat(serialNumber, sdk, duration, maxHistoryEntries)` 返回 `Flow<List<LogcatMessage>>`。这证明采集是 ADB 服务上的持续数据流；它不是靠截图、IDE 内部日志文件或某个游戏 SDK 读取其他 App 日志。

位置：`work/LogcatServiceImpl.bytecode.txt:9`、`:61`；`decompiled/fernflower/com/android/tools/idea/logcat/service/LogcatService.java:37`。

## 2. 读取命令与兼容分支

| 条件 | 发行物中的行为 | 证据位置 |
|---|---|---|
| API >= 36，且 LOGCAT_PROTOBUF_ENABLED 开启 | 使用 Protobuf 采集分支 | `work/LogcatServiceImpl.bytecode.txt:61` |
| 其他情况 | 使用文本采集分支 | 同上 |
| 文本，API >= 24 | `logcat -v long -v epoch` | `work/readLogcatText.bytecode.txt:107`；`service/LogcatServiceImplKt.java:17` |
| 文本，较早版本 | `logcat -v long`，标准月日时间头 | 同上 |
| Protobuf | `logcat --proto` | `decompiled/cfr/.../service/LogcatServiceImpl.java:248` |
| API >= 21，指定有限历史条数且 duration 非零 | 追加 `-T N`，N 至少 1 | `work/readLogcatText.bytecode.txt:121` |
| 文本 API >= 21 或 Protobuf，指定有限历史条数且 duration 为零 | 追加 `-t N`，仅转储 | 同上；Protobuf 分支也有此判断 |
| duration 为零，未限制历史条数 | 追加 `-d`，读完退出 | `work/readLogcatText.bytecode.txt:145` |
| 清设备缓冲区 | `logcat -c`，shell 超时 2 秒 | `work/LogcatServiceImpl.bytecode.txt:143` |

源码中的 API 21 以下有限历史分支还执行 `date +%s`，传入 cutoffTimeSeconds；不能把它描述为现代设备统一使用的 `-T` 行为。首版自己实现可以把最低支持版本设定在现代 Android，并通过设备 `logcat --help` 检查选项支持；这属于实现建议，未在本次真机验证。

Studio 在这里调用 AdbLib 的设备 shell API，未必逐条启动系统 `adb.exe`。自己的 Windows 首版可以通过官方 Platform Tools 的 `adb -s SERIAL shell ...` 实现等价采集，但这不是发行物中的进程启动方式。

## 3. 消息数据模型

`LogcatMessage = { header, message }`。

`LogcatHeader` 保存：`logLevel`、`pid`、`tid`、`applicationId`、`processName`、`tag`、`timestamp: Instant`。消息正文可以包含多行。`LogLevel` 区分 VERBOSE、DEBUG、INFO、WARN、ERROR、ASSERT。

位置：`decompiled/fernflower/.../message/LogcatHeader.java:27`、`LogcatMessage.java:20`。类路径的 `...` 均表示 `com/android/tools/idea/logcat`。

文本 logcat 头里没有可靠包名字段，因此 `LogcatHeaderParser.parseHeader` 按设备序列号与 PID 查询 `ProcessNameMonitor`。查不到时，进程名使用 `pid-N`，applicationId 回退到进程名；PID 0 特殊显示为 kernel。Protobuf 路径优先使用记录自身的非空 processName，再用监视器回退，包名仍使用监视器补齐。

位置：`message/LogcatHeaderParser.java:64`；`service/LogcatProtoShellCollector.java:160`。

对自己的客户端，这意味着“按应用过滤”不能简化成永久绑定某个 PID：进程重启、同包多进程以及 PID 再利用都必须处理。上述映射和回退是观察；建议另外给记录保存 deviceId、sessionId、连接代次和包名解析可信度，以免将历史记录误归给新进程。

## 4. 文本流不能按每个网络块/每行直接当成一条日志

`LogcatMessageAssembler` 保存上一条未完成的 header 与正文行列表。新头到达时提交之前的多行正文；没有头的行继续追加。`--------- beginning of ...` 被单独作为系统消息；去掉 CR，并保留消息换行。组装器还调用 StackTraceExpander。

位置：`service/LogcatMessageAssembler.java:210`、`LogcatMessageAssemblerKt.java:20`。

构造器默认最后一条延迟为 100ms。没有后续头时，延迟协程尝试原子取走待提交记录再发出，避免最后一条消息无限等待；新数据到达和延迟任务竞争通过原子状态控制。位置：`work/LogcatServiceImpl.bytecode.txt:36`；`service/LogcatMessageAssembler.java:141`、`:201`。

自己的采集层还应处理 UTF-8 字符和换行跨读取块的情况。100ms 是观察到的尾消息提交延迟，不能把它误写成整个 UI 每 100ms 刷新的性能指标。

## 5. Protobuf 流也有分帧与残留处理

`LogcatProtoShellCollector` 按 LITTLE_ENDIAN 设置输入缓冲区，读取 8 字节长度，再对指定长度的 payload 调用 LogcatEntryProto.parseFrom。长度头或正文不完整时保存 leftoverBytes，下一块继续拼接；首次读取还处理可出现的 beginning-of 文本前缀。

位置：`service/LogcatProtoShellCollector.java:48`、`:94`、`:136`；`LogcatProtoShellCollectorKt.java:30`。时间字段用 seconds+nanos 转为 Instant。

这里只确认此发行版本的解析方式，未在 API 36 真机验证 `--proto` 输出或混合前缀边界。自己实现需限制长度、避免整数溢出与恶意/损坏导入数据导致大内存分配；不能照搬未经验证的裸长度分配。

## 6. 缓存不是无限日志列表

`MessageBacklog` 用 ArrayDeque 保存消息，容量按 message 正文的字符长度累计，超限从头删除；大批新增记录会仅保留批次尾部。它不是按日志条数或 UTF-8 文件字节数计量。`LogcatMainPanel` 同时为 DocumentAppender 和 MessageBacklog 设置 bufferSize。AndroidLogcatSettings 构造器默认值为 1048576，不能因此把实际 JVM 内存占用写成 1MiB。

位置：`messages/MessageBacklog.java:62`、`:115`；`LogcatMainPanel.java:1120`。

自己客户端建议将采集、内存环形缓存、可选文件落盘和可见列表分开：内存达到上限时明确标记丢弃数量，不要把“只显示当前筛选结果”当成没有收到其他记录。手机端尤其需要控制内存与磁盘大小。

## 7. 范围与未验证项

- 文本协程 invokeSuspend 在 Fernflower/CFR 中存在失败；命令和分支直接从 javap 指令核对。未宣称已经恢复全部协程异常路径。
- UI、过滤、导入导出、暂停/恢复/清空语义单独见 FILTER_UI_ANALYSIS.md。
- Android 端读日志权限与 ADB 配对路径见 ANDROID_FEASIBILITY.md。
- 未进行 IDE UI 实测、真实日志流压力测试、真实 Android 设备权限/配对测试或 Protobuf 兼容性测试。
- 不涉及 Android Studio 其他功能。反编译代码用于研究；自己的客户端应独立实现数据模型、采集与 UI，而非依赖整个 IDE 插件运行。
