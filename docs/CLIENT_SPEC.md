# 自有日志客户端：Windows + Android 实现规格

这是基于专项逆向的实现设计，不是已完成的客户端。原版静态观察见 CAPTURE_PIPELINE.md、FILTER_UI_ANALYSIS.md，手机权限边界见 ANDROID_FEASIBILITY.md。

## 产品范围

只做日志查看，不加入编辑器、构建、布局设计或 IDE 工程系统。两端共享记录模型、过滤引擎和文件格式，连接层分别实现。

| 功能 | Windows | Android |
|---|---|---|
| 实时读取 | USB / 无线 ADB | 自身 UID；用户授权后的无线 ADB / shell 采集路径 |
| 应用跟踪 | 包名 + 进程监视，处理重启/多进程 | 根据已授权采集源补齐，未知包名保留空值 |
| 查询 | tag/message/package/process/level/age，正则与布尔表达式 | 同一语义，另有快捷筛选 chips |
| 显示 | 虚拟列表、多会话、详细/紧凑格式 | 紧凑列表、点击详情、多行展开、长按复制 |
| 定位 | 崩溃/堆栈筛选、上一项/下一项、自动跟随 | 同一查询和定位 |
| 保存 | 缓存/轮转文件、文本与结构化导入导出 | 同一结构化格式，打开/保存/分享文件 |

手机端不能承诺安装即读其他 App 日志。普通模式只读自己 UID；跨 App 模式要求用户授权的采集路径。离线日志查看不依赖这些权限。可选桌面采集代理模式属于自有产品扩展，不是原 IDE 已观察到的手机功能。

## 共用核心

`LogSource` 提供 connect、records 异步流、stop、clearDeviceBuffer；`ProcessResolver` 提供 PID/包名解析和启动/结束监视；`LogStore` 提供有界缓存、查询和导出。

建议记录：`{ id, sessionId, deviceId, timestamp, level, pid, tid, packageName?, processName?, tag, message, buffer?, kind, raw }`。

header/正文相关字段来自原版观察；id/sessionId/deviceId/buffer/kind/raw 是自有设计。对未知包名保持 null，不把 pid-N 当真实包名。连接代次用于拒绝切设备/断线后的旧回调；历史记录不应被 PID 重用归给新进程。

## 首版采集

Windows 可通过官方 Platform Tools 的 adb.exe 实现首版，使用参数列表调用，不将用户搜索串拼成 shell 命令。现代文本路径可从 `adb -s SERIAL shell logcat -v long -v epoch -T N` 开始，N 至少 1，需先检查设备和命令能力。原版实际调用 AdbLib shell API，未证明它逐条启动 adb.exe。

先实现 long 文本解析，处理 UTF-8 半字符、头/换行跨块、多行堆栈、系统分隔行和尾消息提交；再实现 Protobuf 并进行实际设备测试。不要用固定 --pid 作为持续跟踪 App 的唯一方案；查询尽量在客户端缓存层执行，不因每次输入搜索而重启采集。

Android 分别提供自身 UID 日志源和已授权 shell 日志源，显示来源与覆盖范围。无线自连接需用户开启无线调试/配对，后台常驻与 OEM 兼容性需要实测。仅通过 READ_LOGS 开发权限后的普通 App 后台请求并不可靠，尤其 Android 13+。

## 查询与控件语义

先支持 `tag:`、`message:`、`package:`、`process:`、`level:`、`age:`，再加入正则、负条件、`&` / `|` 和括号。原版不把 AND/OR 或 &&/|| 当作布尔运算符。按 FILTER_UI_ANALYSIS.md 的实际隐式组合规则编写兼容测试。`package:mine` 在原版依赖 IDE 工程，独立客户端应明确映射为用户选定的应用集合，或改名 package:selected。

| 控件 | 自有产品设计 |
|---|---|
| 暂停显示 | 采集/缓存继续，冻结列表并显示新增数 |
| 停止采集 | 取消源任务，恢复是否带历史由选项决定 |
| 清当前视图 | 仅清客户端基线，不调用 logcat -c |
| 清设备缓存 | 独立入口，确实调用设备清空命令 |
| 自动跟随 | 向上浏览时解除，提供返回最新按钮 |
| 重连 | 保留查询/设备/格式，标明新连接会话 |

将暂停显示与停止采集拆开是自有设计。本机 Studio 版本的 Pause 会取消采集任务，不能拿它证明暂停时继续采集。清设备缓存会影响其他工具，不能与清当前视图混淆。

## 保存与验收

自有 NDJSON 使用带 format/version 的首行与逐条记录；对导出区分全部缓存/当前过滤/选中记录。不使用不受约束的通用对象反序列化。Studio 自身导出格式见 FILTER_UI_ANALYSIS.md，首版不自动承诺全版本兼容。

验收覆盖：USB/无线连接、未授权/离线恢复、App 重启/多进程/PID 重用、跨块中文/头/堆栈、最后一条提交、暂停/停止差异、清视图不清设备、错误正则、缓存上限、文件轮转、导出再导入、手机前后台切换。性能上限需真机测量，本次未做压力测试。

实施顺序：共用模型/解析 → Windows 采集和 UI → Android 离线/自身日志 → Android 授权采集 → Protobuf 与吞吐优化。无需整个 IDE 框架即可独立做日志产品。
