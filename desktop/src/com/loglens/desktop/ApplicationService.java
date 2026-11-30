package com.loglens.desktop;

import com.loglens.core.*;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import java.util.zip.*;

/** Device operations use an immutable target and never read the active session mid-command. */
final class ApplicationService {
    static final class InstalledBundle {
        final String name,path;final long bytes;
        InstalledBundle(String name,String path,long bytes){this.name=name;this.path=path;this.bytes=bytes;}
        String sizeText(){if(bytes<0)return "未知";if(bytes<1024)return bytes+" B";if(bytes<1024L*1024)return String.format(Locale.ROOT,"%.1f KB",bytes/1024d);return String.format(Locale.ROOT,"%.2f MB",bytes/(1024d*1024));}
    }
    static final class Target {
        final Desktop.DeviceInfo device;final AppInfo app;
        Target(Desktop.DeviceInfo device,AppInfo app){if(device==null||!device.online||device.serial.equals("file"))throw new IllegalArgumentException("请先连接并授权设备");this.device=device;this.app=app;}
        String description(){return device.label+" ["+device.serial+"]"+(app==null?"":" · "+app.id);}
    }
    final Desktop owner;final Set<String> busy=ConcurrentHashMap.newKeySet();
    ApplicationService(Desktop owner){this.owner=owner;}
    boolean acquire(Target t){return busy.add(t.device.serial);}void release(Target t){busy.remove(t.device.serial);}boolean busy(String serial){return busy.contains(serial);}
    String android(Target t,long timeout,String... command)throws IOException{List<String> args=new ArrayList<>(Arrays.asList("-s",t.device.serial));args.addAll(Arrays.asList(command));return checked(owner.adb.exec(timeout,args.toArray(new String[0])));}
    String ios(Target t,long timeout,String... command)throws IOException{List<String> args=new ArrayList<>(Arrays.asList(command));args.add("--udid="+t.device.serial.substring(4));return checked(new Adb(owner.ios.path).exec(timeout,args.toArray(new String[0])));}
    static String checked(String output)throws IOException{if(Pattern.compile("(?im)^\\s*(?:Error:|Failure\\s*\\[|Exception|SecurityException|java\\.lang\\.)").matcher(output).find())throw new IOException(output.trim());for(String line:output.split("\\r?\\n"))try{Object value=Json.read(line);if(value instanceof Map){Map<?,?> m=(Map<?,?>)value;String level=Objects.toString(m.get("level"),"");if(level.equalsIgnoreCase("error")||level.equalsIgnoreCase("fatal"))throw new IOException(output.trim());}}catch(IllegalArgumentException ignored){}return output;}
    List<AppInfo> list(Target t,boolean system)throws Exception{
        if(t.device.ios())return iosApps(system?ios(t,30000,"apps","--all"):ios(t,30000,"apps"));
        String value=android(t,30000,"shell","pm","list","packages",system?"-a":"-3","--show-versioncode");List<AppInfo> apps=new ArrayList<>();
        for(String line:value.split("\\r?\\n")){Matcher m=Pattern.compile("^package:([A-Za-z0-9_.-]+)(?:\\s+versionCode:(\\d+))?").matcher(line.trim());if(m.find())apps.add(new AppInfo(m.group(1),m.group(1),"",m.group(2),""));}apps.sort(Comparator.comparing(a->a.id));return apps;
    }
    static List<AppInfo> iosApps(String value)throws IOException{Object parsed=null;try{parsed=Json.read(value.trim());}catch(IllegalArgumentException ignored){}if(!(parsed instanceof List)){for(String line:value.split("\\r?\\n")){try{Object p=Json.read(line.trim());if(p instanceof List){parsed=p;break;}}catch(IllegalArgumentException ignored){}}}if(!(parsed instanceof List))throw new IOException("iOS 未返回有效的已安装应用列表");List<AppInfo> apps=new ArrayList<>();for(Object item:(List<?>)parsed)if(item instanceof Map){Map<?,?> m=(Map<?,?>)item;String id=PackageInfo.str(m,"CFBundleIdentifier");if(AppInfo.validId(id))apps.add(new AppInfo(id,PackageInfo.first(PackageInfo.str(m,"CFBundleDisplayName"),PackageInfo.str(m,"CFBundleName")),PackageInfo.str(m,"CFBundleShortVersionString"),PackageInfo.str(m,"CFBundleVersion"),PackageInfo.str(m,"CFBundleExecutable")));}apps.sort(Comparator.comparing(a->a.name.toLowerCase(Locale.ROOT)));return apps;}
    AppInfo details(Target t,boolean label)throws Exception{
        if(t.app==null)throw new IOException("请先选择当前应用");if(t.device.ios()){for(AppInfo a:list(t,true))if(a.id.equals(t.app.id))return a;throw new IOException("该应用已不在此设备上，请重新选择");}
        String raw=android(t,20000,"shell","dumpsys","package",t.app.id);Matcher v=Pattern.compile("(?m)^\\s*versionName=([^\\r\\n]+)").matcher(raw),c=Pattern.compile("\\bversionCode=(\\d+)").matcher(raw);String version=v.find()?v.group(1).trim():"",build=c.find()?c.group(1):"";String paths=android(t,10000,"shell","pm","path",t.app.id);String remote="";for(String line:paths.split("\\r?\\n"))if(line.startsWith("package:")){remote=line.substring(8).trim();if(remote.endsWith("/base.apk"))break;}if(remote.isEmpty())throw new IOException("该应用已不在此设备上，请重新选择");String name=t.app.name;
        // Only the explicitly selected app is pulled, to a temporary file, to obtain its real label.
        if(label&&name.equals(t.app.id))try{try{String size=android(t,5000,"shell","stat","-c","%s",shellQuote(remote)).trim();if(size.matches("[0-9]+")&&Long.parseLong(size)>64L*1024*1024)label=false;}catch(IOException ignored){}if(!label)return new AppInfo(t.app.id,name,version,build,"");Path temp=Files.createTempFile("loglens-app-label-",".apk");try{byte[] apk=owner.adb.bytes(64*1024*1024,30000,"-s",t.device.serial,"exec-out","cat",shellQuote(remote));Files.write(temp,apk);AppInfo info=PackageInfo.badging(new Adb(PackageInfo.aapt()).exec(30000,"dump","badging",temp.toString()));if(info.id.equals(t.app.id))name=info.name;}finally{Files.deleteIfExists(temp);}}catch(IOException ignored){/* Package ID remains an honest fallback for large or unreadable base APKs. */}
        return new AppInfo(t.app.id,name,version,build,"");
    }
    List<InstalledBundle> installedBundles(Target t)throws Exception{
        requireAndroid(t);requireApp(t);
        String output=android(t,15000,"shell","pm","path",t.app.id);List<InstalledBundle> bundles=new ArrayList<>();
        for(String line:output.split("\\r?\\n")){
            String value=line.trim();if(!value.startsWith("package:"))continue;String path=value.substring(8).trim();if(path.isEmpty()||path.contains("\n")||path.contains("\r"))continue;
            String file=path.substring(path.lastIndexOf('/')+1);if(file.isEmpty())file=path;
            long size=-1;try{String raw=android(t,5000,"shell","stat","-c","%s",shellQuote(path)).trim();if(raw.matches("[0-9]{1,18}"))size=Long.parseLong(raw);}catch(Exception ignored){}
            bundles.add(new InstalledBundle(file,path,size));
        }
        if(bundles.isEmpty())throw new IOException("设备没有返回当前应用的已安装 APK 分包路径；应用可能已卸载或设备不支持 pm path");
        bundles.sort((a,b)->{boolean abase=a.name.equals("base.apk"),bbase=b.name.equals("base.apk");return abase==bbase?a.name.compareToIgnoreCase(b.name):abase?-1:1;});return bundles;
    }
    static String bundleReport(Target target,List<InstalledBundle> bundles){StringBuilder out=new StringBuilder("设备：").append(target.device.label).append("\n包名：").append(target.app.id).append("\n当前安装的 APK 分包（pm path）\n");for(InstalledBundle b:bundles)out.append(b.name).append(" · ").append(b.sizeText()).append("\n").append(b.path).append("\n");return out.toString().trim();}
    String developerStatus(Target t){if(!t.device.ios())return "";try{ios(t,10000,"ps","--apps");return "";}catch(Exception e){return "iOS 启动/停止服务不可用："+e.getMessage()+"。请先自行配置适用的开发服务，再刷新应用列表。";}}
    ForegroundActivity foregroundActivity(Target target)throws IOException {
        requireAndroid(target);
        ForegroundActivity resumed=ForegroundActivity.resumed(android(target,6000,"shell","dumpsys","-t","4","activity","activities"));
        if(resumed!=null)return resumed;
        return ForegroundActivity.focused(android(target,6000,"shell","dumpsys","-t","4","window","windows"));
    }
    String launch(Target t)throws Exception{requireApp(t);if(t.device.ios())return ios(t,30000,"launch",t.app.id);String result=android(t,15000,"shell","cmd","package","resolve-activity","--brief","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER",t.app.id);String component="";for(String line:result.split("\\r?\\n"))if(line.trim().matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.$-]+"))component=line.trim();if(component.isEmpty())throw new IOException("该应用没有可启动的桌面入口");return android(t,30000,"shell","am","start","-W","-n",shellQuote(component));}
    String stop(Target t)throws Exception{requireApp(t);return t.device.ios()?ios(t,20000,"kill",t.app.id):android(t,15000,"shell","am","force-stop",t.app.id);}
    String restart(Target t)throws Exception{requireApp(t);if(t.device.ios())return ios(t,30000,"launch",t.app.id,"--kill-existing");stop(t);return launch(t);}
    String uninstall(Target t)throws Exception{requireApp(t);String r=t.device.ios()?ios(t,120000,"uninstall",t.app.id):android(t,120000,"uninstall",t.app.id);if(!t.device.ios()&&!r.contains("Success"))throw new IOException("卸载未确认成功："+r);return r;}
    static final class ClearDenied extends IOException {
        ClearDenied(IOException cause){super("手机拒绝了 ADB 清空应用数据：当前调试账号没有 CLEAR_APP_USER_DATA 权限。\n请打开系统应用设置，在“存储占用 / 存储”中手动清除数据。\n本次未清空数据。原始设备输出：\n"+cause.getMessage(),cause);}
    }
    String clear(Target t)throws Exception{requireAndroid(t);requireApp(t);try{String r=android(t,30000,"shell","pm","clear",t.app.id);if(!r.trim().equals("Success"))throw new IOException("清空数据失败："+r);return r;}catch(IOException error){String message=Objects.toString(error.getMessage(),"");if(message.contains("CLEAR_APP_USER_DATA")||message.contains("SecurityException")&&message.contains("clear data"))throw new ClearDenied(error);throw error;}}
    String settings(Target t)throws Exception{requireAndroid(t);requireApp(t);return android(t,20000,"shell","am","start","-a","android.settings.APPLICATION_DETAILS_SETTINGS","-d","package:"+t.app.id);}
    String link(Target t,String value)throws Exception{requireAndroid(t);requireApp(t);URI uri=new URI(value);if(uri.getScheme()==null||!uri.getScheme().matches("[A-Za-z][A-Za-z0-9+.-]*")||value.length()>8192||value.matches("(?s).*[\\x00-\\x1f].*"))throw new IOException("请输入有效的完整应用链接");return android(t,30000,"shell","am","start","-W","-a","android.intent.action.VIEW","-d",shellQuote(value),"-p",t.app.id);}
    String install(Target t,PackageInfo pkg)throws Exception{if(t.device.ios()!=pkg.ios)throw new IOException("测试包平台与设备不一致");pkg.unchanged();String result=pkg.ios?ios(t,180000,"install","--path="+pkg.path):android(t,180000,"install","-r",pkg.path.toString());if(!pkg.ios&&!result.contains("Success"))throw new IOException("设备未确认安装成功："+result);return result;}
    static String shellQuote(String value){return "'"+value.replace("'","'\\''")+"'";}
    static void requireApp(Target t)throws IOException{if(t.app==null)throw new IOException("请先选择当前应用");}
    static void requireAndroid(Target t)throws IOException{if(t.device.ios())throw new IOException("此工具仅支持 Android；当前 iOS 接入组件未提供此能力");}
    static String scopedQuery(String previous,Target t)throws IOException{requireApp(t);String scope;if(t.device.ios()){if(t.app.executable.isEmpty())throw new IOException("该应用缺少可验证的进程名称，无法准确关联 iOS 日志；可手动使用 process: 筛选");scope="platform=:iOS & process=:\""+t.app.executable.replace("\\","\\\\").replace("\"","\\\"")+"\"";}else scope="package=:"+t.app.id;return previous.trim().isEmpty()?scope:"("+previous+") & "+scope;}
    static String info(Target t,Map<String,Object> deviceInfo){return (t.app==null?"未选择应用":t.app.name+"\n标识："+t.app.id+"\n版本："+t.app.versionText())+"\n设备："+t.device.label+"\n设备标识："+t.device.serial+"\n系统信息："+Json.write(deviceInfo);}
    void diagnostics(Target t,Path output,LogArchive archive,boolean screenshot)throws Exception{
        Map<String,Object> env=WorkspaceState.map("loglensVersion",DiagnosticBundle.version(),"device",WorkspaceState.map("id",DiagnosticBundle.identity(t.device.serial),"label",t.device.label),"application",t.app==null?"":t.app.id);
        DiagnosticBundle.Snapshot snapshot=new DiagnosticBundle.Snapshot(env,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),archive,t,archive.records.size(),false);
        DiagnosticBundle.prepare(snapshot,new DiagnosticBundle.Options(true,false,false,false,true,screenshot)).write(output,this);
    }

}
