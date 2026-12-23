# LogLens 一键打包说明（`build_win_mac.bat`）

本文档说明如何使用项目根目录下的 `build_win_mac.bat`（底层调用 `tools/build_all.py`）一键构建并验证 **Windows (x64)** 与 **macOS (ARM64)** 安装包。

---

## 一、快速开始（怎么执行）

> **注意**：`build_win_mac.bat` 是 Windows 批处理脚本，**不要**在前面加 `python`！
> 如果需要带上 `--install` 更新安装本机客户端，请**先完全退出正在运行的 LogLens 客户端**，避免安装目录文件被占用。

### 1. 直接双击（默认：同时打 Win + Mac 包，不自动安装）
在资源管理器中直接双击根目录下的 `build_win_mac.bat`，构建完成后窗口会暂停显示结果，按任意键关闭。

### 2. 在 PowerShell 中执行（注意前面加 `.\`）
```powershell
cd "D:\日志镜 · LogLens"

# 打包 Win + Mac，并自动更新安装本机 Windows 客户端
.\build_win_mac.bat --install

# 仅打包 Windows 并自动安装（跳过 Mac，速度最快）
.\build_win_mac.bat --win-only --install
```

### 3. 在 CMD 命令提示符中执行
```cmd
cd /d "D:\日志镜 · LogLens"

:: 打包 Win + Mac，并自动更新安装本机 Windows 客户端
build_win_mac.bat --install

:: 仅打包 Windows 并自动安装
build_win_mac.bat --win-only --install
```

### 4. 直接使用 Python 调用（与 `.bat` 完全等价）
```powershell
D:\LogLens-Python-Runtime-Build\python.exe tools\build_all.py --install
```

---

## 二、常用命令速查

| 使用场景 | PowerShell 命令 | CMD 命令 |
|---|---|---|
| 同时打 Win + Mac 包（不安装） | `.\build_win_mac.bat` | `build_win_mac.bat` |
| 同时打 Win + Mac 包 + 安装更新本机 | `.\build_win_mac.bat --install` | `build_win_mac.bat --install` |
| 仅打 Windows 包 + 安装更新本机 | `.\build_win_mac.bat --win-only --install` | `build_win_mac.bat --win-only --install` |
| 仅打 Windows 包（不安装） | `.\build_win_mac.bat --win-only` | `build_win_mac.bat --win-only` |
| 仅重打 macOS 包（需已有 Win 便携包） | `.\build_win_mac.bat --mac-only` | `build_win_mac.bat --mac-only` |
| Win + Mac + Android APK 全平台打包 | `.\build_win_mac.bat --with-android` | `build_win_mac.bat --with-android` |
| 查看帮助与全部参数 | `.\build_win_mac.bat --help` | `build_win_mac.bat --help` |

---

## 三、参数说明

| 参数 | 说明 |
|---|---|
| `--win-only` | 仅打包并验证 Windows（跳过 macOS 阶段），不能与 `--mac-only` 同时使用 |
| `--mac-only` | 仅打包并验证 macOS ARM64（依赖 `dist/` 下已有的 Windows 便携包） |
| `--with-android` | 同时构建 Android APK（默认仅构建桌面端） |
| `--install` | Windows 打包完成后，自动静默安装并更新当前用户的本机客户端（搭配 `--mac-only` 时无效） |
| `--skip-mac-tests` | 跳过 macOS 主机回归测试，仅执行 `.app` 组装与压缩包完整性校验 |

---

## 四、完整打包流程说明

执行 `build_win_mac.bat` 后，脚本按顺序执行以下步骤，**任一步骤失败都会立即中止并返回非 0 退出码**：

```text
[0] 环境初始化（build_win_mac.bat）
    ├─ 切换到项目根目录（cd /d "%~dp0"）
    ├─ 设置控制台为 UTF-8（chcp 65001）及 PYTHONUTF8=1
    └─ 按优先级查找 Python 3 解释器：
       1. 环境变量 LOGLENS_PYTHON
       2. D:\LogLens-Python-Runtime-Build\python.exe
       3. 系统 PATH 中的 python
       ↓
[1] Windows 构建与全套回归验证（tools/build.py）  [非 --mac-only 时执行]
    ├─ 编译 common + desktop Java 源码（--release 8, UTF-8）
    ├─ 打包桌面端 JAR 与内置运行依赖（JediTerm / FlatLaf / ADB / go-ios / Python 网络辅助等）
    ├─ 运行全套自动化回归测试（核心解析、日志渲染、滚动/防抖、终端 PTY、翻译、JSON、二维码、Deep Link、主题设置、测试清单与随手笔记等）
    ├─ 生成 Windows 安装程序（Setup.exe）与免安装便携包（Portable.zip）
    └─ 如指定 --with-android，同步构建 Android APK
       ↓
[2] macOS ARM64 应用包构建与校验（tools/build_macos.py）  [非 --win-only 时执行]
    ├─ 检查依赖产物 dist/LogLens-<版本>-Windows-x64-Portable.zip 是否存在
    ├─ 若缺少 tools/macos/DEPENDENCIES.json，自动运行 tools/fetch_macos.py 拉取 macOS 运行时依赖
    ├─ 清理旧的 build/macos-arm64 暂存目录
    ├─ 组装 LogLens.app（含 ARM64 JBR、应用 JAR、图标、Info.plist、macOS 终端与 iOS 工具）并打成 zip
    └─ 若未指定 --skip-mac-tests，运行 tools/test_macos.py 做主机端完整性与回归校验
       ↓
[3] 本机 Windows 客户端静默安装更新  [指定 --install 且非 --mac-only 时执行]
    └─ 调用 dist/LogLens-<版本>-Windows-x64-Setup.exe --install-current-user
       自动覆盖更新当前用户的安装目录，不清空用户本地数据（Data / NetworkData / Json）
       ↓
[4] 汇总输出产物路径与体积
```

---

## 五、打包产物清单（位于 `dist/` 目录）

构建完成后，所有最终产物均输出在根目录的 `dist\` 下（版本号由 `tools/build_macos.py` 中的 `VERSION` 读取，例如 `0.8.56`）：

- `dist\LogLens-<版本>-Windows-x64-Setup.exe`：Windows 64 位安装程序（支持双击安装或 `--install-current-user` 静默更新）
- `dist\LogLens-<版本>-Windows-x64-Portable.zip`：Windows 64 位绿色免安装便携包（同时也是构建 macOS 包的共享素材源）
- `dist\LogLens-<版本>-mac-preview1-macOS-arm64.zip`：macOS Apple Silicon (M1/M2/M3/M4) 应用压缩包，解压后即可得到 `LogLens.app`
- `dist\LogLens-<版本>-Android.apk`：仅在传入 `--with-android` 时生成

---

## 六、前置依赖与常见问题排查

1. **未找到 Python 解释器**
   - 默认会优先使用 `D:\LogLens-Python-Runtime-Build\python.exe`，若换到其他机器，请安装 Python 3 加入 `PATH`，或设置环境变量 `LOGLENS_PYTHON` 指向 `python.exe`。
2. **带 `--install` 安装阶段失败或提示文件被占用**
   - 请先完全退出正在运行的 LogLens 客户端（可在任务管理器确认已无 `LogLens` / `javaw.exe` 占用安装目录），再重新运行。
3. **运行 `--mac-only` 提示缺少 `Windows-x64-Portable.zip`**
   - macOS 应用包会复用 Windows 便携包中的跨平台应用 JAR 与资源，请先运行一次不带 `--mac-only` 的完整打包（或先执行 `.\build_win_mac.bat --win-only`）。
4. **为什么 `.bat` 文件本身不能随便写中文或改成 LF 换行？**
   - Windows `cmd.exe` 在包含中文路径（`D:\日志镜 · LogLens`）下读取 `.bat` 时，如果 `.bat` 使用 UTF-8 中文且为 LF 换行，会在 `chcp 65001` 后产生字节偏移错乱。`build_win_mac.bat` 已保持 **纯 ASCII + CRLF (`\r\n`)**，中文提示统一由 `tools/build_all.py` 输出。
5. **macOS 上首次打开解压后的 `LogLens.app` 提示“无法验证开发者 / 已损坏”**
   - 因未经过 Apple 公证，在 Mac 终端执行以下命令解除隔离属性后即可正常打开：
     ```bash
     xattr -cr /Applications/LogLens.app
     ```
