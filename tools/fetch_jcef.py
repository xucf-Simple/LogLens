"""Fetch and verify pinned JetBrains Runtime (JBR-JCEF) archives for Windows x64 and macOS ARM64."""
from pathlib import Path
from urllib.request import Request, urlopen
import hashlib
import os
import sys
import tarfile
import tempfile

JBR_VERSION = "21.0.13.1-b1163.136"

ARTIFACTS = {
    "windows-x64": (
        "jbr_jcef-21.0.13.1-windows-x64-b1163.136.tar.gz",
        "https://cache-redirector.jetbrains.com/intellij-jbr/jbr_jcef-21.0.13.1-windows-x64-b1163.136.tar.gz",
        "37a95cfc5eae121d65bfeac51accf77170ee81ead4c38de79b2727ed27462beeb10859857ee3deac27ef9070927dc71f90026e15247b43c567fca6ace5b4b209",
    ),
    "osx-aarch64": (
        "jbr_jcef-21.0.13.1-osx-aarch64-b1163.136.tar.gz",
        "https://cache-redirector.jetbrains.com/intellij-jbr/jbr_jcef-21.0.13.1-osx-aarch64-b1163.136.tar.gz",
        "f91c4112be74eac3e7c7b52967106525e7ef20cc0799159026c7f8c8a49ff688e4a01345f5c957cf186c185efcdfb78fd730dc00e8098c06e4db0b9e5d64420d",
    ),
}

ROOT = Path(__file__).resolve().parent.parent
CACHE = ROOT / "tools" / "jcef"


def sha512_file(path: Path) -> str:
    h = hashlib.sha512()
    with path.open("rb") as f:
        while True:
            chunk = f.read(1024 * 1024)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def ensure_archive(platform_key: str) -> Path:
    name, url, expected = ARTIFACTS[platform_key]
    CACHE.mkdir(parents=True, exist_ok=True)
    target = CACHE / name
    if target.is_file():
        actual = sha512_file(target)
        if actual == expected:
            return target
        print(f"Checksum mismatch for cached {name}, re-downloading...", flush=True)
        target.unlink()

    print(f"Downloading {name} ...", flush=True)
    req = Request(url, headers={"User-Agent": "LogLens-Build"})
    with tempfile.NamedTemporaryFile(dir=CACHE, delete=False, suffix=".part") as tmp:
        stage = Path(tmp.name)
        h = hashlib.sha512()
        downloaded = 0
        try:
            with urlopen(req, timeout=180) as resp:
                total = int(resp.headers.get("Content-Length") or 0)
                last_pct = -10
                while True:
                    chunk = resp.read(512 * 1024)
                    if not chunk:
                        break
                    tmp.write(chunk)
                    h.update(chunk)
                    downloaded += len(chunk)
                    if total > 0:
                        pct = int(downloaded * 100 / total)
                        if pct >= last_pct + 10:
                            last_pct = pct
                            print(f"  {name}: {pct}% ({downloaded // (1024*1024)}/{total // (1024*1024)} MB)", flush=True)
        except Exception:
            tmp.close()
            stage.unlink(missing_ok=True)
            raise

    actual = h.hexdigest()
    if actual != expected:
        stage.unlink(missing_ok=True)
        raise ValueError(f"SHA-512 mismatch for {name}: got {actual}, expected {expected}")
    os.replace(stage, target)
    print(f"Verified {name} ({downloaded / (1024*1024):.1f} MB)", flush=True)
    return target


def ensure_windows_runtime(build_dir: Path) -> Path:
    archive = ensure_archive("windows-x64")
    dest = Path(build_dir) / "jbr-jcef-win"
    marker = dest / ".jbr_jcef_version"
    if marker.is_file() and marker.read_text("utf-8").strip() == JBR_VERSION and (dest / "bin" / "javaw.exe").is_file():
        return dest
    import shutil
    if dest.exists():
        shutil.rmtree(dest)
    dest.mkdir(parents=True, exist_ok=True)
    print(f"Extracting {archive.name} -> {dest} ...", flush=True)
    with tarfile.open(archive, "r:gz") as tf:
        top_prefix = None
        for m in tf.getmembers():
            parts = m.name.split("/", 1)
            if len(parts) < 2 or not parts[1]:
                continue
            if top_prefix is None:
                top_prefix = parts[0] + "/"
            rel = m.name[len(top_prefix):] if m.name.startswith(top_prefix) else m.name
            if not rel or rel.startswith("/") or ".." in Path(rel).parts:
                continue
            out = dest / rel
            if m.isdir():
                out.mkdir(parents=True, exist_ok=True)
            elif m.isfile():
                out.parent.mkdir(parents=True, exist_ok=True)
                with tf.extractfile(m) as src, out.open("wb") as dst:
                    shutil.copyfileobj(src, dst)
    marker.write_text(JBR_VERSION, encoding="utf-8")
    print(f"Extracted JBR-JCEF Windows runtime to {dest}", flush=True)
    return dest


if __name__ == "__main__":
    targets = sys.argv[1:] or ["windows-x64", "osx-aarch64"]
    for t in targets:
        if t == "extract-win":
            ensure_windows_runtime(ROOT / "build")
        else:
            ensure_archive(t)
