"""Reproducible local Windows + Android build. No IDE or target application execution."""
from pathlib import Path
import subprocess,os,shutil,zipfile,secrets,hashlib,json,sys
sys.stdout.reconfigure(encoding='utf-8',errors='replace')
ROOT=Path(__file__).resolve().parent.parent
os.chdir(ROOT)
def detect_jdk():
    for candidate in [os.environ.get('LOGLENS_JDK'), 'D:/AndroidStudio/jbr', os.environ.get('JAVA_HOME')]:
        if candidate and (Path(candidate)/'bin/javac.exe').is_file():
            return Path(candidate)
    found=shutil.which('javac')
    if found:return Path(found).resolve().parent.parent
    return Path('D:/AndroidStudio/jbr')

def detect_r8():
    for candidate in [os.environ.get('LOGLENS_R8'), str(JDK.parent/'plugins/android/lib/r8.jar'), 'D:/AndroidStudio/plugins/android/lib/r8.jar']:
        if candidate and Path(candidate).is_file():
            return Path(candidate)
    return Path(os.environ.get('LOGLENS_R8','D:/AndroidStudio/plugins/android/lib/r8.jar'))

def detect_adb():
    candidates=[os.environ.get('LOGLENS_ADB'),'D:/adb/platform-tools-latest-windows/platform-tools']
    for env_key in ('ANDROID_HOME','ANDROID_SDK_ROOT'):
        val=os.environ.get(env_key)
        if val:candidates.append(str(Path(val)/'platform-tools'))
    for candidate in candidates:
        if candidate and (Path(candidate)/'adb.exe').is_file():
            return Path(candidate)
    found=shutil.which('adb')
    if found:return Path(found).resolve().parent
    return Path('D:/adb/platform-tools-latest-windows/platform-tools')

JDK=detect_jdk()
JAVA=JDK/'bin/java.exe';JAVAC=JDK/'bin/javac.exe';JAR=JDK/'bin/jar.exe'
BUILD=ROOT/'build';TOOLS=ROOT/'tools';DIST=ROOT/'dist'
def run(*args,env=None):
    result=subprocess.run([str(x) for x in args],env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=180)
    value=result.stdout.decode('utf8',errors='replace')
    if value.strip():print(value.strip(),flush=True)
    if result.returncode:raise SystemExit('Build failed: '+str(args[0]))
def compile_java(dest,files,cp=None):
    dest.mkdir(parents=True,exist_ok=True)
    # Only discard generated class files inside this project's build folder.
    if BUILD.resolve() not in dest.resolve().parents:raise SystemExit('Invalid class output boundary')
    for old in dest.rglob('*.class'):
        if BUILD.resolve() not in old.resolve().parents:raise SystemExit('Invalid class file boundary')
        old.unlink()
    args=[JAVAC,'-J-Duser.language=en','-J-Dfile.encoding=UTF-8','-J-Dsun.stderr.encoding=UTF-8','--release','8','-Xlint:-options','-encoding','UTF-8','-d',dest]
    if cp:args+=['-cp',cp]
    run(*args,*files)
def jar(dest,source,main=None):
    args=[JAR,'--create','--file',dest]
    if main:args+=['--main-class',main]
    run(*args,'-C',source,'.')
for p in [BUILD,DIST,BUILD/'desktop-classes',BUILD/'common-classes',BUILD/'android-classes',BUILD/'android-res',BUILD/'dex',BUILD/'signing']:p.mkdir(parents=True,exist_ok=True)
VERSION='0.8.56'
ANDROID_VERSION='0.3.10'
recording_encoder=TOOLS/'ffmpeg/ffmpeg.exe'
recording_receipt=json.loads((TOOLS/'ffmpeg/DEPENDENCY.json').read_text('utf8'))
if hashlib.sha256(recording_encoder.read_bytes()).hexdigest()!=recording_receipt['binary_sha256']:raise SystemExit('Recording encoder checksum mismatch; run tools/fetch_recording_tools.py')
capture_receipt=json.loads((TOOLS/'scrcpy/DEPENDENCY.json').read_text('utf8'))
for name,digest in capture_receipt['files'].items():
    if hashlib.sha256((TOOLS/'scrcpy'/name).read_bytes()).hexdigest()!=digest:raise SystemExit('Capture component checksum mismatch: '+name)
import math
from PIL import Image, ImageDraw
def _squircle_mask(size, power=4.6, inset=0.0):
    ss=size*4; mask=Image.new('L',(ss,ss),0); half=ss/2.0; r=half-inset*4.0
    pts=[(half+r*math.copysign(abs(math.cos(2.0*math.pi*i/360))**(2.0/power),math.cos(2.0*math.pi*i/360)),
          half+r*math.copysign(abs(math.sin(2.0*math.pi*i/360))**(2.0/power),math.sin(2.0*math.pi*i/360))) for i in range(360)]
    ImageDraw.Draw(mask).polygon(pts,fill=255)
    return mask.resize((size,size),Image.Resampling.LANCZOS)
with Image.open(ROOT/'assets/branding/loglens-icon-source.jpg') as original:
    original=original.convert('RGBA')
    side=min(original.size)
    left=(original.width-side)//2
    top=(original.height-side)//2
    artwork=original.crop((left,top,left+side,top+side)).resize((512,512),Image.Resampling.LANCZOS)
    mask=_squircle_mask(512,4.6,2.0)
    inner=_squircle_mask(512,4.6,5.5)
    rim=Image.new('RGBA',(512,512),(0,0,0,0))
    rp,mp,ip=rim.load(),mask.load(),inner.load()
    for y in range(512):
        for x in range(512):
            diff=mp[x,y]-ip[x,y]
            if diff>0:rp[x,y]=(148,163,184,int(diff*0.28))
    app_icon=Image.new('RGBA',(512,512),(0,0,0,0))
    app_icon.paste(artwork,(0,0),mask)
    app_icon=Image.alpha_composite(app_icon,rim)
app_icon.save(BUILD/'loglens-icon.png')
app_icon.save(BUILD/'loglens.ico',format='ICO',sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])
android_icon=ROOT/'android/res/drawable-nodpi/ic_logo.png'
android_icon.parent.mkdir(parents=True,exist_ok=True)
app_icon.save(android_icon)
common=list((ROOT/'common/src').rglob('*.java'));compile_java(BUILD/'common-classes',common)
ref_proto=JDK.parent/'plugins/android/lib/logcat-proto.jar'
ref_runtime=JDK.parent/'lib/intellij.libraries.protobuf.jar'
core_tests=[p for p in (ROOT/'common/test').glob('*.java') if p.name!='ProtocolReferenceTest.java']
compile_java(BUILD/'test-classes',core_tests,str(BUILD/'common-classes'))
run(JAVA,'-cp',str(BUILD/'common-classes')+';'+str(BUILD/'test-classes'),'CoreTest')
if ref_proto.exists() and ref_runtime.exists():
    ref_cp=str(BUILD/'common-classes')+';'+str(ref_proto)+';'+str(ref_runtime)
    compile_java(BUILD/'reference-tests',[ROOT/'common/test/ProtocolReferenceTest.java'],ref_cp)
    run(JAVA,'--add-opens=java.base/java.time=ALL-UNNAMED','-cp',str(BUILD/'common-classes')+';'+str(BUILD/'reference-tests')+';'+str(JDK.parent/'lib/*')+';'+str(JDK.parent/'plugins/android/lib/*'),'ProtocolReferenceTest')

from fetch_terminal import terminal_dependencies,terminal_notices
terminal_jars=terminal_dependencies(BUILD)
qr_dependency=TOOLS/'zxing/core-3.5.4.jar'
qr_receipt=json.loads((TOOLS/'zxing/DEPENDENCY.json').read_text('utf8'))
if hashlib.sha256(qr_dependency.read_bytes()).hexdigest()!=qr_receipt['sha256']:raise SystemExit('QR dependency checksum mismatch; run tools/fetch_qr.py')
compile_java(BUILD/'desktop-classes',list((ROOT/'desktop/src').rglob('*.java')),str(BUILD/'common-classes')+';'+str(TOOLS/'flatlaf.jar')+';'+str(qr_dependency)+';'+str(JDK.parent/'plugins/android/lib/r8.jar')+';'+';'.join(map(str,terminal_jars)))
for p in (BUILD/'common-classes').rglob('*.class'):
    target=BUILD/'desktop-classes'/p.relative_to(BUILD/'common-classes');target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(p,target)
with zipfile.ZipFile(TOOLS/'flatlaf.jar') as z:
    for entry in z.infolist():
        if entry.is_dir() or entry.filename.startswith('META-INF/') or entry.filename=='module-info.class':continue
        target=BUILD/'desktop-classes'/entry.filename
        if (BUILD/'desktop-classes').resolve() not in target.resolve().parents:raise SystemExit('Invalid dependency archive path')
        target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(z.read(entry))
(BUILD/'desktop-classes/META-INF').mkdir(exist_ok=True)
with zipfile.ZipFile(TOOLS/'flatlaf.jar') as z:
    for name in ['META-INF/LICENSE','META-INF/NOTICE']:
        if name in z.namelist():(BUILD/'desktop-classes/META-INF'/('flatlaf-'+name.split('/')[-1])).write_bytes(z.read(name))
with zipfile.ZipFile(qr_dependency) as z:
    for entry in z.infolist():
        if entry.is_dir() or not entry.filename.startswith('com/google/zxing/') or not entry.filename.endswith('.class'):continue
        target=BUILD/'desktop-classes'/entry.filename
        if (BUILD/'desktop-classes').resolve() not in target.resolve().parents:raise SystemExit('Invalid QR archive path')
        target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(z.read(entry))
shutil.copy2(TOOLS/'zxing/LICENSE',BUILD/'desktop-classes/META-INF/zxing-LICENSE')
(BUILD/'desktop-classes/META-INF/loglens-version.txt').write_text(VERSION+'\n',encoding='utf8')
from build_analytics_help import bundle as bundle_analytics_help
print('Bundled complete offline analytics guide:',bundle_analytics_help(ROOT/'docs/ANALYTICS_GUIDE.md',BUILD/'desktop-classes'),flush=True)
manifest_file=BUILD/'desktop.mf';manifest_file.write_text('Manifest-Version: 1.0\nMain-Class: com.loglens.desktop.Desktop\nClass-Path: r8.jar '+' '.join('terminal/'+p.name for p in terminal_jars)+'\n\n',encoding='utf8')
run(JAR,'--create','--file',BUILD/'loglens.jar','--manifest',manifest_file,'-C',BUILD/'desktop-classes','.')
shutil.copy2(JDK.parent/'plugins/android/lib/r8.jar',BUILD/'r8.jar')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-jar',BUILD/'loglens.jar','--qa',BUILD/'windows-ui-preview.png')
compile_java(BUILD/'desktop-tests',list((ROOT/'desktop/test').glob('*.java')),str(BUILD/'loglens.jar'))
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.TerminalWorkspaceTest',BUILD/'terminal-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.LogAiTest',BUILD/'longcat-preview')

run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:winexe','/reference:System.Security.dll','/out:'+str(BUILD/'LogLensSecrets.exe'),ROOT/'desktop/Secrets.cs')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.TranslationTest',BUILD/'translation-preview',BUILD/'LogLensSecrets.exe')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.StableLogViewTest',BUILD/'stable-log-view-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.LogStabilityAcceptanceTest',BUILD/'log-stability-acceptance-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.StorageMigrationTest',BUILD/'storage-migration-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonEditorFeaturesTest',BUILD/'json-structure-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonWorkspaceTest',BUILD/'json-workspace-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonTabSwitchTest',BUILD/'json-tab-switch-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ThrottlePresetTest',BUILD/'throttle-presets-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ThrottleReferenceTest',BUILD/'throttle-reference-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonSaveFolderTest',BUILD/'json-save-folder-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ApiUndoTest')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonDataToolsTest',BUILD/'json-tools-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonCommentsTest',BUILD/'json-comments-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.QrGeneratorTest',BUILD/'qr-generator-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ToolOrderTest',BUILD/'tool-order-preview')
run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:exe','/out:'+str(BUILD/'FakeDeepLinkAdb.exe'),ROOT/'desktop/test/FakeDeepLinkAdb.cs')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DeepLinkTest',BUILD/'FakeDeepLinkAdb.exe',BUILD/'deeplink-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.QrDeviceJumpTest',BUILD/'FakeDeepLinkAdb.exe',BUILD/'qr-device-jump-preview')
from PIL import Image
Image.new('RGB',(24,48),'#191a1c').save(BUILD/'fake-screen.png')
run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:exe','/out:'+str(BUILD/'FakeAdb.exe'),ROOT/'desktop/test/FakeAdb.cs')
run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:exe','/out:'+str(BUILD/'FakeReconnectAdb.exe'),ROOT/'desktop/test/FakeReconnectAdb.cs')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionTest',BUILD/'FakeAdb.exe')
run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:exe','/out:'+str(BUILD/'DelayedClearFixture.exe'),ROOT/'desktop/test/DelayedClearFixture.cs')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.InstantClearTest',BUILD/'DelayedClearFixture.exe',BUILD/'instant-clear-validation.json')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ClearFollowTest',BUILD/'FakeAdb.exe')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.FeatureTest',BUILD/'feature-fixtures')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ScrollTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.BottomFollowTest',BUILD/'bottom-follow-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.VerticalEasingTest',BUILD/'vertical-easing-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SearchColorsTest',BUILD/'search-colors-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.WrapAnchorTest',BUILD/'wrap-anchor-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DeviceIconTest',BUILD/'device-icons-preview')
run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:exe','/out:'+str(BUILD/'FakeScreenshotAdb.exe'),ROOT/'desktop/test/FakeScreenshotAdb.cs')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ScreenshotSpeedTest',BUILD/'FakeScreenshotAdb.exe',BUILD/'screenshot-speed-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ScreenshotEditorTest',BUILD/'screenshot-editor-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DiagnosticBundleTest',BUILD/'diagnostic-bundle-preview',BUILD/'FakeScreenshotAdb.exe')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DevicePickerTest',BUILD/'device-picker-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.CompactFooterTest',BUILD/'compact-footer-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.FilterCasePolicyTest',BUILD/'filter-case-policy-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.LiveFollowLayoutTest',BUILD/'live-follow-layout-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ApiFindHighlightTest',BUILD/'api-find-highlight-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.CrossDeviceCaptureTest',BUILD/'FakeAdb.exe',BUILD/'cross-device-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DragSelectionTest',BUILD/'drag-selection-preview',BUILD/'FakeAdb.exe')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ReconnectStableTest',BUILD/'FakeReconnectAdb.exe',BUILD/'reconnect-stable-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Xms64m','-Xmx1024m','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.MemorySharingTest','baseline',BUILD/'memory-sharing-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Xms64m','-Xmx1024m','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.MemorySharingTest','shared',BUILD/'memory-sharing-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.MultiSessionMemoryTest',BUILD/'FakeAdb.exe',BUILD/'multi-session-memory-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Xms64m','-Xmx1024m','-XX:MinHeapFreeRatio=10','-XX:MaxHeapFreeRatio=20','-XX:G1PeriodicGCInterval=1000','-XX:+G1PeriodicGCInvokesConcurrent','-XX:+UseStringDeduplication','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.MemoryReturnTest',BUILD/'memory-sharing-preview/return-policy.json','1000')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DetailsFollowTest',BUILD/'details-follow-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DetailOverlayJsonTest',BUILD/'detail-overlay-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.UxUpgradesTest',BUILD/'ux-upgrades-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ApplicationVersionTest',BUILD/'application-version-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.HeaderActionsTest',BUILD/'compact-header-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.PackageCopyTest',BUILD/'package-copy-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.LocalizationTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.RenderingTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionResponsivenessTest',BUILD/'session-responsive-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SearchNavigationTest',BUILD/'search-navigation-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.TailWindowTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.BannerStabilityTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.EnterSeparatorTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.UsabilityTest',BUILD/'usability-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.FilterHistoryTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.InputComfortTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.RenderingBenchmark')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.LightWorkspaceTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SettingsThemeTest',BUILD/'settings-theme-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.OnboardingSyncTest',BUILD/'onboarding-sync-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ChecklistAndNotesTest',BUILD/'checklist-notes-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ExternalOpenTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.WebViewInspectorTest',BUILD/'webview-inspector-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.WindowDisplayGuardTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.FavoriteSessionTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.WorkspacePolishTest',BUILD/'workspace-polish-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionSlotsTest',BUILD/'session-five-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionFlyoutTest',BUILD/'session-flyout-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.HiddenTabHitTest',BUILD/'hidden-tab-hit-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionHistoryTest',BUILD/'session-history-preview')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionDeleteTest',BUILD/'session-delete-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(ROOT),'-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.NavigationProjectsTest',BUILD/'navigation-projects-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(ROOT),'-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ToolActivityTest',BUILD/'tool-activity-preview')
run(JAVA,'-Djava.awt.headless=false','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SearchResponsivenessTest',BUILD/'search-responsiveness-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.RecentSessionTest')
run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:exe','/out:'+str(BUILD/'FakeRecordingAdb.exe'),ROOT/'desktop/test/FakeRecordingAdb.cs')
run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:winexe','/out:'+str(BUILD/'RecordingBridge.exe'),ROOT/'desktop/RecordingBridge.cs')
run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:exe','/out:'+str(BUILD/'FakeRecorder.exe'),ROOT/'desktop/test/FakeRecorder.cs')
run(recording_encoder,'-hide_banner','-loglevel','error','-y','-f','lavfi','-i','testsrc2=size=320x240:rate=1:duration=3','-c:v','libx264','-profile:v','baseline','-pix_fmt','yuv420p',BUILD/'fake-recording.mp4')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ScreenRecordingTest',BUILD/'FakeRecordingAdb.exe')
run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:exe','/out:'+str(BUILD/'FakeIos.exe'),ROOT/'desktop/test/FakeIos.cs')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.IosTest',BUILD/'FakeIos.exe')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.BackgroundCaptureTest',BUILD/'FakeAdb.exe',BUILD/'FakeIos.exe',BUILD/'background-capture-validation.json')
# Management transports are fixtures; no user app is installed, stopped or removed in tests.
import plistlib
fixtures=BUILD/'application-fixtures';fixtures.mkdir(exist_ok=True)
info={'CFBundleIdentifier':'com.example.fixture','CFBundleDisplayName':'日志测试 🎱','CFBundleName':'Fixture','CFBundleExecutable':'Fixture','CFBundleShortVersionString':'2.4','CFBundleVersion':'24','UITestOnly':[True,False,4.5,{'x':'long'}]}
for name,fmt in [('xml',plistlib.FMT_XML),('binary',plistlib.FMT_BINARY)]:
    with zipfile.ZipFile(fixtures/(name+'.ipa'),'w') as z:z.writestr('Payload/Fixture.app/Info.plist',plistlib.dumps(info,fmt=fmt))
with zipfile.ZipFile(fixtures/'bad.ipa','w') as z:z.writestr('README','not a package')
(fixtures/'AndroidManifest.xml').write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.loglens.app" android:versionName="test" android:versionCode="1"><uses-sdk android:minSdkVersion="26"/><application android:label="日志测试"/></manifest>',encoding='utf8')
run(TOOLS/'aapt2/aapt2.exe','link','-o',fixtures/'sample.apk','--manifest',fixtures/'AndroidManifest.xml','-I',TOOLS/'android-api.jar')
run('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe','/nologo','/target:exe','/out:'+str(BUILD/'FakeApplications.exe'),ROOT/'desktop/test/FakeApplications.cs')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ApplicationToolsTest',BUILD/'FakeApplications.exe',fixtures,fixtures/'sample.apk')
run(JAVA,'-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.AppRestartViewTest',BUILD/'FakeApplications.exe',BUILD/'app-restart-view-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-jar',BUILD/'loglens.jar','--reference-preview',BUILD/'reference-ui-preview.png')


if '--windows-only' not in sys.argv:
    deps=[TOOLS/('shizuku-'+n+'.jar') for n in ['api','provider','aidl','shared']]+[TOOLS/'annotation.jar']
    cp=';'.join(str(p) for p in [BUILD/'common-classes',TOOLS/'android-api.jar']+deps)
    compile_java(BUILD/'android-classes',list((ROOT/'android/src').rglob('*.java')),cp)
    for p in (BUILD/'common-classes').rglob('*.class'):
        target=BUILD/'android-classes'/p.relative_to(BUILD/'common-classes');target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(p,target)
    jar(BUILD/'android-classes.jar',BUILD/'android-classes')
    run(TOOLS/'aapt2/aapt2.exe','compile','--dir','android/res','-o','build/android-res/resources.zip')
    run(TOOLS/'aapt2/aapt2.exe','link','-o','build/android-resource.apk','--manifest','android/AndroidManifest.xml','-I','tools/android-api.jar','--auto-add-overlay','build/android-res/resources.zip')
    r8=detect_r8()
    if not(BUILD/'java-base/java.base/java/lang/Object.class').exists():
        run(JDK/'bin/jimage.exe','extract','--dir',BUILD/'java-base','--include','glob:**/java.base/**',JDK/'lib/modules')
    jar(BUILD/'java-base-library.jar',BUILD/'java-base/java.base')
    run(JAVA,'-cp',r8,'com.android.tools.r8.D8','--release','--min-api','26','--lib',TOOLS/'android-api.jar','--lib',BUILD/'java-base-library.jar','--output',BUILD/'dex',BUILD/'android-classes.jar',*deps)
    shutil.copy2(BUILD/'android-resource.apk',BUILD/'android-unsigned.apk')
    with zipfile.ZipFile(BUILD/'android-unsigned.apk','a',zipfile.ZIP_DEFLATED) as z:
        for p in (BUILD/'dex').glob('classes*.dex'):z.write(p,p.name)
        for p in (ROOT/'android/assets').glob('*'):z.write(p,'assets/'+p.name)
    key=BUILD/'signing/loglens.p12';password_file=BUILD/'signing/password.txt'
    if not key.exists():
        password=secrets.token_urlsafe(28);password_file.write_text(password,encoding='utf8')
        env=os.environ.copy();env['LOGLENS_SIGNING_PASSWORD']=password
        run(JDK/'bin/keytool.exe','-genkeypair','-alias','loglens','-keyalg','RSA','-keysize','3072','-validity','3650','-storetype','PKCS12','-keystore',key,'-storepass:env','LOGLENS_SIGNING_PASSWORD','-dname','CN=LogLens Local Build, O=LogLens',env=env)
    compile_java(BUILD/'sign-tools',[TOOLS/'SignApk.java'],str(TOOLS/'apksig.jar'))
    signcp=str(BUILD/'sign-tools')+';'+str(TOOLS/'apksig.jar')
    apk=DIST/f'LogLens-{ANDROID_VERSION}-Android.apk'
    run(JAVA,'-cp',signcp,'SignApk',BUILD/'android-unsigned.apk',apk,key,password_file)
    run(JAVA,'-cp',signcp,'SignApk','verify',apk)

app=BUILD/'windows/LogLens';(app/'app').mkdir(parents=True,exist_ok=True)
shutil.copy2(BUILD/'loglens.jar',app/'app/loglens.jar')
shutil.copy2(BUILD/'LogLensSecrets.exe',app/'LogLensSecrets.exe')
shutil.copy2(BUILD/'r8.jar',app/'app/r8.jar')
(app/'media').mkdir(exist_ok=True)
for name in ['ffmpeg.exe','LICENSE.ffmpeg.txt','LICENSE.imageio.txt','SOURCES.md','DEPENDENCY.json']:shutil.copy2(TOOLS/'ffmpeg'/name,app/'media'/name)
shutil.copy2(BUILD/'RecordingBridge.exe',app/'media/RecordingBridge.exe')
(app/'media/capture').mkdir(exist_ok=True)
for name in list(capture_receipt['files'])+['DEPENDENCY.json','SOURCES.md']:shutil.copy2(TOOLS/'scrcpy'/name,app/'media/capture'/name)
from bundle_network import bundle_network
network_python=bundle_network(ROOT,app)
if (app/'xmind').exists():shutil.rmtree(app/'xmind')
shutil.copytree(ROOT/'xmind',app/'xmind',ignore=shutil.ignore_patterns('__pycache__','*.pyc','test_*.py','tests'))
(app/'app/terminal').mkdir(exist_ok=True)
for p in terminal_jars:shutil.copy2(p,app/'app/terminal'/p.name)
(app/'app/terminal/licenses').mkdir(exist_ok=True)
for p in terminal_notices(BUILD):shutil.copy2(p,app/'app/terminal/licenses'/p.name)
run(network_python,'-B',app/'network/engine.py','--help')
run(network_python,'-B',app/'xmind/engine.py','--help')
run(network_python,'-B','-c','import sys;sys.path.insert(0, r"'+str(app/'network/vendor')+'");import ssl,h11,h2,wsproto,cryptography;print("PASS isolated network runtime imports")')
run(network_python,'-B','-c','import sys;sys.path.insert(0, r"'+str(app/'xmind')+'");sys.path.insert(0, r"'+str(app/'xmind/vendor')+'");import openpyxl,cryptography,engine;print("PASS isolated xmind runtime imports",engine.dispatch({"action":"ping"}))')
run(network_python,'-B','-c','import ssl,pathlib;assert pathlib.Path(ssl.__file__).parent.name=="Lib";print("PASS unpacked SSL module/resources and retained certificate policy",ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT).cert_store_stats())')
run(sys.executable,'-u','-m','unittest','discover','-s',ROOT/'network','-p','test_*.py','-v')
run(sys.executable,'-u','-m','unittest','discover','-s',ROOT/'xmind','-p','test_*.py','-v')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.NetworkToolsTest',network_python,BUILD/'network-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.XmindWorkspaceTest',network_python,BUILD/'xmind-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ProxyDiagnosticsTest',network_python,BUILD/'proxy-diagnostics-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ApiWorkbenchTest',network_python,BUILD/'api-workbench-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DebugLabTest',network_python,BUILD/'lab-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.AnalyticsTextTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.AnalyticsLayoutTest',BUILD/'analytics-layout-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.TestQuickToolsTest',BUILD/'test-quick-tools-preview')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(BUILD/'loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ToolLayoutTest',BUILD/'tool-layout-preview')
from fetch_jcef import ensure_windows_runtime, JBR_VERSION
jcef_win=ensure_windows_runtime(BUILD)
runtime_marker=app/'runtime/.jbr_jcef_version'
if not(runtime_marker.is_file() and runtime_marker.read_text('utf-8').strip()==JBR_VERSION and (app/'runtime/bin/jcef.dll').is_file()):
    if (app/'runtime').exists():shutil.rmtree(app/'runtime')
    shutil.copytree(jcef_win,app/'runtime')
(app/'ios').mkdir(exist_ok=True)
ios_receipt=json.loads((TOOLS/'ios/DEPENDENCY.json').read_text('utf8'))
if hashlib.sha256((TOOLS/'ios/ios.exe').read_bytes()).hexdigest()!=ios_receipt['binary_sha256']:raise SystemExit('Bundled iOS bridge checksum mismatch')
for name in ['ios.exe','LICENSE','DEPENDENCY.json']:
    if not (TOOLS/'ios'/name).is_file():raise SystemExit('Run tools/fetch_ios.py before packaging iOS support')
    shutil.copy2(TOOLS/'ios'/name,app/'ios'/name)
(app/'aapt2').mkdir(exist_ok=True)
for name in ['aapt2.exe','NOTICE']:
    shutil.copy2(TOOLS/'aapt2'/name,app/'aapt2'/name)
(app/'adb').mkdir(exist_ok=True)
adb=detect_adb()
for n in ['adb.exe','AdbWinApi.dll','AdbWinUsbApi.dll','NOTICE.txt']:
    if(adb/n).exists():shutil.copy2(adb/n,app/'adb'/n)
for n in ['README.md','THIRD_PARTY.md']:
    if(ROOT/n).exists():shutil.copy2(ROOT/n,app/n)
shutil.copy2(BUILD/'loglens-icon.png',app/'icon.png')
csc=Path('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe')
refs=['/reference:System.Windows.Forms.dll','/reference:System.Drawing.dll','/reference:System.IO.Compression.dll','/reference:System.IO.Compression.FileSystem.dll']
run(csc,'/nologo','/target:winexe','/platform:x64','/win32icon:'+str(BUILD/'loglens.ico'),'/out:'+str(app/'LogLens.exe'),ROOT/'desktop/Launcher.cs',*refs)
run(csc,'/nologo','/target:exe','/out:'+str(BUILD/'FakeInstallerAdb.exe'),ROOT/'desktop/test/FakeInstallerAdb.cs')
run(csc,'/nologo','/target:exe','/main:InstallerUpgradeTest','/out:'+str(BUILD/'InstallerUpgradeTest.exe'),ROOT/'desktop/Installer.cs',ROOT/'desktop/test/InstallerUpgradeTest.cs',*refs)
run(BUILD/'InstallerUpgradeTest.exe',BUILD/'FakeInstallerAdb.exe')
payload=BUILD/'windows-payload.zip'
with zipfile.ZipFile(payload,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
    for p in app.rglob('*'):
        if p.is_file() and '__pycache__' not in p.parts and p.suffix!='.pyc':z.write(p,p.relative_to(app).as_posix())
setup=DIST/f'LogLens-{VERSION}-Windows-x64-Setup.exe'
run(csc,'/nologo','/target:winexe','/platform:x64','/win32icon:'+str(BUILD/'loglens.ico'),'/out:'+str(setup),'/resource:'+str(payload)+',LogLensPayload',ROOT/'desktop/Installer.cs',*refs)
shutil.copy2(payload,DIST/f'LogLens-{VERSION}-Windows-x64-Portable.zip')
test=BUILD/'installer-check';run(setup,'--test-extract',test)
for name in ['LogLens.exe','runtime/bin/javaw.exe','runtime/bin/jcef.dll','runtime/bin/libcef.dll','runtime/bin/jcef_helper.exe','runtime/bin/resources.pak','app/loglens.jar','app/r8.jar','adb/adb.exe','ios/ios.exe','ios/LICENSE','aapt2/aapt2.exe','aapt2/NOTICE','media/ffmpeg.exe','media/LICENSE.ffmpeg.txt','media/LICENSE.imageio.txt','media/SOURCES.md','media/DEPENDENCY.json','network/engine.py','network/proxy.py','network/lab.py','network/h2transport.py','network/websocket_tools.py','network/runtime/python.exe','network/runtime/LICENSE.txt','network/DEPENDENCIES.json']:
    assert (test/name).is_file(),name
assert (test/'media/RecordingBridge.exe').is_file()
assert (test/'LogLensSecrets.exe').is_file()
for p in terminal_jars: assert (test/'app/terminal'/p.name).is_file()
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.TerminalWorkspaceTest',BUILD/'terminal-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.LogAiTest',BUILD/'longcat-packaged')

run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.TranslationTest',BUILD/'translation-packaged',test/'LogLensSecrets.exe')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.StableLogViewTest',BUILD/'stable-log-view-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.LogStabilityAcceptanceTest',BUILD/'log-stability-acceptance-packaged')
runtime_receipt=json.loads((test/'network/DEPENDENCIES.json').read_text('utf8'))
for name,digest in runtime_receipt['stdlib_ssl_resources_sha256'].items():assert hashlib.sha256((test/'network/runtime/Lib'/name).read_bytes()).hexdigest()==digest,name
run(test/'network/runtime/python.exe','-B','-c','import ssl,pathlib;assert pathlib.Path(ssl.__file__).parent.name=="Lib";print("PASS packaged SSL resources and retained certificate policy",ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT).cert_store_stats())')
for name,digest in capture_receipt['files'].items():assert hashlib.sha256((test/'media/capture'/name).read_bytes()).hexdigest()==digest,name
packaged_preview=BUILD/'packaged-windows-ui-preview.png'
if packaged_preview.is_file():packaged_preview.unlink()
run(test/'LogLens.exe','--qa',packaged_preview)
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.StorageMigrationTest',BUILD/'storage-migration-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonEditorFeaturesTest',BUILD/'json-structure-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonWorkspaceTest',BUILD/'json-workspace-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonTabSwitchTest',BUILD/'json-tab-switch-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ThrottlePresetTest',BUILD/'throttle-presets-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ThrottleReferenceTest',BUILD/'throttle-reference-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonSaveFolderTest',BUILD/'json-save-folder-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ApiUndoTest')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonDataToolsTest',BUILD/'json-tools-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.JsonCommentsTest',BUILD/'json-comments-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ClearFollowTest',BUILD/'FakeAdb.exe')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.InstantClearTest',BUILD/'DelayedClearFixture.exe',BUILD/'instant-clear-packaged.json')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.BackgroundCaptureTest',BUILD/'FakeAdb.exe',BUILD/'FakeIos.exe',BUILD/'background-capture-packaged.json')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.BottomFollowTest',BUILD/'bottom-follow-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.VerticalEasingTest',BUILD/'vertical-easing-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SearchColorsTest',BUILD/'search-colors-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.WrapAnchorTest',BUILD/'wrap-anchor-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DeviceIconTest',BUILD/'device-icons-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ScreenshotSpeedTest',BUILD/'FakeScreenshotAdb.exe',BUILD/'screenshot-speed-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ScreenshotEditorTest',BUILD/'screenshot-editor-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DiagnosticBundleTest',BUILD/'diagnostic-bundle-packaged',BUILD/'FakeScreenshotAdb.exe')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DevicePickerTest',BUILD/'device-picker-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.CompactFooterTest',BUILD/'compact-footer-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.FilterCasePolicyTest',BUILD/'filter-case-policy-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.LiveFollowLayoutTest',BUILD/'live-follow-layout-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ApiFindHighlightTest',BUILD/'api-find-highlight-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.CrossDeviceCaptureTest',BUILD/'FakeAdb.exe',BUILD/'cross-device-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DragSelectionTest',BUILD/'drag-selection-packaged',BUILD/'FakeAdb.exe')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ReconnectStableTest',BUILD/'FakeReconnectAdb.exe',BUILD/'reconnect-stable-packaged')
run(test/'runtime/bin/java.exe','--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Xms64m','-Xmx1024m','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.MemorySharingTest','baseline',BUILD/'memory-sharing-packaged')
run(test/'runtime/bin/java.exe','--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Xms64m','-Xmx1024m','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.MemorySharingTest','shared',BUILD/'memory-sharing-packaged')
run(test/'runtime/bin/java.exe','--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.MultiSessionMemoryTest',BUILD/'FakeAdb.exe',BUILD/'multi-session-memory-packaged')
run(test/'runtime/bin/java.exe','--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Xms64m','-Xmx1024m','-XX:MinHeapFreeRatio=10','-XX:MaxHeapFreeRatio=20','-XX:G1PeriodicGCInterval=1000','-XX:+G1PeriodicGCInvokesConcurrent','-XX:+UseStringDeduplication','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.MemoryReturnTest',BUILD/'memory-sharing-packaged/return-policy.json','1000')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DetailsFollowTest',BUILD/'details-follow-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DetailOverlayJsonTest',BUILD/'detail-overlay-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.UxUpgradesTest',BUILD/'ux-upgrades-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ApplicationVersionTest',BUILD/'application-version-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.HeaderActionsTest',BUILD/'compact-header-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.PackageCopyTest',BUILD/'package-copy-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.FavoriteSessionTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SettingsThemeTest',BUILD/'settings-theme-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.OnboardingSyncTest',BUILD/'onboarding-sync-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ChecklistAndNotesTest',BUILD/'checklist-notes-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.WorkspacePolishTest',BUILD/'workspace-polish-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionSlotsTest',BUILD/'session-five-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionFlyoutTest',BUILD/'session-flyout-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.HiddenTabHitTest',BUILD/'hidden-tab-hit-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionHistoryTest',BUILD/'session-history-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionDeleteTest',BUILD/'session-delete-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.NavigationProjectsTest',BUILD/'navigation-projects-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ToolActivityTest',BUILD/'tool-activity-packaged')
run(test/'runtime/bin/java.exe','-Djava.awt.headless=false','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SearchResponsivenessTest',BUILD/'search-responsiveness-packaged')
run(JAVA,'-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.AppRestartViewTest',BUILD/'FakeApplications.exe',BUILD/'app-restart-view-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SessionResponsivenessTest',BUILD/'session-responsive-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.SearchNavigationTest',BUILD/'search-navigation-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.RecentSessionTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ScreenRecordingTest',BUILD/'FakeRecordingAdb.exe')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.NetworkToolsTest',test/'network/runtime/python.exe',BUILD/'network-packaged-check')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ProxyDiagnosticsTest',test/'network/runtime/python.exe',BUILD/'proxy-diagnostics-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ApiWorkbenchTest',test/'network/runtime/python.exe',BUILD/'api-workbench-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DebugLabTest',test/'network/runtime/python.exe',BUILD/'lab-packaged-check')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.AnalyticsTextTest')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.AnalyticsLayoutTest',BUILD/'analytics-layout-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.TestQuickToolsTest',BUILD/'test-quick-tools-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(test),'-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ToolLayoutTest',BUILD/'tool-layout-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.QrGeneratorTest',BUILD/'qr-generator-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.ToolOrderTest',BUILD/'tool-order-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.DeepLinkTest',BUILD/'FakeDeepLinkAdb.exe',BUILD/'deeplink-packaged')
run(JAVA,'--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-cp',str(test/'app/loglens.jar')+';'+str(BUILD/'desktop-tests'),'com.loglens.desktop.QrDeviceJumpTest',BUILD/'FakeDeepLinkAdb.exe',BUILD/'qr-device-jump-packaged')
packaged_engine_tests=BUILD/'packaged-engine-tests'
shutil.copytree(test/'network',packaged_engine_tests,dirs_exist_ok=True,ignore=shutil.ignore_patterns('runtime','__pycache__','*.pyc'))
for fixture in (ROOT/'network').glob('test_*.py'):shutil.copy2(fixture,packaged_engine_tests/fixture.name)
run(test/'network/runtime/python.exe','-B','-u','-m','unittest','discover','-s',packaged_engine_tests,'-p','test_*.py','-v')
if not packaged_preview.is_file():raise SystemExit('Packaged QA did not produce a fresh preview')
with zipfile.ZipFile(DIST/f'LogLens-{VERSION}-Source.zip','w',zipfile.ZIP_DEFLATED) as z:
    for folder in ['common','desktop','android','network','docs','design','assets']:
        for p in (ROOT/folder).rglob('*'):
            if p.is_file() and '__pycache__' not in p.parts and p.suffix!='.pyc':z.write(p,p.relative_to(ROOT).as_posix())
    for name in ['README.md','THIRD_PARTY.md','.gitignore','tools/build.py','tools/build_analytics_help.py','tools/fetch_terminal.py','tools/bundle_network.py','tools/fetch_network_protocols.py','tools/fetch_dependencies.py','tools/SignApk.java','tools/DEPENDENCIES.json','tools/UI_ZH_CN.json','tools/fetch_ios.py','tools/ios/DEPENDENCY.json','tools/ios/LICENSE','tools/fetch_recording_tools.py','tools/ffmpeg/DEPENDENCY.json','tools/ffmpeg/LICENSE.ffmpeg.txt','tools/ffmpeg/LICENSE.imageio.txt','tools/ffmpeg/SOURCES.md']:
        z.write(ROOT/name,name)
    z.write(ROOT/'tools/fetch_capture_tools.py','tools/fetch_capture_tools.py')
    for name in ['tools/validate_log_stability.py','tools/build_macos.py','tools/fetch_macos.py','tools/test_macos.py']:z.write(ROOT/name,name)
    for name in ['tools/fetch_qr.py','tools/zxing/LICENSE','tools/zxing/DEPENDENCY.json']:z.write(ROOT/name,name)
    for name in ['DEPENDENCY.json','SOURCES.md']+[n for n in capture_receipt['files'] if n.startswith('LICENSE')]:z.write(TOOLS/'scrcpy'/name,'tools/scrcpy/'+name)
shutil.copy2(BUILD/'reference-ui-preview.png',DIST/f'LogLens-{VERSION}-Windows-preview.png')
shutil.copy2(BUILD/'light-wide-preview.png',DIST/f'LogLens-{VERSION}-Wide-preview.png')
for name in ['desktop','split-narrow','empty','details']:
    shutil.copy2(BUILD/'usability-preview'/(name+'.png'),DIST/(f'LogLens-{VERSION}-'+name+'-preview.png'))
for page in ['capture','local','remote','throttle','api','connect']:
    shutil.copy2(BUILD/'network-preview'/('network-'+page+'.png'),DIST/(f'LogLens-{VERSION}-Network-'+page+'.png'))
for page in ['exceptions','analytics','scenarios','breakpoints','compare','batch','websocket']:
    shutil.copy2(BUILD/'lab-preview'/('lab-'+page+'.png'),DIST/(f'LogLens-{VERSION}-Lab-'+page+'.png'))
shutil.copy2(BUILD/'qr-generator-preview/qr-page-1366.png',DIST/f'LogLens-{VERSION}-QR-preview.png')
shutil.copy2(BUILD/'deeplink-preview/deeplink-1366.png',DIST/f'LogLens-{VERSION}-Deep-Link-preview.png')
for name in ['expanded','collapsed']:shutil.copy2(BUILD/'tool-order-preview'/('tool-order-'+name+'.png'),DIST/f'LogLens-{VERSION}-Tools-{name}.png')
shutil.copy2(BUILD/'analytics-layout-preview/analytics-workbench.png',DIST/f'LogLens-{VERSION}-Analytics-preview.png')
shutil.copy2(BUILD/'analytics-layout-preview/analytics-guide.png',DIST/f'LogLens-{VERSION}-Analytics-guide.png')
for image in ['workspace-colors','color-settings','session-overflow']:
    shutil.copy2(BUILD/'workspace-polish-preview'/(image+'.png'),DIST/f'LogLens-{VERSION}-{image}.png')
for page in ['capture','local','remote','throttle','api','connect','exceptions','scenarios','breakpoints','compare','batch','websocket']:
    shutil.copy2(BUILD/'tool-layout-preview'/(page+'-1920.png'),DIST/f'LogLens-{VERSION}-Tool-{page}.png')
for image in ['api-workbench','api-collections','api-palette','api-focus','api-horizontal']:
    shutil.copy2(BUILD/'api-workbench-preview'/(image+'.png'),DIST/f'LogLens-{VERSION}-{image}.png')
shutil.copy2(BUILD/'session-five-preview/session-five-slots.png',DIST/f'LogLens-{VERSION}-session-five-slots.png')
manifest={'version':VERSION,'android_version':ANDROID_VERSION,'package':'com.loglens.app','android_min_sdk':26,'android_target_sdk':35,'scope':'Windows app icon refreshed; Android launcher icon refreshed while existing logging behavior remains unchanged','tests':'Added exception aggregation, configured analytics required/duplicate/sequence/missing checks, preview JSON/text diff, scoped fault modes, live request/response breakpoint edits, ordered batch assertions/extraction, real HTTP2 upstream/downstream multiplexing and WS/WSS echo; 22 network engine integration tests, 100 network native UI/IPC assertions, and 47 debug lab assertions, repeated against extracted packaged engine/runtime; actual HTTP and parallel first HTTPS MITM, system curl Schannel client with explicit CA/best-effort revocation, encrypted-key mTLS direct, cross-port credential stripping and cache bounds, upstream verification failure, directory and binary streaming, missing local file fallback, remote query/path/credential policy, real shared upload/download measurements and live disable, extra latency, request cancellation, public-certificate download, private control channel, shared debug-tool sidebar and six actual navigation actions/selection, preserved closed-session menu, API collection menu, native Send response, UTF8 UI, cURL parser and redacted state; 90 quick-tools assertions including fixed submitted targets across active session/device changes, single-device conflict guard, actual aapt2 APK identity, XML/binary/Unicode IPA, changed-file rejection, failure preservation (no automatic uninstall/clear/downgrade), platform capability checks, safely quoted Deep Links, query-scope undo, diagnostic ZIP raw content, visual-only operation markers, workspace target restoration/revalidation and responsive app toolbar; 79 core assertions, original protocol/JSON model data-only compatibility, desktop editor/split/tab, R8 mapping, JDWP packet/ADB initial snapshot, JavaScript source line/column, workspace/preset Apply/Cancel/default persistence, API26 skip, history scroll/anchor/rate/manual-pause/immediate-capacity regression, Chinese UI/14 toolbar hover names/locale/preset key/raw log regression, incremental buffer/filter/trim, metadata default/migration, bounded queued rendering/latest filter and raw multiline/link preservation regressions, 100/200/500/all display-only tail, post-query order, complete multiline/export, manual reading/latest resume, split/persistence/legacy and stale range regression, 30 asynchronous unmatched live updates/zero banner relayout, matching/new-query/clear/empty-buffer/pause transitions, log-area Enter visual blank lines, append/format/filter/queue/trim preservation, unchanged raw export/body/count and independent find Enter, clear/empty-view regression, responsive query/find/split geometry, two visible split panels, nowrap long lines, empty-state/Enter transitions, idempotent latest, feedback persistence, search/keyboard/details snapshot/CJK fallback and tab action regression, funnel-click history/empty/favorites/filter selection/MRU/keyboard/restore/delete regressions, filter undo/redo/delete/clear/paste/history/session isolation and actual horizontal thumb drag/easing/reverse/Shift-wheel/append/endpoints/cleanup regressions, find and binary PNG fixture tests passed; light workspace 52/248/320 geometry, collapsible full details, query undo, bounded history, recent sessions, palette migration and responsive split and restored/moved/split multi-session legacy-header absence and tools-trigger anchoring/visible format submenu across narrow/split layouts verified; Windows installer payload extracted and bundled launcher verified; owned ADB shutdown/unrelated ADB preservation, staged activation/backup, failure cleanup and installation boundary regressions passed; iOS synthetic discovery/version metadata, structured/syslog fallback, Unicode/multiline/privacy, subsystem/category/process filters, archive preservation, per-device session isolation, pause/resume deduplication and local clear verified','ios_real_device_validation':'pending - no USB cable/device available; neither logs nor application management are verified on real iOS hardware','network_protocol_scope':'HTTP/1.1 and HTTP/2 TLS ALPN in both directions, multiplexing and flow control; RFC6455 WS/WSS forwarding, text/binary/control frames and native client; no h2c, RFC8441, HTTP/3/QUIC, genuine TCP packet loss or system MTU changes', 'unverified':['Android/iPhone proxy and CA installation/trust have not been tested on physical devices','Real external authenticated API endpoints, pinned certificates and mTLS devices require target-specific validation','Real Android install/restart/uninstall/clear/Deep Link/diagnostic screenshot operations (management command tests use fake transports)','All real iOS/iPadOS versions, Apple Devices driver setup and on-device trust/connection/reconnect','Android device installation/UI and Shizuku authorization flow','Windows actual interactive install/shortcuts and WiFi capture','Pixel-exact comparison with Android Studio 2026.1.4','Android Studio reopening exported JSON','Real-device JDWP termination and screenshot/recording stop/playback/show-touches restoration','SDK screenshot skins/Wear clipping, emulator WEBM, automatic project mapping and full IDE source navigation not implemented','Android does not implement Windows advanced tools; complete cross-platform parity remains unfinished','Full editor multicaret/keymap/format-dialog interaction and all menus not yet equivalent'], 'artifacts':[]}

manifest['previous_reconnect_scope']='Windows 0.8.24: retain the current document and reading/follow state on same-phone Android reconnect/restart; start transport at a device-clock reconnect boundary without offline backfill or repeated buffer headers. New device selection clears previous device cache/display/details and stale work while retaining session/query and manual pause. Preserve drag selection, background capture and memory policy; Android remains 0.3.10'
manifest['session_responsiveness_validation']={'coverage':'20 controlled assertions: synthetic 150k cached records/424 colored matches, zero hidden document mutations, warm activation without rescan, retained document and bounded catch-up with EDT heartbeat, async search supersession and offsets, horizontal clamp/redraw/temporary-empty restoration and explicit Home/clear reset; source and extracted installer', 'source':json.loads((BUILD/'session-responsive-preview/performance.json').read_text('utf8')), 'packaged':json.loads((BUILD/'session-responsive-packaged/performance.json').read_text('utf8')), 'limits':'Synthetic local Swing timing only; no physical-device frame-rate measurement. Whole records may exceed target tick budget.'}
shutil.copy2(BUILD/'session-responsive-preview/performance.json',DIST/f'LogLens-{VERSION}-Session-performance.json')
shutil.copy2(BUILD/'session-responsive-packaged/performance.json',DIST/f'LogLens-{VERSION}-Packaged-session-performance.json')
manifest['search_navigation_validation']={'coverage':'99 native assertions: distinct current highlight/rank with lazy passive highlights, exact per-occurrence keyboard and wrap, overview click, vertical/horizontal target visibility, append/trim/rebuild identity, pending redraw restoration, scope/regex/case/word/multiline/wrap/cap, async query supersession and repeated queued keys, independent recount/navigation, explicit relocate/close/clear, raw content and responsive controls', 'source':json.loads((BUILD/'search-navigation-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'search-navigation-packaged/validation.json').read_text('utf8'))}
for suffix in ['current','long-line']:shutil.copy2(BUILD/'search-navigation-preview'/('search-'+suffix+'.png'),DIST/f'LogLens-{VERSION}-Search-{suffix}-preview.png')
manifest['bottom_follow_validation']={'coverage':'30 native assertions: wheel and thumb reaching tail, upward/intermediate history pause, keyboard, follow-status/buttons, horizontal/rate preservation, no programmatic/resize/trim/search/Shift-wheel resume, recent-100 catch-up and paused-capture separation', 'source':json.loads((BUILD/'bottom-follow-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'bottom-follow-packaged/validation.json').read_text('utf8'))}
manifest['wrap_anchor_validation']={'source':json.loads((BUILD/'wrap-anchor-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'wrap-anchor-packaged/validation.json').read_text('utf8')), 'coverage':'58 assertions: 1500 retained records, native toolbar/menu, zero document replay, character/pixel anchoring, continuation lines, follow pause, horizontal intent, pending append and later explicit-navigation guards.'}
manifest['device_picker_validation']={'source':json.loads((BUILD/'device-picker-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'device-picker-packaged/validation.json').read_text('utf8')), 'coverage':'Fixed textual online/offline/authorization badge under long-name clipping, narrow/high-DPI paint, actual two-line light popup controls, full identity tooltip, original selection and offline fallback; fictional devices only.'}
manifest['compact_footer_validation']={'source':json.loads((BUILD/'compact-footer-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'compact-footer-packaged/validation.json').read_text('utf8')), 'coverage':'Fixed 28px at 350/500/800/1280/1620 widths; no control overlap/extra root row, stable viewport through operation/device messages, retained full result/retry/marker actions, transient successes, retained failures/running state, exact-count tooltips and session-local notices; synthetic data only.'}
manifest['filter_case_policy_validation']={'source':json.loads((BUILD/'filter-case-policy-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'filter-case-policy-packaged/validation.json').read_text('utf8')), 'coverage':'Reported AS.Stats|Onevent input matches onEvent/ONEVENT; fields/exact/regex/exclusion/AND/OR/precedence/implicit groups/name/level/fallback, no filter-case control, shared history counts/favorites, old true flags in sessions and splits, false re-save, independent find case option, and favorite duplicate identity before/after weak-index eviction; fictional fixtures.'}
manifest['live_follow_layout_validation']={'source':json.loads((BUILD/'live-follow-layout-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'live-follow-layout-packaged/validation.json').read_text('utf8')), 'coverage':'Pre-deferred-layout frame position across append and eviction, retained horizontal intent, manual history anchors and configured slow following; fictional fixtures.'}
manifest['api_find_highlight_validation']={'source':json.loads((BUILD/'api-find-highlight-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'api-find-highlight-packaged/validation.json').read_text('utf8')), 'coverage':'Actual unfocused current/passive highlight pixels, counts, wraparound navigation, edits, syntax recoloring, raw/pretty modes, close/reopen, literal Chinese/metacharacters, read-only response replacement, unchanged transport source and undo history; fictional fixtures.'}
manifest['cross_device_capture_validation']={'source':json.loads((BUILD/'cross-device-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'cross-device-packaged/validation.json').read_text('utf8')), 'coverage':'Automatic fallback from an offline fast-clock phone to a six-day slower phone; retained session/filter, old-device cache cleared per the new device-isolation policy, editor delivery, same-phone pause/resume multiplicity, source-scoped floors and iOS duplicate isolation; fictional process fixtures. Separate read-only connected Samsung verification recorded locally.'}
manifest['drag_selection_validation']={'source':json.loads((BUILD/'drag-selection-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'drag-selection-packaged/validation.json').read_text('utf8')), 'coverage':'Native caret mouse drag, cache eviction and forced redraw deferral, native selection highlight ownership, exact local clipboard export, released selection and queued-event stability, coalesced catch-up, explicit latest/clear, active capture/filter continuation and explicit filter/range override; fictional process fixtures.'}
manifest['scope']=f'Windows {VERSION}: API request tabs with isolated drafts and responses, project environments, request favorites and duplication, response comparison, unified search, code-rain startup and testing shortcuts. Android remains {ANDROID_VERSION}.'
manifest['search_responsiveness_validation']={'source':json.loads((BUILD/'search-responsiveness-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'search-responsiveness-packaged/validation.json').read_text('utf8'))}
manifest['favorites_entry_validation']={'source':json.loads((BUILD/'workspace-polish-preview/sidebar-sections-validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'workspace-polish-packaged/sidebar-sections-validation.json').read_text('utf8'))}
manifest['navigation_projects_validation']={'source':json.loads((BUILD/'navigation-projects-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'navigation-projects-packaged/validation.json').read_text('utf8')),'scope':'Actual ordered platform dropdown, hover-plus creation, project lifecycle and split/closed-history identity, 24 closed records beyond recent-20, workspace restart, local cache/JSON/saved request/tool/network search and result navigation without moving logs during discovery. Fictional fixtures; no external search requests or phone changes.'}
for image in ['navigation','activity','search']:shutil.copy2(BUILD/'navigation-projects-preview'/(image+'-preview.png'),DIST/f'LogLens-{VERSION}-{image}-preview.png')
manifest['session_delete_validation']={'source':json.loads((BUILD/'session-delete-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'session-delete-packaged/validation.json').read_text('utf8')),'scope':'Actual sidebar context actions, cancel, selected and background deletion, duplicate names, stale menus, split cleanup, final empty session, saved-workspace removal and independent retained capture/document/favorites/files; owned process fixtures only.'}
manifest['sidebar_sections_validation']={'source':json.loads((BUILD/'workspace-polish-preview/sidebar-sections-validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'workspace-polish-packaged/sidebar-sections-validation.json').read_text('utf8')),'scope':'Independent disclosures, saved-workspace restart and legacy defaults, retained log document/selection/capture intent, restored favorite slots/overflow and keyboard accessibility.'}
for name in ['expanded','collapsed']:shutil.copy2(BUILD/'workspace-polish-preview'/('sidebar-sections-'+name+'.png'),DIST/f'LogLens-{VERSION}-Sidebar-{name}.png')
manifest['network_tabs_validation']={'source':json.loads((BUILD/'network-preview/network-tabs-validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'network-packaged-check/network-tabs-validation.json').read_text('utf8')),'scope':'Eight native network tabs share one sidebar entry. Retained mapping/connection/throttle/filter drafts, continued captured requests and unchanged real loopback proxy process/port across tab switches; responsive 1920/1366/1000/800 layouts and legacy tool-order migration. No phone settings or real external endpoints changed.'}
manifest['storage_migration_validation']={'source':json.loads((BUILD/'storage-migration-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'storage-migration-packaged/validation.json').read_text('utf8'))}
manifest['json_workspace_validation']={'source':json.loads((BUILD/'json-workspace-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'json-workspace-packaged/validation.json').read_text('utf8'))}
manifest['json_save_folder_validation']={'source':json.loads((BUILD/'json-save-folder-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'json-save-folder-packaged/validation.json').read_text('utf8')),'scope':'Default data-root Json creation, persistent custom folder and reset, real chooser defaults, cancel/no automatic save, retained external source paths, exact UTF-8 writes, all conversion export defaults, invalid-directory preservation and save directory controls at 550/900/1440px; isolated file preferences only.'}
manifest['json_tab_switch_validation']={'source':json.loads((BUILD/'json-tab-switch-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'json-tab-switch-packaged/validation.json').read_text('utf8')),'scope':'Real custom title/header/close mouse dispatch, retained documents and independent undo, filename update, tree view, disabled/right/middle buttons, removed-header identity and scroll-tab safety; fixtures only.'}
manifest['throttle_presets_validation']={'source':json.loads((BUILD/'throttle-presets-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'throttle-presets-packaged/validation.json').read_text('utf8')),'scope':'Four editable reference network profiles with live inferred selection, scope-preserving draft-only actions, restored existing config and legacy presets, buttons and Apply reachable at 1920/1366/800px; no proxy commands from presets.'}
manifest['throttle_reference_validation']={'source':json.loads((BUILD/'throttle-reference-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'throttle-reference-packaged/validation.json').read_text('utf8')),'scope':'Eleven user screenshot presets, explicit utilization-to-effective-bandwidth convention, unchanged scope/draft-only actions, no simulated MTU claim, decimal field edit/step/bounds, serialized fractional config restore and quick/combo synchronization; fractional pacer behavior covered by network unit tests.'}
manifest['json_data_tools_validation']={'source':json.loads((BUILD/'json-tools-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'json-tools-packaged/validation.json').read_text('utf8')),'scope':'Local JSON copies, precise structural differences and location, one-way YAML/XML/CSV previews and explicit UTF-8 export; no API transport or document mutations.'}
manifest['json_comments_validation']={'source':json.loads((BUILD/'json-comments-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'json-comments-packaged/validation.json').read_text('utf8')),'scope':'Standalone explicit JSONC comment removal, string/number/duplicate preservation, strict validation before mutation, single-step undo, stale/closed/read-only guards and explicit local file saves only.'}
manifest['google_translation_validation']={'source':json.loads((BUILD/'translation-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'translation-packaged/validation.json').read_text('utf8')),'scope':'Default web shortcut and browser-opener fixtures plus official REST-shaped loopback fixtures only; no real browser launch, Google credential, billing or paid translation. Actual Windows current-user DPAPI round trip, native page/context, configuration restart, proxy, Unicode/entities, bounded memory cache, timeout/cancel/stale/error handling and retained log selection verified.'}
shutil.copy2(BUILD/'translation-preview/translation-web-1366.png',DIST/f'LogLens-{VERSION}-Translation-preview.png')
shutil.copy2(BUILD/'translation-preview/translation-1366.png',DIST/f'LogLens-{VERSION}-Translation-API-preview.png')
manifest['stable_log_view_validation']={'source':json.loads((BUILD/'stable-log-view-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'stable-log-view-packaged/validation.json').read_text('utf8')),'scope':'49 controlled Swing assertions: incremental eviction with hidden repeated fields, no partial replay frames, unchanged refresh and passive layout, operation metadata, bounded atomic replacement and concurrent arrivals, pinned evicted history until explicit navigation, and real asynchronous session/filter/cache pipeline. No physical-device frame-rate claim.'}
manifest['app_restart_view_validation']={'source':json.loads((BUILD/'app-restart-view-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'app-restart-view-packaged/validation.json').read_text('utf8')),'scope':'Native primary app restart against fake commands with 1800 retained log rows: no historical document deletion or replay, local operation decoration only, repeated restart, follow/history/horizontal/selection/search/append/eviction and clear safety; no real phone commands.'}
manifest['session_flyout_validation']={'source':json.loads((BUILD/'session-flyout-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'session-flyout-packaged/validation.json').read_text('utf8')),'scope':'Collapsed rail hover session chooser, all open sessions/search, native click, existing slot promotion and data preservation, and unchanged device screenshot/record actions moved after wrap; no real-device commands.'}
manifest['package_copy_validation']={'source':json.loads((BUILD/'package-copy-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'package-copy-packaged/validation.json').read_text('utf8')),'scope':'Exact package-ID copy from picker rows and current-app card, independent copy hit regions, no app selection or filter changes; fixture clipboard, no device commands.'}
manifest['screenshot_speed_validation']={'source':json.loads((BUILD/'screenshot-speed-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'screenshot-speed-packaged/validation.json').read_text('utf8')),'scope':'Retained fixed-target PNG capture with in-memory decode, immediate loading UI, background bounded previews, same-device duplicate guard, retry/close safety and full-resolution source preserved; synthetic fixture and preview processing benchmark, no end-to-end physical device timing.'}
manifest['json_structure_validation']={'source':json.loads((BUILD/'json-structure-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'json-structure-packaged/validation.json').read_text('utf8')),'limits':'Live structure parsing up to 2 MiB, explicit structure parsing/import up to 8 MiB / 100000 nodes / 128 levels; no full JSON Schema, YAML/XML round-trip, multicursor ; standalone file tabs are included in 0.8.46.'}
manifest['deeplink_validation']={'source':json.loads((BUILD/'deeplink-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'deeplink-packaged/validation.json').read_text('utf8')),'scope':'104 assertions per source/packaged run cover mixed raw/percent-encoded query data, exact 13-field market fixture, whitespace/backslash/placeholder and nested URL retention, idempotence, strict malformed input and length bounds, native editing and explicit safely quoted fake-device jumps. No real app or phone was launched.'}
manifest['tool_order_validation']={'source':json.loads((BUILD/'tool-order-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'tool-order-packaged/validation.json').read_text('utf8'))}
manifest['qr_generator_validation']={'source':json.loads((BUILD/'qr-generator-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'qr-generator-packaged/validation.json').read_text('utf8')),'dependency':qr_receipt}
manifest['qr_device_jump_validation']={'source':json.loads((BUILD/'qr-device-jump-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'qr-device-jump-packaged/validation.json').read_text('utf8')),'scope':'Explicit current-input VIEW on selected Android device; target captured before async dispatch; offline selection retained; QR and log sessions unchanged; fixture only.'}
manifest['proxy_diagnostics_validation']={'source':json.loads((BUILD/'proxy-diagnostics-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'proxy-diagnostics-packaged/validation.json').read_text('utf8')),'scope':'Inline bounded metadata events and evidence-based listener, ACL and client TLS diagnosis; local traffic and generated CA never treated as phone trust; real loopback IPC, no phone or system changes.'}
manifest['log_stability_acceptance_validation']={'source':json.loads((BUILD/'log-stability-acceptance-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'log-stability-acceptance-packaged/validation.json').read_text('utf8')),'scope':'Repeated tool/session/resize journeys, manual reading, unmatched traffic, 40000-row async burst and diagnostic export with retained document. Restart/reconnect and memory checks also run separately. Synthetic fixtures only; no physical-device or multi-hour soak claim.'}
manifest['diagnostic_bundle_validation']={'source':json.loads((BUILD/'diagnostic-bundle-preview/validation.json').read_text('utf8')),'packaged':json.loads((BUILD/'diagnostic-bundle-packaged/validation.json').read_text('utf8')),'scope':'Explicit selected sections, fixed offline-capable snapshot, bounded recent logs, best-effort credential redaction, exact preview/ZIP bytes, legacy log import and atomic replacement. Optional Android screenshot is opt-in and not text-redacted.'}
manifest['stable_reconnect_validation']={'source':json.loads((BUILD/'reconnect-stable-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'reconnect-stable-packaged/validation.json').read_text('utf8')), 'coverage':'Retained 500-row document, zero removals, horizontal/history anchors and follow state across automatic reconnect, restart tool and explicit same-device reselect; device-clock -T boundary, no offline backfill or device clear, new log append, new-phone immediate cache/details reset and stale worker rejection, manual pause retained; fictional timestamp-aware transport.'}
manifest['memory_optimization_validation']={'source':json.loads((BUILD/'memory-sharing-preview/shared.json').read_text('utf8')), 'packaged':json.loads((BUILD/'memory-sharing-packaged/shared.json').read_text('utf8')), 'source_return':json.loads((BUILD/'memory-sharing-preview/return-policy.json').read_text('utf8')), 'packaged_return':json.loads((BUILD/'memory-sharing-packaged/return-policy.json').read_text('utf8')), 'coverage':'Separate JVMs retain identical 12x60000 logical logs; live heap measured after GC. Exact duplicate multiplicity/collision/source/precision handling, independent clear/pause, 8000 randomized original-budget/cursor operations, bounded weak lookup eviction without dropping history, unchanged/changed mapping, and automatic committed-heap return without explicit GC. Return fixture shortens only the periodic interval from production 30s to 1s.'}
shutil.copy2(BUILD/'memory-sharing-preview/shared.json',DIST/f'LogLens-{VERSION}-Memory-validation.json')
shutil.copy2(BUILD/'memory-sharing-packaged/shared.json',DIST/f'LogLens-{VERSION}-Packaged-memory-validation.json')
shutil.copy2(BUILD/'compact-footer-preview/compact-workspace.png',DIST/f'LogLens-{VERSION}-Compact-footer.png')
shutil.copy2(BUILD/'compact-footer-preview/operation-details.png',DIST/f'LogLens-{VERSION}-Operation-details.png')
manifest['device_icons_validation']={'source':json.loads((BUILD/'device-icons-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'device-icons-packaged/validation.json').read_text('utf8')), 'coverage':'Vector device/rotation pixels at 100/125/150/200 percent, collapsed/popup rows, device metadata and empty-state cleanup, clockwise/counterclockwise actions and screenshot scaling; synthetic controls only.'}
manifest['background_capture_validation']={'source':json.loads((BUILD/'background-capture-validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'background-capture-packaged.json').read_text('utf8')), 'coverage':'All open Android/iOS sessions collect independent of selection; returning preserves transport and query, manual pause/close remain effective, both split panes collect and passive rendering preserves focus; owned fixtures.'}
manifest['instant_clear_validation']={'source':json.loads((BUILD/'instant-clear-validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'instant-clear-packaged.json').read_text('utf8')), 'coverage':'Local 120400-row cache and editor clear before delayed device acknowledgment; success/failure never clear subsequent rows or navigation; repeat click coalescing, paused/reconnect guards, no old backlog after denied clear and stale-filter invalidation; owned held-process fixture.'}
manifest['details_follow_validation']={'source':json.loads((BUILD/'details-follow-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'details-follow-packaged/validation.json').read_text('utf8')), 'coverage':'48 assertions: explicit/manual latest collapse, stable snapshot/reopen, single click, passive updates, filter/find/horizontal intent, per-session state, clear, successful body/full copies and clipboard-failure retention; controlled clipboard writer.'}
manifest['application_version_validation']={'source':json.loads((BUILD/'application-version-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'application-version-packaged/validation.json').read_text('utf8')), 'coverage':'32 assertions: installed version inside clickable application selector, 1920/1680/1366/1000/800 widths, long-version hover and device isolation.'}
manifest['vertical_easing_validation']={'source':json.loads((BUILD/'vertical-easing-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'vertical-easing-packaged/validation.json').read_text('utf8'))}
manifest['search_colors_validation']={'source':json.loads((BUILD/'search-colors-preview/validation.json').read_text('utf8')), 'packaged':json.loads((BUILD/'search-colors-packaged/validation.json').read_text('utf8')), 'implementation':'Passive/current glyph pixel checks; visible-glyph passive layer avoids thousands of highlight tags; no log text edits.'}
manifest['api_workbench_validation']='130 native assertions covering exact loopback POST, overlapping requests with per-tab results, retained drafts, project environment and query/form substitutions, favorites, duplication, structured response comparison, search and responsive layouts; repeated against extracted installer.'
manifest['session_slots_validation']='23 native assertions: five visible sessions, active-slot replacement from logs, fifth-slot replacement from tool pages, retained Tag/cache/count, stale closed-entry handling, unchanged three-favorite slots and five-slot restart ordering; repeated against extracted installer.'
manifest['workspace_polish_validation']='Native palette draft/cancel, exact key and per-field value rules, JSON/onEvent coloring, unchanged raw/copy/link behavior, 64KiB/512-span bounds and incremental append, three-slot popup promotion and workspace persistence, source-isolated favorite sessions, live saved-query stars, empty detail collapse, independent snapshots and clear-follow. Repeated against extracted installer; synthetic data only.'
manifest['tool_layout_validation']='Native responsive page/action/compact-preview/help/editor checks at 1920/1366/800; repeated against extracted installer. Controlled HTTP/HTTPS, mapping, breakpoint, fault, batch, comparison and WS tests retained. Synthetic screenshot data only; no new physical-device validation.'
manifest['analytics_text_validation']='54 assertions: supplied onEvent pattern, flat/nested/batch maps, JSON behavior, typed values/quotes/Unicode/URL, parser bounds/errors, required names/typed key=value expectations/duplicate/sequence/missing checks, native current-log scan/details and format persistence; repeated against extracted installer.'
manifest['analytics_layout_validation']='Native page and offline guide assertions: rule/result columns, 1920/1366/800 layouts and reachable actions, collapsible mappings, per-session chain, selected evidence preservation, empty state and exact full-source Markdown equality; repeated against extracted installer. Preview uses fictional data.'
manifest['analytics_guide_sha256']=hashlib.sha256((ROOT/'docs/ANALYTICS_GUIDE.md').read_bytes()).hexdigest()
manifest['clear_follow_validation']='Clearing local/file/iOS/API26 and Android success/failure restores follow-latest, discards queued pre-clear rows and historical anchors, preserves query/range/rate/capture pause and active session, and follows newly arriving tail; source plus extracted installer tests, with fake device transports.'
manifest['tests']='Favorite/source/split isolation, newest-20 persistence, horizontal offset with live latest append, vertical manual pause and 43 recording assertions including real hidden-console Ctrl+C, USB fallback, error retention, 30fps zero-start/full-duration export; repeated against extracted installer. '+manifest['tests']
manifest['unverified']=[v.replace('Real-device JDWP termination and screenshot/recording stop/playback/show-touches restoration','Real-device JDWP termination; recording on additional phone models, rotation/resolution changes and long recordings') for v in manifest['unverified']]
manifest['recording_hardware_validation']={}
for model in ['samsung','oppo']:
    capture_probe=BUILD/('recording-'+model+'-validation.json')
    if capture_probe.is_file():
        capture_result=json.loads(capture_probe.read_text('utf8'))
        manifest['recording_hardware_validation'][model]={k:v for k,v in capture_result.items() if k not in ['saved']}
manifest['recording_hardware_validation_note']='Samsung system MP4 and OPPO CPH2735/API36 USB fallback: actual recording, manual stop, touch settings restored and full decode; user confirmed both play from first frame. Video/screenshots/device serials are not distributed.'
application_probe=BUILD/'quick-tools-readonly-probe.json'
if application_probe.is_file():
    manifest['application_management_read_only_probe']=json.loads(application_probe.read_text('utf8'))
    manifest['application_management_read_only_probe_note']='Android device list, actual installed versions and shell quoting only; no application-mutating operations. System Settings base APK exceeded 64MB, so its name was correctly left as the package ID.'
live=BUILD/'live-read-probe.json'
if live.is_file():
    manifest['read_only_hardware_validation']=json.loads(live.read_text(encoding='utf8'))
    manifest['hardware_validation_note']='API36 read-only probe was performed on 0.3.0; 0.8.46 rendering and scrolling changes use controlled Swing regression tests; no real-device frame-rate measurement.'
    shutil.copy2(live,DIST/f'LogLens-{VERSION}-Live-validation.json')
for p in sorted(DIST.iterdir()):
    if (p.name.startswith(f'LogLens-{VERSION}-') or p.name.startswith(f'LogLens-{ANDROID_VERSION}-')) and p.suffix in ['.apk','.exe','.zip','.png','.json']:manifest['artifacts'].append({'file':p.name,'bytes':p.stat().st_size,'sha256':hashlib.sha256(p.read_bytes()).hexdigest()})
(DIST/'BUILD_MANIFEST.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2),encoding='utf8')
print('Windows packages built and verified.' if '--windows-only' in sys.argv else 'Windows and Android packages built and verified.',flush=True)
