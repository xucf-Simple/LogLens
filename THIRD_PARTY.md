# 第三方构件

- Windows 录屏视频兼容处理：独立 FFmpeg 7.1 命令行程序（Gyan essentials 构建，GPLv3 或更新版本），来源为固定 SHA-256 校验的 imageio-ffmpeg 0.6.0 Windows wheel。仅在用户录屏保存时调用，用于将稀疏变帧率录像转换为固定 30fps H.264 MP4；未修改该二进制。media/ 中随包保留完整 FFmpeg GPL 许可证、分发包装 BSD 许可证、源代码获取地址、完整构建配置与校验收据。可复现获取脚本：tools/fetch_recording_tools.py；源代码及构建信息见 media/SOURCES.md 和 media/DEPENDENCY.json。
- Windows USB 直传录屏后备通道：未修改的 scrcpy 5.0.1 官方 Windows x64 发布（Apache 2.0），仅在系统 screenrecord 拒绝写入时自动用于用户发起的录屏。随包 media/capture/ 保留 LGPL 2.1+ FFmpeg 动态库和 libusb、Zlib 许可的 SDL/zlib、BSD 许可的 dav1d 对应许可证、固定归档及逐文件 SHA-256 收据和完整源码/构建脚本入口。官方发布：https://github.com/Genymobile/scrcpy/releases/tag/v5.0.1 ，源码：https://github.com/Genymobile/scrcpy/tree/v5.0.1 ，可复现获取脚本 tools/fetch_capture_tools.py。未分发该归档自带的第二套 ADB；使用 LogLens 已配置的 ADB。隐藏停止桥接为本项目 desktop/RecordingBridge.cs，不修改上述二进制或动态库。

客户端源码为独立实现，没有将 Android Studio 的反编译源码或图标放入应用。

- Windows 随包 Java：本机 Android Studio 的 JetBrains Runtime，OpenJDK GPLv2 + Classpath Exception；完整运行时 legal 目录随包保留。源码与版本可从 https://github.com/JetBrains/JetBrainsRuntime 和运行时 release 文件核对。
- Windows ADB：本机官方 Platform Tools 的 adb.exe / AdbWinApi.dll / AdbWinUsbApi.dll；NOTICE.txt 随包保留，来源 https://developer.android.com/tools/releases/platform-tools。
- Android Shizuku SDK 13.1.5：api / provider / aidl / shared，MIT；https://github.com/RikkaApps/Shizuku-API。AndroidX annotation 1.3.0，Apache 2.0。SDK 仅在用户已启动并授权服务后使用，不内置 Shizuku 管理器。
- 构建期 Android API：org.robolectric:android-all:15-robolectric-12650502（AOSP API 与资源，构建使用，不把 framework 类打入 APK）。来源 Maven Central。
- Windows 运行时与构建期 aapt2 8.8.2-12006047，Google Maven 的 Apache 2.0 开源构件，用于读取 APK 包名、名称与版本；aapt2.exe 与 NOTICE 随 Windows 包保留。构建期 apksig 8.8.2 同源。固定构件校验见 tools/DEPENDENCIES.json。
- 构建与 Windows 运行时 R8/D8/Retrace：本机 Android Studio 插件中的 r8.jar，Apache 2.0；https://r8.googlesource.com/r8/。Windows app/r8.jar 随包分发，其 LICENSE 保留；SHA256 05373121003e75e7bc5bc139501913531e1821ac3890cef40732e341a37c8bad。Android APK 使用构建期 D8，未加入桌面 R8 工具。

本版是本地测试交付。正式对外发行前应复核所分发二进制的许可/NOTICE、提供相应源码获取信息，并配置发行签名与升级流程。

- Windows FlatLaf 3.7：com.formdev:flatlaf，Apache 2.0，来源 https://www.formdev.com/flatlaf/ 与 Maven Central；LICENSE/NOTICE 随 loglens.jar 的 META-INF 保留，原生库资源随该依赖保留。

- Windows iOS 采集：go-ios 1.3.2，MIT，官方上游发布 https://github.com/danielpaulus/go-ios/releases/tag/v1.3.2 。ios/ios.exe、MIT LICENSE 和固定 SHA256 收据随包保留；不包含苹果专有驱动。源码与 Go 模块依赖见 https://github.com/danielpaulus/go-ios/tree/v1.3.2 。

- Windows 网络运行组件：工作区 CPython 3.12.14，Python Software Foundation 许可证，运行时 LICENSE.txt 随包；来源 https://www.python.org/ 。构建时从配置的运行时复制隔离的解释器、标准库与所需 DLL，不载入用户 Python 环境。
- HTTP/1.1 协议状态机 h11 0.16.0，MIT；来源 https://github.com/python-hyper/h11 ，PyPI wheel 的 URL 与 SHA-256 位于 network/vendor/DEPENDENCY.json，许可证位于随包 network/vendor/h11-0.16.0.dist-info/licenses/LICENSE.txt。
- cryptography、cffi、pycparser：使用配置运行时中的固定版本。Apache/BSD/MIT 等许可证与 dist-info 元数据随 network/runtime/Lib/site-packages 保留；精确版本记录于随包 network/DEPENDENCIES.json。来源 https://github.com/pyca/cryptography 、https://cffi.readthedocs.io/ 、https://github.com/eliben/pycparser 。
- 网络模块独立实现，未包含 Charles / Postman 的程序、商业图标或反编译源码。HTTPS 调试 CA 在用户本机首次启用解密时生成；安装包不包含共享调试 CA 私钥。
- HTTP/2：hyper-h2 4.4.0、hpack 4.1.0、hyperframe 6.1.0；WebSocket：wsproto 1.3.2。由官方 PyPI 通用 wheel 校验 SHA-256 后原样打包，各包 LICENSE 随 vendor 的 dist-info 保存，来源与版本记录在 PROTOCOL_DEPENDENCIES.json。项目网址：https://python-hyper.org/ 。

- Windows 离线二维码：ZXing core 3.5.4，Apache 2.0；来源 https://github.com/zxing/zxing/tree/zxing-3.5.4 和 Maven Central com.google.zxing:core:3.5.4。原版类随 loglens.jar 合并，META-INF/zxing-LICENSE 保留许可；SHA-256 与获取地址见 tools/zxing/DEPENDENCY.json，可运行 tools/fetch_qr.py 获取。

- 桌面终端使用 JetBrains JediTerm 3.76（LGPLv3，部分代码采用 Apache 2.0）、Pty4J 0.14.0（EPL 1.0）、Kotlin 标准库、JetBrains Annotations、SLF4J 和 JNA。原版 JAR 独立放置在 app/terminal，可单独替换。对应许可和 JediTerm/Pty4J 的源码 JAR 位于 app/terminal/licenses，原版文件通过 tools/fetch_terminal.py 固定版本与校验值获取。上游见 https://github.com/JetBrains/jediterm 和 https://github.com/JetBrains/pty4j 。
