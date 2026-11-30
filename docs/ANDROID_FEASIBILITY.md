# Android / Windows 日志客户端：Android 端读取能力核查

核查日期：2026-10-13。范围仅限日志采集权限、ADB 连接和两端客户端的可行性；没有实现客户端，没有修改 `D:\arc-billiards`。本文件的 A1–A10 是本报告来源编号，不是 REA 二进制 Evidence ID。

**结论：Windows 端可通过用户授权的 USB / 无线 ADB 做独立 Logcat 客户端；Android 端也能做，但安装后的普通 App 默认只能读取自己 UID 的日志。若要查看手机上其他 App 和更广的系统日志，必须采用用户开启并授权的 ADB 采集、ADB 启动的采集代理、明确授权的特权方案，或目标 App 主动提供日志。不能承诺“装好 APK 就能读全机日志”。**

## 1. 已观察到的权限边界

这里的“观察”指核对官方文档及 AOSP 源码，不表示已在用户手机执行测试。

| 能力 | 普通 Android App 默认 | Windows ADB 客户端 | Android ADB / shell 采集代理 |
|---|---|---|---|
| 日志客户端自身的 Logcat 日志 | 可以，通常限同 UID | 可以 | 可以 |
| 另一个普通 App 写入 Logcat 的日志 | 不可以因选择包名而获得权限 | 连接授权后，可读取 shell 有权访问的日志，再按 UID / PID / 包名筛选 | 建立授权连接或启动 shell 代理后，可读取同类日志 |
| 更广的系统日志缓冲区 | 默认不可以 | 通常可以读常见缓冲区；设备和缓冲区权限仍有限制 | 同 shell 能力，不能称为 root 或完整系统权限 |
| 其他 App 私有文件中的日志 | 默认不可以 | ADB Logcat 不会自动读取这些文件 | 同样不会自动读取 |
| 已被覆盖、未写出、生产构建移除的日志 | 无法恢复 | 无法恢复 | 无法恢复 |
| 用户选取导入的日志文件 | 可以展示，属于文件导入 | 可以展示 | 可以展示 |

**“自身日志”是日志查看器自己的 UID，不是用户在下拉框里选中的任意 App。** AOSP `SerializedLogBuffer::FlushTo` 明确跳过普通读取者 UID 不匹配的记录；`LogReader` 的注释也说明，没有 log 凭据的客户端只能访问自己的日志。Google 用户帮助确认，App 默认可读取它自己创建的日志。[A1：官方日志管理说明](https://support.google.com/android/answer/12986432?hl=en)、[A2：SerializedLogBuffer.cpp](https://android.googlesource.com/platform/system/logging/+/refs/heads/main/logd/SerializedLogBuffer.cpp)、[A3：LogReader.cpp](https://android.googlesource.com/platform/system/logging/+/refs/heads/main/logd/LogReader.cpp)

## 2. READ_LOGS 不能当普通运行时权限处理

官方 API 文档将 `READ_LOGS` 标为不供普通第三方 App 使用。AOSP Manifest 的保护级别为 `signature|privileged|development`，不是 `dangerous`；因此只写 `<uses-permission>` 或调用普通运行时申请接口，不会取得跨 App 日志权限。官方安全文档将 Android 4.1 / API 16 作为普通第三方日志访问限制的分界。[A4：READ_LOGS API](https://developer.android.com/reference/android/Manifest.permission#READ_LOGS)、[A5：AOSP 权限声明](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/res/AndroidManifest.xml)、[A6：Log Info Disclosure](https://developer.android.com/privacy-and-security/risks/log-info-disclosure)

但不能把上述描述简化为“非 root 一律不能授予”。`development` 是开发工具可管理的权限类型：AOSP 权限服务允许这类权限经授予路径修改，同时校验调用者具备 `GRANT_RUNTIME_PERMISSIONS`；系统 shell 声明了该权限。申请方仍需在 Manifest 中声明 `READ_LOGS`，用户需先开启并授权 ADB，OEM / 管理策略可能额外限制。[A7：PermissionService.kt](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/permission/java/com/android/server/permission/access/permission/PermissionService.kt)、[A8：Shell Manifest](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/Shell/AndroidManifest.xml)

因此，下面是**可验证的开发授权候选路径**，不是普通 App 可以自授的权限，也不是本次已替用户执行的操作：

```text
adb shell pm grant <日志客户端包名> android.permission.READ_LOGS
```

AOSP 的 `platform.xml` 将 `READ_LOGS` 映射到 `log` 组；`LogPermissions` 根据 UID / GID / supplementary groups 判断读取凭据，并明确将 `adb logcat` 列作典型调用者。授予后的进程权限应重新检查，必要时重启 App 进程；Android 13+ 还必须处理下述系统同意机制。[A9：platform.xml](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/data/etc/platform.xml)、[A10：LogPermissions.cpp](https://android.googlesource.com/platform/system/logging/+/refs/heads/main/logd/LogPermissions.cpp)

## 3. Android 13 起还有一次性日志访问同意

Google 文档明确描述 Android 13 的一次性全设备日志访问确认。**这个弹窗不是让任何未获 READ_LOGS 的 App 直接升级为全日志读取者**：AOSP `LogReader` 先判断 log 凭据，普通无凭据读取者仍只拿自己的数据；有凭据且非豁免的客户端才进入同意流程。[A1](https://support.google.com/android/answer/12986432?hl=en)、[A3](https://android.googlesource.com/platform/system/logging/+/refs/heads/main/logd/LogReader.cpp)

已取得并阅读 Android 13 首发标签 `android-13.0.0_r1` 的 `LogcatManagerService.java`：

- `shouldShowConfirmationDialog` 要求 UID 的进程状态为 `PROCESS_STATE_TOP`。仅启动前台服务不等于处于这个前台 Activity 状态。
- 新请求如果不符合显示条件，会走拒绝分支。
- 同意 / 拒绝状态会短时缓存，源码常量为 60 秒；这是后续请求的状态缓存，**不应解读为正在运行的日志流 60 秒后必定终止**。
- 正在 instrumentation 测试的 APK 有专门测试豁免分支，不属于正式产品常规授权。

来源：[Android 13 LogcatManagerService.java](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-13.0.0_r1/services/core/java/com/android/server/logcat/LogcatManagerService.java)。网页读取曾失败，已通过 Google Gitiles `?format=TEXT` 取得原文并保存到本目录 `official-source/LogcatManagerService-android13.java`。这些结论是源码静态观察，OEM 实机表现未验证。

AOSP 当前 `LogPermissions::clientIsExemptedFromUserConsent` 判断 `uid < AID_APP_START`。因此，**由 ADB shell 执行的日志采集通常不走 App 的一次性同意弹窗**；这是已被用户开启 / 授权的调试身份在采集，不是日志客户端绕过授权。[A10](https://android.googlesource.com/platform/system/logging/+/refs/heads/main/logd/LogPermissions.cpp)

Google 帮助页另有“Android 12 & later”小标题，而说明段明确提到 Android 13；版本边界以本次已核查的 Android 13 标签和目标设备实测为准，不能仅靠帮助页标题推断所有 Android 12 ROM 行为。

## 4. Windows：最直接的非 root 方案

Windows 客户端不需要安装完整 Android Studio 才能采集。官方 `adb` 是客户端、主机 server 与手机 adbd 三层；可使用 SDK Platform Tools 里的 ADB。USB 需要开发者选项、USB 调试及设备接受计算机 RSA 授权；Windows 驱动是否可用仍是连接条件。[官方 ADB 说明](https://developer.android.com/tools/adb)、[官方实体设备连接说明](https://developer.android.com/studio/run/device)

Android 11 / API 30 起，手机支持标准无线调试配对，用户需要开启该功能并通过配对码 / QR 授权。Android 10 及以下的传统 `adb tcpip` 流程通常需要先通过 USB 打开 TCP 监听。应在产品中区分“配对端口”和“连接端口”，不能把配对码页端口一直当作日志连接端口。[官方 ADB 连接流程](https://developer.android.com/tools/adb#connect-to-a-device-over-wi-fi)、[AOSP ADB Wi-Fi 架构](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/dev/adb_wifi.md)

AOSP 说明 Android 11 新无线调试使用 TLS；旧 `tcpip` 通道未加密。设计上优先提供标准配对路径，保留旧设备适配作为明确标识的模式。日志读取使用所选设备身份，设备断开 / 未授权 / 离线应显式显示状态，不能显示为“没有日志”。[AOSP ADB Wi-Fi 架构](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/dev/adb_wifi.md)

## 5. Android：能做到的几条路径

| 路径 | 能做什么 | 条件 / 代价 | 本次证据状态 |
|---|---|---|---|
| 同 App 日志 / 日志导入 | 客户端自身诊断，用户导入已采集文件 | 无跨 App 全日志权限 | 官方默认行为已确认 |
| 自己开发的目标 App 接入日志 SDK / 本地导出 | 查看这些 App 主动提供的日志 | 目标 App 需要配合接入；不适用于任意第三方 App | 产品设计推断，未实现 |
| Android 11+ 手机无线 ADB 自连接 | 在手机自身 UI 中查看该手机 ADB 可读日志 | 用户开无线调试并配对；App 需实现/接入 ADB 协议及 TLS 配对、连接和重连 | AOSP 传输架构 + Shizuku 已公开实现，用户设备未实测 |
| PC ADB 启动手机采集代理 | 手机脱离 PC 后展示 shell 采集的数据 | 初始化需 PC；需设计代理生命周期 / IPC / 断开提示，重启通常需重新启动代理 | Shizuku 作者文档有此方案，定制实现未做 |
| Shizuku 用户服务 | 已授权 shell 身份运行采集，App 显示结果 | 用户安装/启动并授权 Shizuku；需使用其服务机制，普通 App 自身执行 logcat 不会因此自动升权 | 项目官方说明支持，设备兼容待测 |
| ADB grant READ_LOGS 后 App 本进程读取 | 跨 UID 读取候选方式 | 用户先授权 ADB；Android 13+ 同意机制、后台新请求限制；需查真实授权和输出 | AOSP 权限机制可解释，未在目标设备授予 |
| root / OEM 特权集成 | 更大范围的采集 | root 明确授权 / OEM 集成，SELinux 与缓冲区仍可能限制 | 机制成立，不作为默认面向普通用户方案 |

**手机自连接确实有公开实现，不应一概说必须连接电脑。** Shizuku 作者的说明明确支持 Android 11+ 通过无线调试在无电脑情况下启动，包含打开无线调试、在设备上配对以及启动步骤；ADB 启动的服务在重启后需重新启动。它证明该路径具备工程可行性，但不保证每个 OEM 都兼容，也不等于“任何普通 App 无需设置直接读全日志”。[Shizuku 官方使用说明](https://shizuku.rikka.app/guide/setup/)、[Shizuku 官方工作机制](https://github.com/RikkaApps/Shizuku/blob/master/README.md)

推荐 Android 第一版提供“无线调试连接 / Shizuku 服务 / 文件导入”几种明确采集来源；是否实现其中全部由产品决定。Windows 和 Android 可以共用日志记录模型、过滤语法、搜索、暂停显示与导出格式，而设备授权和传输层需要分别实现。这是基于证据的设计建议，不是 Android Studio 已逆向得出的实现事实。

USB 在这里主要是 **Windows → Android** 的连接途径。Android 手机上的 App 读取自己的手机，不能把“USB 调试已开”当成它已经获得 ADB 连接。若做 **Android 手机 → 另一台 Android 设备** 的 USB 采集，还要实现 USB Host、OTG 与 ADB USB 传输；本次没有核验该独立需求。

## 6. 采集范围不能扩大成“所有日志”

Logcat 是系统 `logd` 缓冲区中的日志，不包含所有应用数据库、网络内容或私有日志文件。官方说明日志是临时存储并持续删除；命令行文档列出多个缓冲区与格式 / 筛选选项，一些选项只在 root 上可用。[官方日志管理](https://support.google.com/android/answer/12986432?hl=en)、[官方 Logcat 命令](https://developer.android.com/tools/logcat)

AOSP `LogReader` 对 security buffer 还有单独 system UID / GID 检查；“ADB 可读更广日志”不等于可读每一种缓冲区。日志客户端应记录实际所选缓冲区、采集身份、拒绝错误与丢失情况。[A3](https://android.googlesource.com/platform/system/logging/+/refs/heads/main/logd/LogReader.cpp)

## 7. 尚未验证的事项与下一步

1. 用户目标手机的 Android 版本、OEM ROM 和授权策略没有在本子任务中读取；不能承诺其自连接 / grant / 常驻采集兼容。
2. 没有安装测试 APK、没有执行 `pm grant`、没有变更开发者选项或 root 状态。
3. 没有测试 USB / Wi-Fi 断开重连、重启恢复、后台限制、电量管理与高频日志吞吐。
4. 本文件不声称已逆向 Android Studio Logcat 的打包插件；该事实需由父任务的二进制 / 源码证据支撑。
5. 制作客户端时，先验证目标设备授权采集，再验证日志解析、过滤和导出。否则可能做出漂亮的界面却没有所需数据来源。

本次保存的官方源码及 SHA-256 见 `official-source/SOURCE_MANIFEST.json`。`main` 文件是此次下载快照，不能当成用户设备 ROM 的源码；Android 13 标签文件用于确认该版本的系统行为。
