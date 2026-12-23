"""One-click build script for LogLens Windows (x64) and macOS (ARM64) packages."""
from pathlib import Path
import argparse
import os
import re
import shutil
import subprocess
import sys
import time

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

ROOT = Path(__file__).resolve().parent.parent
TOOLS = ROOT / "tools"
DIST = ROOT / "dist"


def detect_python():
    candidates = [
        os.environ.get("LOGLENS_PYTHON"),
        r"D:\LogLens-Python-Runtime-Build\python.exe",
        sys.executable,
        shutil.which("python"),
    ]
    for c in candidates:
        if c and Path(c).is_file():
            return str(Path(c))
    raise SystemExit("未找到可用的 Python 解释器，请设置 LOGLENS_PYTHON 或安装 Python 3。")


def read_version():
    text = (TOOLS / "build_macos.py").read_text("utf-8")
    m = re.search(r"VERSION\s*=\s*['\"]([^'\"]+)['\"]", text)
    return m.group(1) if m else "0.8.56"


def run_step(title, cmd):
    print(f"\n==================== {title} ====================", flush=True)
    started = time.time()
    proc = subprocess.run([str(x) for x in cmd], cwd=str(ROOT))
    elapsed = time.time() - started
    if proc.returncode != 0:
        raise SystemExit(f"步骤失败（退出码 {proc.returncode}，耗时 {elapsed:.1f}s）：{title}")
    print(f"完成：{title}（耗时 {elapsed:.1f}s）", flush=True)


def main():
    parser = argparse.ArgumentParser(description="一键打包 LogLens Windows 与 macOS 安装包")
    parser.add_argument("--win-only", action="store_true", help="仅打包并验证 Windows（跳过 macOS）")
    parser.add_argument("--mac-only", action="store_true", help="仅打包并验证 macOS（需已有 Windows 便携包）")
    parser.add_argument("--with-android", action="store_true", help="同时构建 Android APK（默认仅构建桌面端）")
    parser.add_argument("--install", action="store_true", help="Windows 打包完成后自动静默更新安装到本机")
    parser.add_argument("--skip-mac-tests", action="store_true", help="跳过 macOS 主机回归测试（仅构建并校验压缩包）")
    args = parser.parse_args()

    if args.win_only and args.mac_only:
        raise SystemExit("--win-only 与 --mac-only 不能同时指定。")

    py = detect_python()
    version = read_version()
    total_start = time.time()
    print(f"LogLens 一键打包脚本 (版本 {version})", flush=True)
    print(f"工作目录：{ROOT}", flush=True)
    print(f"Python：{py}", flush=True)

    # 1. Windows build & verification
    if not args.mac_only:
        win_cmd = [py, "-u", str(TOOLS / "build.py")]
        if not args.with_android:
            win_cmd.append("--windows-only")
        run_step("Windows 构建与全套回归验证", win_cmd)

    # 2. macOS build & verification
    if not args.win_only:
        portable = DIST / f"LogLens-{version}-Windows-x64-Portable.zip"
        if not portable.is_file():
            raise SystemExit(f"缺少依赖产物 {portable}，请先执行一次 Windows 打包。")

        mac_deps = TOOLS / "macos" / "DEPENDENCIES.json"
        if not mac_deps.is_file():
            run_step("拉取 macOS 运行时依赖", [py, "-u", str(TOOLS / "fetch_macos.py")])

        mac_stage = ROOT / "build" / "macos-arm64"
        if mac_stage.exists():
            shutil.rmtree(mac_stage)

        run_step("macOS ARM64 应用包构建与完整性校验", [py, "-u", str(TOOLS / "build_macos.py")])
        if not args.skip_mac_tests and (TOOLS / "test_macos.py").is_file():
            run_step("macOS 主机回归测试", [py, "-u", str(TOOLS / "test_macos.py")])

    # 3. Optional local Windows install
    if args.install and not args.mac_only:
        setup_exe = DIST / f"LogLens-{version}-Windows-x64-Setup.exe"
        if not setup_exe.is_file():
            raise SystemExit(f"未找到安装包：{setup_exe}")
        run_step("安装更新本机 Windows 客户端", [str(setup_exe), "--install-current-user"])

    # 4. Summary
    print("\n==================== 打包完成 ====================", flush=True)
    print(f"总耗时：{time.time() - total_start:.1f}s", flush=True)
    outputs = [
        DIST / f"LogLens-{version}-Windows-x64-Setup.exe",
        DIST / f"LogLens-{version}-Windows-x64-Portable.zip",
        DIST / f"LogLens-{version}-mac-preview1-macOS-arm64.zip",
    ]
    if args.with_android:
        outputs.append(DIST / f"LogLens-{version}-Android.apk")
    for p in outputs:
        if p.is_file():
            size_mb = p.stat().st_size / (1024 * 1024)
            print(f"  [OK] {p.name} ({size_mb:.2f} MB) -> {p}", flush=True)


if __name__ == "__main__":
    main()
