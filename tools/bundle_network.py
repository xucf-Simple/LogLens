"""Build the isolated network runtime from the configured, licensed CPython bundle.

No pip, user environment or installed proxy app is required at run time.
"""
from pathlib import Path
import sys,shutil,zipfile,json,hashlib,os,subprocess

def bundle_network(project,application):
    base=Path(os.environ.get('LOGLENS_PYTHON_HOME',str(Path(sys.executable).parent)))
    target=application/'network';runtime=target/'runtime';runtime.mkdir(parents=True,exist_ok=True)
    for module in (project/'network').glob('*.py'):
        if not module.name.startswith('test_'):shutil.copy2(module,target/module.name)
    shutil.copytree(project/'network/vendor',target/'vendor',dirs_exist_ok=True,ignore=shutil.ignore_patterns('__pycache__','*.pyc','tests'))
    version=''.join(sys.version.split()[0].split('.')[:2]);dll='python'+version+'.dll'
    for name in ['python.exe','python3.dll',dll,'vcruntime140.dll','vcruntime140_1.dll','LICENSE.txt']:
        if not(base/name).is_file():raise RuntimeError('Network runtime missing: '+str(base/name))
        shutil.copy2(base/name,runtime/name)
    shutil.copytree(base/'DLLs',runtime/'DLLs',dirs_exist_ok=True,ignore=shutil.ignore_patterns('*.pdb','tcl*','tk*'))
    stdlib=runtime/('python'+version+'.zip')
    with zipfile.ZipFile(stdlib,'w',zipfile.ZIP_DEFLATED) as z:
        for p in (base/'Lib').rglob('*'):
            rel=p.relative_to(base/'Lib')
            if not p.is_file() or any(x in ['site-packages','__pycache__','test','tests','idlelib','tkinter','turtledemo','ensurepip','venv'] for x in rel.parts) or p.suffix=='.pyc':continue
            z.write(p,rel.as_posix())
    packages=runtime/'Lib/site-packages';packages.mkdir(parents=True,exist_ok=True)
    for name in ['cryptography','cffi','pycparser']:
        shutil.copytree(base/'Lib/site-packages'/name,packages/name,dirs_exist_ok=True,ignore=shutil.ignore_patterns('__pycache__','*.pyc','tests'))
        for meta in (base/'Lib/site-packages').glob(name+'-*.dist-info'):shutil.copytree(meta,packages/meta.name,dirs_exist_ok=True)
    for p in (base/'Lib/site-packages').glob('_cffi_backend*.pyd'):shutil.copy2(p,packages/p.name)
    # Some configured CPython runtimes load a certificate rejection bundle beside ssl.py.
    # __file__ inside a zip cannot be opened by OpenSSL. Keep the unmodified SSL module
    # and its public PEM resources together on disk, preserving all trust/rejection policy.
    ssl_resources=[base/'Lib/ssl.py',*sorted((base/'Lib').glob('*.pem'))]
    for source in ssl_resources:shutil.copy2(source,runtime/'Lib'/source.name)
    (runtime/('python'+version+'._pth')).write_text('Lib\npython'+version+'.zip\n.\nDLLs\nLib/site-packages\n',encoding='utf8')
    runtime_version=subprocess.run([str(base/'python.exe'),'-c','import sys; print(sys.version.split()[0])'],check=True,capture_output=True,text=True).stdout.strip()
    receipt={'python':runtime_version,'source':'Configured CPython workspace runtime; Python Software Foundation license included','packages':{},'engine_sha256':hashlib.sha256((target/'engine.py').read_bytes()).hexdigest(),'h11':json.loads((target/'vendor/DEPENDENCY.json').read_text('utf8'))}
    receipt['protocols']=json.loads((target/'vendor/PROTOCOL_DEPENDENCIES.json').read_text('utf8'))
    receipt['modules_sha256']={p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in target.glob('*.py')}
    receipt['stdlib_ssl_resources_sha256']={p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in ssl_resources}
    for name in ['cryptography','cffi','pycparser']:
        receipt['packages'][name]=subprocess.run([str(base/'python.exe'),'-c','import importlib.metadata as m,sys; print(m.version(sys.argv[1]))',name],check=True,capture_output=True,text=True).stdout.strip()
    (target/'DEPENDENCIES.json').write_text(json.dumps(receipt,ensure_ascii=False,indent=2),encoding='utf8')
    return runtime/'python.exe'

if __name__=='__main__':
    root=Path(__file__).resolve().parent.parent
    print(bundle_network(root,root/'build/windows/LogLens'))
