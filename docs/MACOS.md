# LogLens 0.8.56 Mac Apple 芯片测试包

此包面向 macOS 14（Sonoma）或更高系统的 Apple 芯片（M 系列），包含 Java、Python 网络运行时、ADB、go-ios、aapt2、scrcpy 与 FFmpeg，无需另装 Java 或 Python。最低系统版本以包内 validation.json 的 minimumMacOS 和 LogLens.app/Contents/Info.plist 为准。

## 安装与打开

1. 将 LogLens-0.8.56-mac-preview1-macOS-arm64.zip 传到 Mac，在 Finder 中解压。
2. 将 LogLens.app 拖到“应用程序”，双击打开。
3. 本测试包没有 Apple 开发者签名和公证。如果系统提示无法验证开发者，确认文件来自本次交付并核对 SHA256 后，可按 Apple 官方说明，在“系统设置 → 隐私与安全性”查看并决定是否对此应用选择“仍要打开”。不需要关闭整机 Gatekeeper、SIP 或执行删除隔离属性的命令。

Apple 官方说明：https://support.apple.com/en-us/102445

## 数据和设备

- 默认数据根目录：~/Library/Application Support/LogLens。Json、日志导出、截图、录屏、会话配置和网络证书均放在此目录的对应子目录，可在程序内更换数据根目录。
- 原有 Windows 程序和数据不会随打包而修改，也不会将本机历史会话、私钥、API Key、日志或个人 JSON 文件塞入 Mac 包。
- Android：USB 连接后开启 USB 调试，在手机上允许此电脑。内置 ADB 用于列举设备和采集日志。无线调试也可使用原有入口。
- 网络会话：启动代理后，手机仍需配置能访问到此 Mac 的代理 IP、端口；HTTPS 解密需要在设备上安装并按设备和 App 的策略信任本包生成的 CA。不会自动修改 Mac 系统代理或安装 CA。
- iPhone/iPad：USB 连接、解锁并信任此 Mac。组件已包含，iOS 版本兼容性仍需真机验证。macOS 26 及以上使用 go-ios 1.3.2；macOS 14/15 使用 go-ios 1.0.179，直接使用传统日志通道，部分新版 iOS 功能可能不可用。
- 谷歌网页翻译正常保留；官方 API 可填写 Key 使用。此 Mac 测试版不保存 Key，关闭后需重新填写；代理等非敏感连接设置可保存。
- 部分快捷键仍沿用 Ctrl 组合，后续可继续适配 Mac 的 Command 习惯。

## 验证范围

这是在 Windows 上组装的 0.8.56 Mac 测试包，已核对依赖发布方校验值、Apple ARM64 二进制、应用目录结构、ZIP 文件完整性和执行权限。Java 逻辑与网络引擎使用受控测试验证；尚未在真实 Mac 上打开界面、连手机或验证录屏，因此不能视为已完成 Mac 实机验收的正式版。

应用包及每个文件的 SHA256 见同目录的 MACOS_MANIFEST.json，整体校验值另存为 .zip.sha256。首次验证建议检查：启动与退出、JSON 标签切换和保存、Android 设备识别、代理与弱网预设、截图及录屏。

## 组件来源

具体下载 URL、版本与校验值见 LogLens.app/Contents/Resources/licenses/MACOS_DEPENDENCIES.json。Java/Python 原发行许可证随运行时保留；网络依赖随 wheel 元数据保留许可证；其他组件说明位于 Resources/licenses。

- Eclipse Temurin：https://adoptium.net/；OpenJDK 对应源码：https://github.com/adoptium/temurin25-binaries/releases
- Python standalone：https://github.com/astral-sh/python-build-standalone/releases/tag/20261110；Python 源码：https://www.python.org/downloads/source/
- scrcpy 5.0.1：https://github.com/Genymobile/scrcpy/tree/v5.0.1，含其依赖构建说明；ADB：https://android.googlesource.com/platform/packages/modules/adb/
- go-ios 1.3.2：https://github.com/danielpaulus/go-ios/tree/v1.3.2；兼容组件 1.0.179：https://github.com/danielpaulus/go-ios/tree/v1.0.179
- aapt2：Google Maven com.android.tools.build:aapt2:9.5.1-16666295:osx；源码：https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/tools/aapt2/
- FFmpeg 9.0 独立命令行组件来自 imageio-ffmpeg 0.8.1 Apple ARM64 wheel；发行说明和许可证随包保留。构建项目：https://github.com/imageio/imageio-ffmpeg；FFmpeg 源码：https://ffmpeg.org/download.html
