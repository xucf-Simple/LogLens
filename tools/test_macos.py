"""Run host-side regression suites against the exact packaged Mac JAR.

The native Mac executables are not invoked on Windows.
"""
from pathlib import Path
import concurrent.futures,json,os,shutil,subprocess
ROOT=Path(__file__).resolve().parent.parent
def detect_jdk():
    for candidate in [os.environ.get('LOGLENS_JDK'), 'D:/AndroidStudio/jbr', os.environ.get('JAVA_HOME')]:
        if candidate and (Path(candidate)/'bin/javac.exe').is_file():
            return Path(candidate)
    found=shutil.which('javac')
    if found:return Path(found).resolve().parent.parent
    return Path('D:/AndroidStudio/jbr')
JDK=detect_jdk()
RES=ROOT/'build/macos-arm64/LogLens.app/Contents/Resources'
OUT=ROOT/'build/macos-validation'
CLASSES=ROOT/'build/macos-tests'
SUITES=['MacPlatformTest','StorageMigrationTest','TranslationTest','JsonTabSwitchTest','JsonSaveFolderTest','ThrottleReferenceTest','NetworkToolsTest','ApiWorkbenchTest','IosTest']

def main():
    assert os.name=='nt','These fixtures use Windows helpers; native Mac acceptance is separate'
    OUT.mkdir(exist_ok=True);CLASSES.mkdir(exist_ok=True)
    cp=os.pathsep.join(map(str,[RES/'app/loglens.jar',RES/'app/r8.jar']))
    compile_command=[JDK/'bin/javac.exe','-J-Duser.language=en','--release','8','-encoding','UTF-8','-cp',cp,'-d',CLASSES,*[ROOT/'desktop/test'/(n+'.java') for n in SUITES]]
    subprocess.run(list(map(str,compile_command)),check=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=90)
    python=Path(os.environ['LOCALAPPDATA'])/'Programs/LogLens/network/runtime/python.exe'
    helper=Path(os.environ['LOCALAPPDATA'])/'Programs/LogLens/LogLensSecrets.exe'
    args={'MacPlatformTest':[OUT/'platform-final'],'StorageMigrationTest':[OUT/'storage-final'],'TranslationTest':[OUT/'translation-final',helper],'JsonTabSwitchTest':[OUT/'json-tabs-final'],'JsonSaveFolderTest':[OUT/'json-folder-final'],'ThrottleReferenceTest':[OUT/'throttle-final'],'NetworkToolsTest':[python,OUT/'network-final'],'ApiWorkbenchTest':[python,OUT/'api-final'],'IosTest':[ROOT/'build/FakeIos.exe']}
    def test(name):
        command=[JDK/'bin/java.exe','--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(RES),'-cp',str(CLASSES)+os.pathsep+cp,'com.loglens.desktop.'+name,*args[name]]
        if name=='IosTest':command.insert(2,'-Dloglens.statePath='+str(OUT/'ios-fixture-workspace.json'))
        result=subprocess.run(list(map(str,command)),stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=140)
        log=result.stdout.decode('utf-8',errors='replace');(OUT/(name+'.log')).write_text(log,'utf-8')
        if result.returncode:raise RuntimeError(name+' failed:\n'+log[-2500:])
        print(name,log.strip().splitlines()[-1],flush=True)
        return {'test':name,'result':'PASS','host':'Windows Java; native Mac execution not performed'}
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:results=list(pool.map(test,SUITES))
    (OUT/'host-regression.json').write_text(json.dumps({'result':'PASS','macNativeExecutionTested':False,'suites':results},indent=2),'utf-8')
    print('PASS nine Mac JAR host regression suites',flush=True)

if __name__=='__main__':main()
