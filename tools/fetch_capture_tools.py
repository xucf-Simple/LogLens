"""Pinned read-only USB capture fallback; invoked only for a user recording job."""
from pathlib import Path
import hashlib,io,json,urllib.request,zipfile

ROOT=Path(__file__).resolve().parent.parent
FOLDER=ROOT/'tools/scrcpy'
URL='https://github.com/Genymobile/scrcpy/releases/download/v5.0.1/scrcpy-win64-v5.0.1.zip'
SHA256='b12a2c4ee8be317422451fc7dcf8ee20a71b5ea7ef9ad73ddd825a25316227a5'
FILES=['scrcpy.exe','scrcpy-server','avcodec-63.dll','avformat-63.dll','avutil-61.dll','swresample-7.dll','SDL3.dll','libusb-1.0.dll','scrcpy.png','disconnected.png','LICENSE.txt']
LICENSES={
 'LICENSE.ffmpeg.txt':'https://raw.githubusercontent.com/FFmpeg/FFmpeg/n9.0.2/COPYING.LGPLv2.1',
 'LICENSE.SDL.txt':'https://raw.githubusercontent.com/libsdl-org/SDL/release-3.4.18/LICENSE.txt',
 'LICENSE.libusb.txt':'https://raw.githubusercontent.com/libusb/libusb/v1.0.30/COPYING',
 'LICENSE.dav1d.txt':'https://raw.githubusercontent.com/videolan/dav1d/1.5.4/COPYING',
 'LICENSE.zlib.txt':'https://raw.githubusercontent.com/madler/zlib/v1.3.1/README',
}

def receipt():
    for name,url in LICENSES.items():
        (FOLDER/name).write_bytes(urllib.request.urlopen(url,timeout=30).read())
    names=FILES+list(LICENSES)
    record={'version':'5.0.1','archive':URL,'archive_sha256':SHA256,'source':'https://github.com/Genymobile/scrcpy/tree/v5.0.1','source_archive':'https://github.com/Genymobile/scrcpy/archive/refs/tags/v5.0.1.tar.gz','dependency_build_scripts':'https://github.com/Genymobile/scrcpy/tree/v5.0.1/app/deps','license':'Apache-2.0 (scrcpy), LGPL-2.1-or-later (FFmpeg shared libraries/libusb), Zlib (SDL/zlib), BSD (dav1d)','files':{n:hashlib.sha256((FOLDER/n).read_bytes()).hexdigest() for n in names},'license_sources':LICENSES,'behavior':'No playback window, audio, input control, clipboard sync, automatic screen power changes or permanent app installation. Uses the existing configured ADB executable; the archive ADB copy is not shipped.'}
    (FOLDER/'DEPENDENCY.json').write_text(json.dumps(record,ensure_ascii=False,indent=2),encoding='utf8')
    (FOLDER/'SOURCES.md').write_text('''# Timestamped USB recording fallback

Unmodified scrcpy 5.0.1 official Windows x64 release. Archive and every shipped file are SHA-256 pinned in DEPENDENCY.json. Upstream source and reproducible dependency build scripts: https://github.com/Genymobile/scrcpy/tree/v5.0.1/app/deps

Sources: scrcpy https://github.com/Genymobile/scrcpy/archive/refs/tags/v5.0.1.tar.gz ; FFmpeg 9.0.2 https://ffmpeg.org/releases/ffmpeg-9.0.2.tar.xz ; SDL 3.4.18 https://github.com/libsdl-org/SDL/archive/refs/tags/release-3.4.18.tar.gz ; libusb 1.0.30 https://github.com/libusb/libusb/archive/refs/tags/v1.0.30.tar.gz ; dav1d 1.5.4 https://downloads.videolan.org/pub/videolan/dav1d/1.5.4/dav1d-1.5.4.tar.xz ; zlib https://github.com/madler/zlib . Exact upstream dependency build settings/checksums are in the pinned app/deps scripts. Embedded FFmpeg library configuration reports LGPL version 2.1 or later; the shared DLLs remain replaceable. The standalone conversion encoder has its own receipt/license in the parent media folder.

LICENSE.txt is the upstream scrcpy Apache 2.0 license. Other component license texts are distributed alongside the binaries. No upstream executable or DLL is modified. The Windows console bridge is LogLens source in desktop/RecordingBridge.cs.
''',encoding='utf8')
    print('Pinned USB capture dependency receipts and licenses saved.')

def fetch():
    data=urllib.request.urlopen(URL,timeout=60).read()
    if hashlib.sha256(data).hexdigest()!=SHA256:raise RuntimeError('USB capture archive checksum mismatch')
    FOLDER.mkdir(parents=True,exist_ok=True)
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        for name in FILES:(FOLDER/name).write_bytes(z.read('scrcpy-win64-v5.0.1/'+name))
    receipt()

if __name__=='__main__':fetch()
