# iPhone / iPad 日志接入

本版在 Windows LogLens 中接入 USB iOS 设备。设备发现与系统版本识别使用随包 go-ios 1.3.2；优先读取 os_trace_relay 结构化日志，服务不可用时尝试传统 syslog 通道。采用能力检测，不按某个固定 iOS 版本放行或拒绝。

## 在哪里查看、怎么切换

左侧“设备”下分 Android 和 iPhone / iPad。点击设备会创建或切换到它自己的会话；右上的设备下拉框使用同一切换逻辑。旧会话的缓存、筛选和阅读位置保留。会话支持独立筛选、暂停、历史阅读、速度、最近 100/200/500 行及导出。

iOS 会话中显示时间、等级、进程和 Tag；结构化日志的 Tag 由子系统与分类组成。右侧完整详情单独显示子系统和分类。采集服务没有返回 Bundle ID 时显示未提供，不将子系统或进程名冒充 Bundle ID。Apple 标记的 `<private>` 保持原样。

筛选示例：

```
platform:iOS
process:MyApp
subsystem:com.example category:Analytics
message:event= level:INFO
```

日志镜 JSON 导出保留 iOS 子系统、分类、时间精度和完整正文，再次导入仍可查看。清空按钮只清空本地视图。Android 专属的设备截图、录屏和 JDWP 操作在 iOS 上禁用。

## 连接条件

1. Windows 安装 Apple Devices（苹果设备）及其驱动，设备服务正常运行。
2. 使用支持数据的 USB 线连接 iPhone / iPad。
3. 解锁设备，在手机上选择“信任此电脑”。

本版不自动安装驱动，不更改开发者模式，不安装描述文件，不配置 VPN 或隧道。首次实时连接验证需要 USB；没有数据线时可先使用 Android 和已有导入功能。

连接说明可从左侧“连接 iPhone / iPad”或顶部工具菜单进入。未发现设备、服务未启动、设备未授权和日志服务不支持会给出不同提示。

## 已验证与尚未验证

已用受控工具进程验证：设备发现和不同系统版本元数据、结构化日志/传统日志回退、Unicode 和多行内容、时间精度与等级、进程/子系统/分类筛选、完整导入导出、平台切换保留缓存、暂停/恢复去重、取消旧连接和本地清空。受控数据中的版本号仅测试元数据处理，不代表对应系统已实测通过。

尚无 iPhone 实机测试：所有 iOS / iPadOS 版本的实时连接和兼容性均待验证。需要后续按实际设备记录版本、机型、通道、授权和断线重连结果；不承诺“全部 iOS 版本都支持”。

埋点必须由 App 实际写入可读取日志；仅上传至统计服务器的事件无法从设备日志直接取得。Mac Console 的 `.logarchive` 二进制包、Instruments signpost 时间线和系统完整历史库不属于本版支持范围。

上游源码：https://github.com/danielpaulus/go-ios/tree/v1.3.2
苹果日志说明：https://developer.apple.com/documentation/os/viewing-log-messages
