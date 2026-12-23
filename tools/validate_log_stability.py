"""Compile and validate the current source without packaging or touching a phone/client.

Windows transport fixtures are rebuilt in this run's directory. Native Mac/phone and
multi-hour operation are deliberately reported as pending, never inferred from fixtures.
"""
import argparse,datetime,hashlib,json,os,pathlib,shutil,subprocess,sys,time

def detect_jdk():
    for candidate in [os.environ.get('LOGLENS_JDK'), 'D:/AndroidStudio/jbr', os.environ.get('JAVA_HOME')]:
        if candidate and (pathlib.Path(candidate)/'bin/javac.exe').is_file():
            return candidate
    found=shutil.which('javac')
    if found:return str(pathlib.Path(found).resolve().parent.parent)
    return 'D:/AndroidStudio/jbr'

ROOT=pathlib.Path(__file__).resolve().parent.parent
TESTS=['LogStabilityAcceptanceTest','StableLogViewTest','AppRestartViewTest',
       'ReconnectStableTest','BottomFollowTest','WrapAnchorTest','BannerStabilityTest',
       'SessionResponsivenessTest','MemorySharingTest','MemoryReturnTest']

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jdk',default=detect_jdk())
    parser.add_argument('--output',type=pathlib.Path)
    args=parser.parse_args()
    if os.name!='nt':raise SystemExit('This acceptance runner uses Windows fixture transports; native Mac validation is pending.')
    out=(args.output or ROOT/'build/log-stability-acceptance'/datetime.datetime.now().strftime('%Y%m%d-%H%M%S')).resolve()
    if out!=ROOT/'build' and ROOT/'build' not in out.parents:raise SystemExit('Acceptance output must stay within this project build directory')
    out.mkdir(parents=True,exist_ok=True);classes=out/'classes';classes.mkdir(exist_ok=True)
    fixtures=out/'fixtures';fixtures.mkdir(exist_ok=True);jdk=pathlib.Path(args.jdk);started=time.time();results=[]
    report={'result':'RUNNING','scope':'Current source; synthetic capture transports, Swing async journeys, bounded cache and separate-JVM memory workloads','physicalDeviceTested':False,'macNativeTested':False,'multiHourSoakTested':False,'packageOrInstallPerformed':False,'results':results}
    def save():
        report['elapsedSeconds']=round(time.time()-started,2)
        (out/'report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    def run(name,command,timeout=180):
        print('RUN '+name,flush=True);begin=time.time()
        try:
            p=subprocess.run([str(x) for x in command],cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=timeout)
            text=p.stdout.decode('utf-8',errors='replace');(out/(name+'.log')).write_text(text,encoding='utf-8')
            result={'test':name,'result':'PASS' if p.returncode==0 else 'FAIL','seconds':round(time.time()-begin,2),'log':name+'.log'}
            results.append(result);save()
            if p.returncode:raise RuntimeError(name+' failed; see '+str(out/(name+'.log')))
            print('PASS '+name+' ('+str(result['seconds'])+'s)',flush=True)
        except subprocess.TimeoutExpired as error:
            (out/(name+'.log')).write_bytes(error.stdout or b'');results.append({'test':name,'result':'TIMEOUT'});raise
    dependencies=[ROOT/'tools/flatlaf.jar',ROOT/'tools/zxing/core-3.5.4.jar',ROOT/'build/r8.jar']
    cp=os.pathsep.join(str(x) for x in [classes,*dependencies])
    try:
        sources=sorted((ROOT/'common/src').rglob('*.java'))+sorted((ROOT/'desktop/src').rglob('*.java'))+[ROOT/'desktop/test'/(name+'.java') for name in TESTS]
        report['sourceSha256']={p.relative_to(ROOT).as_posix():hashlib.sha256(p.read_bytes()).hexdigest() for p in sources}
        # javac's argument file avoids Windows command length and path-encoding issues.
        compile_args=['--release','8','-Xlint:-options','-encoding','UTF-8','-d',str(classes),'-cp',cp,*map(str,sources)]
        response=out/'javac.args';response.write_text('\n'.join('"'+a.replace('\\','/')+'"' for a in compile_args),encoding='utf-8')
        run('compile',[jdk/'bin/javac.exe','-J-Duser.language=en','-J-Dfile.encoding=UTF-8','@'+str(response)])
        compiler=pathlib.Path('C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe')
        for name in ['FakeApplications','FakeReconnectAdb']:
            run('compile-'+name,[compiler,'/nologo','/target:exe','/out:'+str(fixtures/(name+'.exe')),ROOT/'desktop/test'/(name+'.cs')])
        def java(name,*values,vm=()):
            folder=out/name;folder.mkdir(exist_ok=True)
            run(name,[jdk/'bin/java.exe','--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Dloglens.home='+str(ROOT),'-Dloglens.statePath='+str(folder/'workspace.json'),*vm,'-cp',cp,'com.loglens.desktop.'+name,*values])
        java('LogStabilityAcceptanceTest',out/'LogStabilityAcceptanceTest')
        java('StableLogViewTest',out/'StableLogViewTest')
        java('AppRestartViewTest',fixtures/'FakeApplications.exe',out/'AppRestartViewTest')
        java('ReconnectStableTest',fixtures/'FakeReconnectAdb.exe',out/'ReconnectStableTest')
        java('BottomFollowTest',out/'BottomFollowTest')
        java('WrapAnchorTest',out/'WrapAnchorTest')
        java('BannerStabilityTest')
        java('SessionResponsivenessTest',out/'SessionResponsivenessTest')
        memory=out/'memory';memory.mkdir(exist_ok=True)
        for mode in ['baseline','shared']:
            # Name log files distinctly, while both invoke the same test main.
            name='MemorySharingTest-'+mode
            run(name,[jdk/'bin/java.exe','--enable-native-access=ALL-UNNAMED','-Djava.awt.headless=true','-Xms64m','-Xmx1024m','-cp',cp,'com.loglens.desktop.MemorySharingTest',mode,memory])
        java('MemoryReturnTest',memory/'return-policy.json','1000',vm=['-Xms64m','-Xmx1024m','-XX:MinHeapFreeRatio=10','-XX:MaxHeapFreeRatio=20','-XX:G1PeriodicGCInterval=1000','-XX:+G1PeriodicGCInvokesConcurrent','-XX:+UseStringDeduplication'])
        report['result']='PASS'
    except Exception as error:
        report['result']='FAIL';report['error']=str(error);print(str(error),file=sys.stderr)
    finally:
        save()
        lines=['# 日志稳定性专项验收','',f"结果：{report['result']} · 耗时：{report['elapsedSeconds']} 秒",'',
               '| 检查 | 结果 | 秒 |','|---|---|---|']
        lines += [f"| {r['test']} | {r['result']} | {r.get('seconds','')} |" for r in results]
        lines += ['','覆盖：切换工具/会话/窗口、手动阅读与跟随、筛选、重启 App、同设备重连、新设备隔离、突发日志、缓存保留和内存。',
                  '使用虚构日志与独立模拟设备传输；未操作真实设备或已安装客户端，未打包安装。',
                  '待验收：真实设备、真实断网/USB 插拔、原生 Mac、多小时持续采集。内存回收测试仅将周期由生产的 30 秒缩短至 1 秒。']
        (out/'report.md').write_text('\n'.join(lines)+'\n',encoding='utf-8');print('REPORT '+str(out/'report.md'),flush=True)
    return 0 if report['result']=='PASS' else 1

if __name__=='__main__':sys.exit(main())
