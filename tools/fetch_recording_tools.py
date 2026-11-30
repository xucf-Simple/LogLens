"""Pinned standalone FFmpeg used only after user-triggered screen recordings."""
from pathlib import Path
import hashlib,io,json,subprocess,urllib.request,zipfile

ROOT=Path(__file__).resolve().parent.parent
WHEEL='https://files.pythonhosted.org/packages/2c/c6/fa760e12a2483469e2bf5058c5faff664acf66cadb4df2ad6205b016a73d/imageio_ffmpeg-0.6.0-py3-none-win_amd64.whl'
SHA256='02fa47c83703c37df6bfe4896aab339013f62bf02c5ebf2dce6da56af04ffc0a'

def fetch():
    data=urllib.request.urlopen(WHEEL,timeout=60).read()
    if hashlib.sha256(data).hexdigest()!=SHA256:raise RuntimeError('Recording tool wheel checksum mismatch')
    folder=ROOT/'tools/ffmpeg';folder.mkdir(parents=True,exist_ok=True)
    with zipfile.ZipFile(io.BytesIO(data)) as wheel:
        binary=wheel.read('imageio_ffmpeg/binaries/ffmpeg-win-x86_64-v7.1.exe')
        (folder/'ffmpeg.exe').write_bytes(binary)
        (folder/'LICENSE.imageio.txt').write_bytes(wheel.read('imageio_ffmpeg-0.6.0.dist-info/LICENSE'))
    source='https://raw.githubusercontent.com/FFmpeg/FFmpeg/n7.1/COPYING.GPLv3'
    (folder/'LICENSE.ffmpeg.txt').write_bytes(urllib.request.urlopen(source,timeout=30).read())
    version=subprocess.run([str(folder/'ffmpeg.exe'),'-version'],capture_output=True,check=True).stdout.decode('utf8','replace')
    receipt={'wheel':WHEEL,'wheel_sha256':SHA256,'binary_sha256':hashlib.sha256(binary).hexdigest(),'version':version,'license':'GPL-3.0-or-later; standalone executable, invoked via command line','source':'https://github.com/FFmpeg/FFmpeg/tree/n7.1','source_archive':'https://ffmpeg.org/releases/ffmpeg-7.1.tar.xz','binary_provider':'https://www.gyan.dev/ffmpeg/builds/','wrapper_source':'https://github.com/imageio/imageio-ffmpeg/tree/v0.6.0'}
    (folder/'DEPENDENCY.json').write_text(json.dumps(receipt,ensure_ascii=False,indent=2),encoding='utf8')
    (folder/'SOURCES.md').write_text('# Recording video compatibility tool\n\nFFmpeg 7.1 essentials build by Gyan, distributed as a standalone executable in the pinned imageio-ffmpeg 0.6.0 Windows wheel.\n\nFull FFmpeg license: LICENSE.ffmpeg.txt (GPL v3 or later). Wrapper license: LICENSE.imageio.txt (BSD). The wrapper itself is not loaded by LogLens.\n\nFFmpeg source: https://github.com/FFmpeg/FFmpeg/tree/n7.1\nSource archive: https://ffmpeg.org/releases/ffmpeg-7.1.tar.xz\nBuild provider and build scripts/source information: https://www.gyan.dev/ffmpeg/builds/\nBinary distribution repository: https://github.com/imageio/imageio-ffmpeg/tree/v0.6.0\n\nThe complete build configuration and checksums are recorded in DEPENDENCY.json. No FFmpeg executable modifications are made by LogLens.\n',encoding='utf8')
    print('Recording video compatibility executable and license files verified.')

if __name__=='__main__':fetch()
