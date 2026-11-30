"""Fetch a pinned upstream Windows log bridge; no drivers or device settings are installed."""
from pathlib import Path
import urllib.request,hashlib,zipfile,json,io
root=Path(__file__).resolve().parent.parent
dest=root/'tools/ios';dest.mkdir(parents=True,exist_ok=True)
version='1.3.2'
url=f'https://github.com/danielpaulus/go-ios/releases/download/v{version}/go-ios-win.zip'
expected='939c6bcaafed183a92afb9f79cc11b1f935fa6389bfc94d3902e3f52c4dff3fe'
with urllib.request.urlopen(url,timeout=60) as response:data=response.read(32*1024*1024+1)
if len(data)>32*1024*1024 or hashlib.sha256(data).hexdigest()!=expected:raise SystemExit('go-ios checksum mismatch')
with zipfile.ZipFile(io.BytesIO(data)) as archive:
    entry=archive.getinfo('ios.exe')
    if entry.file_size>64*1024*1024:raise SystemExit('go-ios executable exceeds limit')
    (dest/'ios.exe').write_bytes(archive.read(entry))
license_url=f'https://raw.githubusercontent.com/danielpaulus/go-ios/v{version}/LICENSE'
with urllib.request.urlopen(license_url,timeout=30) as response:(dest/'LICENSE').write_bytes(response.read(65536))
receipt={'name':'go-ios','version':version,'license':'MIT','url':url,'archive_sha256':expected,'binary_sha256':hashlib.sha256((dest/'ios.exe').read_bytes()).hexdigest(),'source':'https://github.com/danielpaulus/go-ios/tree/v'+version}
(dest/'DEPENDENCY.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
print('Pinned iOS bridge and MIT license ready')
