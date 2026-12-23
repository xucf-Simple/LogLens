"""Assemble a self-contained Apple Silicon .app ZIP on any build host.

This does not sign/notarize the application or claim native Mac execution tests.
Publisher archives retain executable modes and internal links in the Mac ZIP.
Links are materialized only in the Windows staging tree for inspection.
"""
from pathlib import Path, PurePosixPath
import hashlib,json,os,plistlib,shutil,stat,struct,subprocess,tarfile,zipfile
from PIL import Image

ROOT=Path(__file__).resolve().parent.parent
VERSION='0.8.56'
LABEL=VERSION+'-mac-preview1'
OUT=ROOT/'build/macos-arm64'
CACHE=ROOT/'tools/macos'
DIST=ROOT/'dist'
APP=OUT/'LogLens.app'
CONTENTS=APP/'Contents'
RES=CONTENTS/'Resources'
MODES={}
LINKS={}
def detect_jdk():
    exe='javac.exe' if os.name=='nt' else 'javac'
    for candidate in [os.environ.get('LOGLENS_JDK'), 'D:/AndroidStudio/jbr', os.environ.get('JAVA_HOME')]:
        if candidate and (Path(candidate)/'bin'/exe).is_file():
            return Path(candidate)
    found=shutil.which('javac')
    if found:return Path(found).resolve().parent.parent
    return Path('D:/AndroidStudio/jbr')

JDK=detect_jdk()
JAVA=JDK/'bin'/('java.exe' if os.name=='nt' else 'java')
JAVAC=JDK/'bin'/('javac.exe' if os.name=='nt' else 'javac')

def run(*args):
    p=subprocess.run([str(a) for a in args],stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=180)
    value=p.stdout.decode('utf-8',errors='replace')
    if value.strip():print(value.strip(),flush=True)
    if p.returncode:raise RuntimeError('Command failed: '+str(args[0]))

def put(path,data,mode=0o644):
    path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(data);MODES[path]=mode

def copy(source,target,mode=0o644):put(target,source.read_bytes(),mode)

def safe_name(name):
    p=PurePosixPath(name)
    if p.is_absolute() or '..' in p.parts or '\\' in name:raise ValueError('Archive path boundary: '+name)
    return p

def extract_tar(path,target,prefix):
    with tarfile.open(path) as archive:
        members={m.name:m for m in archive.getmembers()}
        def content(member,depth=0):
            if depth>16:raise ValueError('Archive link cycle')
            if member.isfile():return archive.extractfile(member).read()
            if member.issym() or member.islnk():
                link=PurePosixPath(member.name).parent/PurePosixPath(member.linkname) if member.issym() else PurePosixPath(member.linkname)
                parts=[]
                if link.is_absolute():raise ValueError('Absolute dependency link')
                for part in link.parts:
                    if part=='..':
                        if not parts:raise ValueError('Escaping dependency link')
                        parts.pop()
                    elif part!='.':parts.append(part)
                name='/'.join(parts);safe_name(name)
                if not name.startswith(prefix):raise ValueError('Link outside component')
                return content(members[name],depth+1)
            raise ValueError('Unsupported archive member')
        for member in archive.getmembers():
            safe_name(member.name)
            if not member.name.startswith(prefix) or member.isdir():continue
            relative=member.name[len(prefix):]
            if not relative:continue
            if path.name.startswith('jbr_jcef'):
                # Skip unused legacy x86_64 JOGL dylibs bundled upstream in JBR-JCEF; LogLens uses native windowed JCEF.
                if relative.startswith('Contents/Home/lib/') and relative.rsplit('/',1)[-1] in (
                    'libgluegen_rt.dylib','libjogl_desktop.dylib','libjogl_mobile.dylib',
                    'libnativewindow_awt.dylib','libnativewindow_macosx.dylib','libnewt_head.dylib'):
                    continue
            if path.name.startswith('cpython'):
                # Runtime only: no pip/bootstrap tools or unused Windows launchers.
                if relative.startswith('lib/python3.12/site-packages/') or relative.endswith(('.exe','.dll','.pyd')):continue
                if relative.startswith('bin/') and not relative.startswith(('bin/python3.12','bin/python3','bin/python')):continue
            put(target/relative,content(member),0o755 if member.mode&0o111 else 0o644)
            if member.issym():LINKS[target/relative]=member.linkname
            elif member.islnk():
                import posixpath
                LINKS[target/relative]=posixpath.relpath(member.linkname,str(PurePosixPath(member.name).parent))

def unzip(path,target):
    with zipfile.ZipFile(path) as archive:
        assert archive.testzip() is None
        for e in archive.infolist():
            safe_name(e.filename)
            if not e.is_dir():put(target/e.filename,archive.read(e),0o755 if (e.external_attr>>16)&0o111 else 0o644)

def macho_arm_min(data):
    """Return the minimum macOS version for the ARM64 slice; reject Intel-only tools."""
    if data[:4]==b'\xca\xfe\xba\xbe':
        count=struct.unpack_from('>I',data,4)[0]
        for i in range(count):
            cpu,sub,offset,size,align=struct.unpack_from('>IIIII',data,8+20*i)
            if cpu==0x100000c:return macho_arm_min(data[offset:offset+size])
        raise ValueError('Fat Mach-O lacks ARM64')
    if data[:4]!=b'\xcf\xfa\xed\xfe':raise ValueError('Not a 64-bit little-endian Mach-O')
    cpu,sub,kind,ncmds=struct.unpack_from('<IIII',data,4)
    if cpu!=0x100000c:raise ValueError('Mach-O lacks ARM64')
    offset=32;minimum=(0,0,0)
    for i in range(ncmds):
        command,size=struct.unpack_from('<II',data,offset)
        if command==0x32:
            platform,version=struct.unpack_from('<II',data,offset+8)
            if platform==1:minimum=max(minimum,(version>>16,(version>>8)&255,version&255))
        elif command==0x24:
            version=struct.unpack_from('<I',data,offset+8)[0];minimum=max(minimum,(version>>16,(version>>8)&255,version&255))
        if size<8:raise ValueError('Invalid Mach-O command')
        offset+=size
    return minimum

def write_zip(path,files,base):
    with zipfile.ZipFile(path,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as archive:
        for source in sorted(files):
            name=source.relative_to(base).as_posix();safe_name(name)
            info=zipfile.ZipInfo(name);info.create_system=3;info.compress_type=zipfile.ZIP_DEFLATED
            info.external_attr=((stat.S_IFLNK|0o777) if source in LINKS else (stat.S_IFREG|MODES.get(source,0o644)))<<16
            archive.writestr(info,LINKS[source].encode('utf-8') if source in LINKS else source.read_bytes())

def main():
    assert not APP.exists(),'Use a fresh staging directory; do not mix releases'
    deps=json.loads((CACHE/'DEPENDENCIES.json').read_text('utf-8'))
    for d in deps:assert hashlib.sha256((CACHE/d['file']).read_bytes()).hexdigest()==d['sha256'],d['file']
    CONTENTS.mkdir(parents=True);RES.mkdir();(CONTENTS/'MacOS').mkdir()
    print('Verified all Mac dependency digests',flush=True)
    from fetch_jcef import ensure_archive as ensure_jcef_archive
    jcef_mac=ensure_jcef_archive('osx-aarch64')
    extract_tar(jcef_mac,CONTENTS/'runtime','jbr_jcef-21.0.13.1-osx-aarch64-b1163.136/')
    extract_tar(next(CACHE.glob('cpython*.tar.gz')),RES/'network/runtime','python/')
    extract_tar(next(CACHE.glob('scrcpy*.tar.gz')),RES/'media/capture','scrcpy-macos-aarch64-v5.0.1/')
    copy(RES/'media/capture/adb',RES/'adb/adb',0o755)
    unzip(CACHE/'go-ios-mac.zip',RES/'ios');MODES[RES/'ios/ios']=0o755
    unzip(CACHE/'go-ios-legacy-mac.zip',RES/'ios/legacy');MODES[RES/'ios/legacy/ios']=0o755
    unzip(CACHE/'aapt2-9.5.1-16666295-osx.jar',RES/'aapt2');MODES[RES/'aapt2/aapt2']=0o755
    packages=RES/'network/runtime/lib/python3.12/site-packages'
    for pattern in ('cryptography*.whl','cffi*.whl','pycparser*.whl','certifi*.whl'):unzip(next(CACHE.glob(pattern)),packages)
    with zipfile.ZipFile(next(CACHE.glob('imageio_ffmpeg*.whl'))) as wheel:
        binary=next(n for n in wheel.namelist() if '/binaries/ffmpeg-' in n and not n.endswith('.md'))
        put(RES/'media/ffmpeg',wheel.read(binary),0o755)
        for n in wheel.namelist():
            if 'LICENSE' in n.upper() or n.endswith('METADATA'):put(RES/'licenses/imageio-ffmpeg'/n.replace('/','_'),wheel.read(n))
    for source in (ROOT/'network').glob('*.py'):
        if not source.name.startswith('test_'):copy(source,RES/'network'/source.name)
    for source in (ROOT/'network/vendor').rglob('*'):
        if source.is_file() and '__pycache__' not in source.parts and source.suffix!='.pyc':copy(source,RES/'network/vendor'/source.relative_to(ROOT/'network/vendor'))
    for source in (ROOT/'xmind').rglob('*'):
        if source.is_file() and '__pycache__' not in source.parts and source.suffix!='.pyc' and not source.name.startswith('test_'):copy(source,RES/'xmind'/source.relative_to(ROOT/'xmind'))
    for source,target in [('LogLens',CONTENTS/'MacOS/LogLens'),('RecordingBridge',RES/'media/RecordingBridge'),('recording_bridge.py',RES/'media/recording_bridge.py')]:copy(ROOT/'desktop/macos'/source,target,0o755 if source!='recording_bridge.py' else 0o644)
    print('Bundled Java, Python, network dependencies, device and recording tools',flush=True)

    # Compile into an isolated directory, preserving the already shipped Windows JAR.
    classes=OUT/'classes';classes.mkdir()
    sources=list((ROOT/'common/src').rglob('*.java'))+list((ROOT/'desktop/src').rglob('*.java'))
    from fetch_terminal import terminal_dependencies,terminal_notices
    terminal_jars=terminal_dependencies(ROOT/'build')
    sep=os.pathsep;cp=sep.join(str(p) for p in [ROOT/'tools/flatlaf.jar',ROOT/'tools/zxing/core-3.5.4.jar',ROOT/'build/r8.jar',*terminal_jars])
    for item in terminal_jars:copy(item,RES/'app/terminal'/item.name)
    for item in terminal_notices(ROOT/'build'):copy(item,RES/'app/terminal/licenses'/item.name)
    run(JAVAC,'-J-Duser.language=en','--release','8','-encoding','UTF-8','-d',classes,'-cp',cp,*sources)
    portable=ROOT/f'dist/LogLens-{VERSION}-Windows-x64-Portable.zip'
    with zipfile.ZipFile(portable) as payload:
        jar_name=next(n for n in payload.namelist() if n.endswith('app/loglens.jar'))
        put(OUT/'base.jar',payload.read(jar_name))
        copy(ROOT/'build/r8.jar',RES/'app/r8.jar')
    with zipfile.ZipFile(OUT/'base.jar') as base,zipfile.ZipFile(RES/'app/loglens.jar','w',zipfile.ZIP_DEFLATED) as jar:
        replacements={p.relative_to(classes).as_posix():p for p in classes.rglob('*.class')}
        version_resource=classes/'META-INF/loglens-version.txt';version_resource.parent.mkdir(parents=True,exist_ok=True);version_resource.write_text(LABEL+'\n',encoding='utf-8')
        replacements['META-INF/loglens-version.txt']=version_resource
        for info in base.infolist():
            if info.filename not in replacements:jar.writestr(info,base.read(info))
        for name,source in replacements.items():jar.writestr(name,source.read_bytes())
    print('Compiled Mac-aware application with preserved resources',flush=True)

    copy(ROOT/'build/loglens-icon.png',RES/'icon.png')
    import uuid
    put(RES/'.loglens-install-id',uuid.uuid4().hex.encode('utf-8'))
    with Image.open(RES/'icon.png') as icon:icon.save(RES/'LogLens.icns',format='ICNS')
    for name in ('THIRD_PARTY.md','docs/MACOS.md','docs/THROTTLE_PRESET_REFERENCE.md'):
        copy(ROOT/name,RES/'licenses'/Path(name).name)
    copy(ROOT/'tools/scrcpy/SOURCES.md',RES/'licenses/scrcpy-SOURCES.md')
    for source in (ROOT/'tools/scrcpy').glob('LICENSE*'):copy(source,RES/'licenses'/source.name)
    copy(ROOT/'tools/ios/LICENSE',RES/'licenses/go-ios-LICENSE')
    copy(CACHE/'DEPENDENCIES.json',RES/'licenses/MACOS_DEPENDENCIES.json')

    # Structural validation is honest about host-only execution.
    native=[];minimum=(12,0,0)
    for p in APP.rglob('*'):
        if not p.is_file():continue
        data=p.read_bytes()
        if data[:4] in (b'\xcf\xfa\xed\xfe',b'\xca\xfe\xba\xbe'):
            version=macho_arm_min(data)
            # The latest go-ios requires macOS 26; older hosts use the bundled
            # legacy service instead. Do not impose that optional tool's OS on Android/network use.
            if p!=RES/'ios/ios':minimum=max(minimum,version)
            native.append({'file':p.relative_to(APP).as_posix(),'minimumMacOS':'.'.join(map(str,version))})
        assert p.suffix.lower() not in ('.exe','.dll','.pyd'),str(p)
    assert len(native)>30
    required=[CONTENTS/'runtime/Contents/Home/bin/java',CONTENTS/'runtime/Contents/Frameworks/jcef Helper.app/Contents/MacOS/jcef Helper',RES/'network/runtime/bin/python3',RES/'adb/adb',RES/'media/ffmpeg',RES/'media/capture/scrcpy',RES/'ios/ios',RES/'aapt2/aapt2']
    for p in required:
        assert p.is_file() and p.stat().st_size>4096,p
        assert MODES.get(p,0)&0o111,p
        macho_arm_min(p.read_bytes())
    libjcef=CONTENTS/'runtime/Contents/Home/lib/libjcef.dylib'
    assert libjcef.is_file() and libjcef.stat().st_size>4096,libjcef
    macho_arm_min(libjcef.read_bytes())
    min_string='.'.join(map(str,minimum))
    plist={'CFBundleName':'LogLens','CFBundleDisplayName':'日志镜 · LogLens','CFBundleIdentifier':'com.loglens.desktop','CFBundlePackageType':'APPL','CFBundleExecutable':'LogLens','CFBundleIconFile':'LogLens.icns','CFBundleVersion':VERSION,'CFBundleShortVersionString':VERSION,'LSMinimumSystemVersion':min_string,'NSHighResolutionCapable':True,'LSArchitecturePriority':['arm64'],
        'CFBundleURLTypes':[{'CFBundleURLName':'com.loglens.desktop.url','CFBundleURLSchemes':['loglens']}],
        'CFBundleDocumentTypes':[
            {'CFBundleTypeName':'JSON Document','CFBundleTypeRole':'Editor','LSHandlerRank':'Alternate','CFBundleTypeExtensions':['json','jsonc']},
            {'CFBundleTypeName':'HTTP / API Request','CFBundleTypeRole':'Editor','LSHandlerRank':'Alternate','CFBundleTypeExtensions':['http','rest','curl','har']},
            {'CFBundleTypeName':'Notes & Text Document','CFBundleTypeRole':'Editor','LSHandlerRank':'Alternate','CFBundleTypeExtensions':['md','markdown','txt','docx','html','htm','py','java','kt','js','ts','sh','xml','yaml','yml','log']},
            {'CFBundleTypeName':'Xmind Mind Map','CFBundleTypeRole':'Editor','LSHandlerRank':'Alternate','CFBundleTypeExtensions':['xmind']}
        ]}
    put(CONTENTS/'Info.plist',plistlib.dumps(plist));put(CONTENTS/'PkgInfo',b'APPL????')
    copy(ROOT/'docs/MACOS.md',OUT/'使用说明.txt')
    validation={'result':'PASS','version':LABEL,'architecture':'arm64','minimumMacOS':min_string,'nativeBinaryArchitectureChecks':len(native),'nativeBinaries':native,'dependencyDigestsVerified':True,'macExecutionTested':False,'signed':False,'notarized':False,'windowsInstalledAppModified':False}
    put(OUT/'validation.json',json.dumps(validation,ensure_ascii=False,indent=2).encode())
    receipt={'version':LABEL,'dependencies':deps,'limits':['Windows-host assembly; native Mac launch and device tests pending','Unsigned and not notarized','API key persistence unavailable on Mac preview; session only'],'validation':validation,'payload':[]}
    for p in sorted(APP.rglob('*')):
        if p.is_file():
            content=LINKS[p].encode('utf-8') if p in LINKS else p.read_bytes()
            entry={'file':p.relative_to(OUT).as_posix(),'bytes':len(content),'sha256':hashlib.sha256(content).hexdigest(),'mode':oct(0o777 if p in LINKS else MODES.get(p,0o644))}
            if p in LINKS:entry.update(type='symlink',target=LINKS[p],resolvedContentSha256=hashlib.sha256(p.read_bytes()).hexdigest())
            receipt['payload'].append(entry)
    package=DIST/f'LogLens-{LABEL}-macOS-arm64.zip'
    write_zip(package,[p for p in APP.rglob('*') if p.is_file()]+[OUT/'使用说明.txt',OUT/'validation.json'],OUT)
    with zipfile.ZipFile(package) as archive:
        assert archive.testzip() is None
        for p in required+[CONTENTS/'MacOS/LogLens',RES/'media/RecordingBridge']:
            entry=archive.getinfo(p.relative_to(OUT).as_posix());assert (entry.external_attr>>16)&0o111
        for p in receipt['payload']:assert hashlib.sha256(archive.read(p['file'])).hexdigest()==p['sha256']
        for p in receipt['payload']:
            if p.get('type')=='symlink':assert stat.S_ISLNK(archive.getinfo(p['file']).external_attr>>16)
    receipt['package']={'file':package.name,'bytes':package.stat().st_size,'sha256':hashlib.sha256(package.read_bytes()).hexdigest()}
    (DIST/f'LogLens-{LABEL}-MACOS_MANIFEST.json').write_text(json.dumps(receipt,ensure_ascii=False,indent=2),'utf-8')
    (DIST/(package.name+'.sha256')).write_text(receipt['package']['sha256']+'  '+package.name+'\n','utf-8')
    print('PASS Mac ZIP hashes, permissions, app structure and ARM64 native components:',len(receipt['payload']),'files; minimum macOS',min_string,flush=True)
    print(package,flush=True)

if __name__=='__main__':main()
