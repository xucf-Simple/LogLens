"""Fetch pinned Apple Silicon runtime dependencies; verify publisher digests."""
from pathlib import Path
import urllib.request,json,hashlib,concurrent.futures,time
ROOT=Path(__file__).resolve().parent.parent
CACHE=ROOT/'tools/macos';CACHE.mkdir(exist_ok=True)
def data(url):
    with urllib.request.urlopen(urllib.request.Request(url,headers={'User-Agent':'LogLens-build'}),timeout=45) as r:return r.read()
def api(url):return json.loads(data(url))
def asset(repo,tag,name):
    a=next(a for a in api(f'https://api.github.com/repos/{repo}/releases/tags/{tag}')['assets'] if a['name']==name)
    return {'file':name,'url':a['browser_download_url'],'sha256':a['digest'].removeprefix('sha256:')}
def wheel(project,version,predicate):
    d=api(f'https://pypi.org/pypi/{project}/{version}/json');a=next(a for a in d['urls'] if predicate(a['filename']))
    return {'file':a['filename'],'url':a['url'],'sha256':a['digests']['sha256']}
def main():
    java=api('https://api.adoptium.net/v3/assets/latest/25/hotspot?architecture=aarch64&image_type=jre&os=mac')[0]['binary']['package']
    assert java['name']=='OpenJDK25U-jre_aarch64_mac_hotspot_25.0.5.1_2.tar.gz'
    deps=[{'file':java['name'],'url':java['link'],'sha256':java['checksum']}]
    deps.append(asset('astral-sh/python-build-standalone','20261110','cpython-3.12.16+20261110-aarch64-apple-darwin-install_only_stripped.tar.gz'))
    deps.append(asset('Genymobile/scrcpy','v5.0.1','scrcpy-macos-aarch64-v5.0.1.tar.gz'))
    deps.append(asset('danielpaulus/go-ios','v1.3.2','go-ios-mac.zip'))
    legacy=asset('danielpaulus/go-ios','v1.0.179','go-ios-mac.zip');legacy['file']='go-ios-legacy-mac.zip';deps.append(legacy)
    deps.append(wheel('cryptography','50.0.2',lambda n:'cp311-abi3-macosx_11_0_arm64' in n))
    deps.append(wheel('cffi','2.1.1',lambda n:'cp312-cp312-macosx_11_0_arm64' in n))
    deps.append(wheel('pycparser','3.12',lambda n:n.endswith('py3-none-any.whl')))
    deps.append(wheel('imageio-ffmpeg','0.8.1',lambda n:'macosx_12_0_arm64' in n))
    deps.append(wheel('certifi','2026.10.23',lambda n:n.endswith('py3-none-any.whl')))
    aapt_url='https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2/9.5.1-16666295/aapt2-9.5.1-16666295-osx.jar'
    aapt_path=CACHE/'aapt2-9.5.1-16666295-osx.jar'
    aapt_data=aapt_path.read_bytes() if aapt_path.exists() else data(aapt_url)
    assert hashlib.sha1(aapt_data).hexdigest()==data(aapt_url+'.sha1').decode().strip()
    aapt_path.write_bytes(aapt_data)
    deps.append({'file':aapt_path.name,'url':aapt_url,'sha256':hashlib.sha256(aapt_data).hexdigest(),'publisherChecksum':'SHA1 from Google Maven; SHA256 recorded locally'})
    def fetch(d):
        p=CACHE/d['file']
        if not p.exists() or hashlib.sha256(p.read_bytes()).hexdigest()!=d['sha256']:
            for attempt in range(3):
                try:
                    content=data(d['url']);assert hashlib.sha256(content).hexdigest()==d['sha256'],d['file']+' checksum';p.write_bytes(content);break
                except Exception:
                    if attempt==2:raise
                    time.sleep(1)
        assert hashlib.sha256(p.read_bytes()).hexdigest()==d['sha256']
        print('Verified',d['file'],p.stat().st_size,flush=True)
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:list(pool.map(fetch,deps))
    (CACHE/'DEPENDENCIES.json').write_text(json.dumps(deps,indent=2),'utf-8')
if __name__=='__main__':main()
