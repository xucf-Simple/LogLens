package com.loglens.desktop;

import com.loglens.core.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.util.*;
import java.util.prefs.*;
import javax.swing.*;

/** One data root. Copy/verify first, activate last; originals are never removed. */
final class StoragePaths {
    static final Path DEFAULT_ROOT=Platform.defaultDataRoot();
    static final String NODE="com/loglens/studio-view-v2";
    static final String[] FOLDERS={"Data","NetworkData","mapping Files","Screenshots","Video","Json","Exports","Temp"};
    private static Path activeRoot;private static Preferences activePrefs;
    static String notice="";
    static Preferences locator(){return Preferences.userRoot().node(NODE);}
    static Path legacy(){String local=System.getenv("LOCALAPPDATA");return Paths.get(local==null?System.getProperty("user.home"):local,"LogLens").toAbsolutePath().normalize();}
    static Path override(){String p=System.getProperty("loglens.statePath");return p==null?null:Paths.get(p);}
    static Path workspace(){if(override()!=null)return override();return activeRoot==null?legacy().resolve("workspace.json"):activeRoot.resolve("Data/workspace.json");}
    static Path activity(){return workspace().toAbsolutePath().getParent().resolve("activity.json");}
    static Path root(){if(override()!=null)return override().toAbsolutePath().getParent();return activeRoot==null?legacy():activeRoot;}
    static Path network(){return activeRoot==null||override()!=null?workspace().toAbsolutePath().getParent().resolve("network"):activeRoot.resolve("NetworkData");}
    static Path scratches(){return activeRoot==null||override()!=null?workspace().toAbsolutePath().getParent().resolve("scratches"):activeRoot.resolve("Temp");}
    static Path directory(String name){Path p=root().resolve(name);try{Files.createDirectories(p);}catch(IOException ignored){}return p;}
    static Path exports(){return workspaceDir("sessions",directory("Exports"));}
    static Path mappings(){return activeRoot==null&&override()==null?DEFAULT_ROOT.resolve("mapping Files"):directory("mapping Files");}
    static Path apiDir(){return workspaceDir("api",network());}
    static Path networkDir(){return workspaceDir("network",network());}
    static Path terminalDir(){
        Path def=Paths.get(System.getProperty("user.home")).toAbsolutePath().normalize();
        return workspaceDir("terminal",def);
    }
    static Path notesDir(){return workspaceDir("notes",root().resolve("Data"));}
    static Path checklistsDir(){return workspaceDir("checklists",root().resolve("Data"));}
    static Path projectsDir(){return workspaceDir("projects",root().resolve("Json"));}
    static Path xmindDir(){return workspaceDir("xmind",root().resolve("Exports").resolve("Xmind"));}
    static String workspacePrefKey(String id){return "workspace.dir."+id;}
    static Path defaultWorkspaceDir(String id){
        switch(id){
            case "sessions": return root().resolve("Exports").toAbsolutePath().normalize();
            case "api": return network().toAbsolutePath().normalize();
            case "network": return network().toAbsolutePath().normalize();
            case "terminal": return Paths.get(System.getProperty("user.home")).toAbsolutePath().normalize();
            case "notes": return root().resolve("Data").toAbsolutePath().normalize();
            case "checklists": return root().resolve("Data").toAbsolutePath().normalize();
            case "projects": return root().resolve("Json").toAbsolutePath().normalize();
            case "xmind": return root().resolve("Exports").resolve("Xmind").toAbsolutePath().normalize();
            default: return root().toAbsolutePath().normalize();
        }
    }
    static Path workspaceDir(String id,Path fallback){
        if(override()!=null)return fallback.toAbsolutePath().normalize();
        try{
            String custom=preferences().get(workspacePrefKey(id),"").trim();
            if(!custom.isEmpty()){
                Path p=Paths.get(custom).toAbsolutePath().normalize();
                if(p.isAbsolute())return p;
            }
        }catch(Exception ignored){}
        return fallback.toAbsolutePath().normalize();
    }
    static boolean isCustomWorkspaceDir(String id){
        if(override()!=null)return false;
        try{return !preferences().get(workspacePrefKey(id),"").trim().isEmpty();}
        catch(Exception ignored){return false;}
    }
    static void setWorkspaceDir(String id,Path target,String copyFileName)throws IOException{
        Path oldDir=workspaceDir(id,defaultWorkspaceDir(id));
        Path next=target==null?defaultWorkspaceDir(id):target.toAbsolutePath().normalize();
        Files.createDirectories(next);
        if(copyFileName!=null&&!copyFileName.isEmpty()&&!oldDir.equals(next)){
            Path src=oldDir.resolve(copyFileName),dst=next.resolve(copyFileName);
            if(Files.isRegularFile(src)&&!Files.exists(dst)){
                atomic(dst,Files.readAllBytes(src));
            }
        }
        if(target==null)preferences().remove(workspacePrefKey(id));
        else preferences().put(workspacePrefKey(id),next.toString());
        try{preferences().flush();}catch(Exception ignored){}
    }
    static Preferences preferences(){return activePrefs==null||override()!=null?locator():activePrefs;}
    static synchronized void initialize(){
        if(override()!=null)return;
        initialize(locator(),legacy(),DEFAULT_ROOT);
    }
    static synchronized void initialize(Preferences old,Path legacyRoot,Path defaultRoot){
        Path previous=null;notice="";
        try{
            String saved=old.get("dataRoot","");if(!saved.isEmpty())previous=Paths.get(saved).toAbsolutePath().normalize();
            String pending=old.get("pendingDataRoot","");
            Path target=Paths.get(pending.isEmpty()?(previous==null?defaultRoot.toString():previous.toString()):pending).toAbsolutePath().normalize();
            boolean current=previous!=null&&previous.equals(target)&&Files.isRegularFile(target.resolve("Data/migration.json"));
            // A missing registry locator does not undo an already committed migration.
            // Only recover the known default root, never an explicit migration destination.
            if(previous==null&&pending.isEmpty()&&Files.isRegularFile(target.resolve("Data/migration.json")))current=true;
            if(current)validateCommitted(target);
            if(!current)migrate(previous==null?legacyRoot:previous,previous!=null,target,snapshot(previous==null?old:new DataPreferences(previous.resolve("Data/preferences.json"))));
            DataPreferences prefs=new DataPreferences(target.resolve("Data/preferences.json"));
            old.put("dataRoot",target.toString());old.remove("pendingDataRoot");old.flush();
            activePrefs=prefs;activeRoot=target;
        }catch(Exception error){
            activePrefs=null;activeRoot=null;
            if(previous!=null)try{activePrefs=new DataPreferences(previous.resolve("Data/preferences.json"));activeRoot=previous;}catch(Exception ignored){}
            notice="数据目录迁移未完成，继续使用原位置："+root()+"。原文件已保留。原因："+error.getMessage();
        }
    }
    static void validateCommitted(Path target)throws IOException{
        Path marker=target.resolve("Data/migration.json"),prefs=target.resolve("Data/preferences.json"),state=target.resolve("Data/workspace.json");
        try{
            if(!Files.isRegularFile(marker,LinkOption.NOFOLLOW_LINKS)||!Files.isRegularFile(prefs,LinkOption.NOFOLLOW_LINKS))throw new IOException("数据目录缺少迁移凭据或偏好配置，请检查目录或恢复备份");
            Object value=Json.read(new String(Files.readAllBytes(marker),StandardCharsets.UTF_8));
            if(!(value instanceof Map))throw new IOException("迁移凭据不是对象");Map<?,?> report=(Map<?,?>)value;
            if(!(report.get("version") instanceof Number)||((Number)report.get("version")).intValue()!=1||!Boolean.TRUE.equals(report.get("originalsRetained"))||!(report.get("files") instanceof List)||!target.equals(Paths.get(Objects.toString(report.get("destination"),"")).toAbsolutePath().normalize()))throw new IOException("迁移凭据与当前数据目录不一致，未自动切换");
            new DataPreferences(prefs);
            if(Files.exists(state,LinkOption.NOFOLLOW_LINKS)&&(!Files.isRegularFile(state,LinkOption.NOFOLLOW_LINKS)||!(Json.read(new String(Files.readAllBytes(state),StandardCharsets.UTF_8)) instanceof Map)))throw new IOException("会话配置无效，未自动切换数据目录");
        }catch(IOException e){throw e;}catch(Exception e){throw new IOException("数据目录校验失败："+e.getMessage(),e);}
    }
    static Map<String,String> snapshot(Preferences preferences)throws BackingStoreException{Map<String,String> result=new LinkedHashMap<>();for(String key:preferences.keys())if(!key.equals("dataRoot")&&!key.equals("pendingDataRoot"))result.put(key,preferences.get(key,""));return result;}
    static void migrate(Path source,boolean unified,Path destination,Map<String,String> preferences)throws IOException{
        source=source.toAbsolutePath().normalize();destination=destination.toAbsolutePath().normalize();
        if(source.equals(destination)||destination.startsWith(source))throw new IOException("新目录不能位于原数据目录内");
        for(String name:FOLDERS)Files.createDirectories(destination.resolve(name));
        List<Object> receipts=new ArrayList<>();
        if(unified){for(String name:FOLDERS)copyTree(source.resolve(name),destination.resolve(name),receipts,"Data/preferences.json","Data/migration.json");}
        else{
            copyFile(source.resolve("workspace.json"),destination.resolve("Data/workspace.json"),receipts);
            copyFile(source.resolve("translation-settings.json"),destination.resolve("Data/translation-settings.json"),receipts);
            copyTree(source.resolve("network"),destination.resolve("NetworkData"),receipts);
            copyTree(source.resolve("scratches"),destination.resolve("Temp"),receipts);
            String media=preferences.get("mediaFolder");
            if(media!=null&&!media.trim().isEmpty()){
                Path folder=Paths.get(media).toAbsolutePath().normalize();
                if(Files.isDirectory(folder))try(DirectoryStream<Path> files=Files.newDirectoryStream(folder)){
                    for(Path file:files){String name=file.getFileName().toString().toLowerCase(Locale.ROOT);String type=name.matches(".*\\.(png|jpg|jpeg|webp)$")?"Screenshots":name.matches(".*\\.(mp4|mkv|webm)$")?"Video":null;
                        if(type!=null&&!file.toAbsolutePath().normalize().equals(destination.resolve(type).resolve(file.getFileName())))copyFile(file,destination.resolve(type).resolve(file.getFileName()),receipts);
                    }
                }
            }
        }
        Map<String,String> saved=new LinkedHashMap<>(preferences);saved.put("recordFolder",destination.resolve("Video").toString());saved.put("screenshotFolder",destination.resolve("Screenshots").toString());
        byte[] prefs=Json.write(saved).getBytes(StandardCharsets.UTF_8);copyBytes(destination.resolve("Data/preferences.json"),prefs);
        // Receipt is committed only after all files and the preference snapshot pass verification.
        Map<String,Object> report=new LinkedHashMap<>();report.put("version",1);report.put("source",source.toString());report.put("destination",destination.toString());report.put("time",new Date().toString());report.put("originalsRetained",true);report.put("files",receipts);
        writeJson(destination.resolve("Data/migration.json"),report);
    }
    static void copyTree(Path source,Path destination,List<Object> receipts,String... excludes)throws IOException{
        if(!Files.exists(source,LinkOption.NOFOLLOW_LINKS))return;
        if(Files.isSymbolicLink(source))throw new IOException("数据目录含链接，未迁移："+source);
        Files.walkFileTree(source,new SimpleFileVisitor<Path>(){
            public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes attrs)throws IOException{if(attrs.isSymbolicLink())throw new IOException("数据目录含链接："+dir);Files.createDirectories(destination.resolve(source.relativize(dir)));return FileVisitResult.CONTINUE;}
            public FileVisitResult visitFile(Path file,BasicFileAttributes attrs)throws IOException{
                Path target=destination.resolve(source.relativize(file));String relative=target.getParent().getFileName()+"/"+target.getFileName();if(!Arrays.asList(excludes).contains(relative))copyFile(file,target,receipts);return FileVisitResult.CONTINUE;
            }
        });
    }
    static void copyFile(Path source,Path target,List<Object> receipts)throws IOException{
        if(!Files.exists(source,LinkOption.NOFOLLOW_LINKS))return;if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS))throw new IOException("不是普通数据文件："+source);
        String hash=digest(source);Files.createDirectories(target.getParent());
        if(Files.exists(target)){if(!Files.isRegularFile(target)||!hash.equals(digest(target)))throw new IOException("目标存在不同内容，未覆盖："+target);}
        else{Path stage=Files.createTempFile(target.getParent(),".migration-",".tmp");try{Files.copy(source,stage,StandardCopyOption.REPLACE_EXISTING);if(!hash.equals(digest(stage)))throw new IOException("复制校验失败："+source);Files.move(stage,target);}finally{Files.deleteIfExists(stage);}}
        if(!hash.equals(digest(source))||!hash.equals(digest(target)))throw new IOException("迁移期间文件变化："+source);
        Map<String,Object> entry=new LinkedHashMap<>();entry.put("source",source.toString());entry.put("target",target.toString());entry.put("sha256",hash);entry.put("bytes",Files.size(target));receipts.add(entry);
    }
    static String digest(Path path)throws IOException{try{MessageDigest hash=MessageDigest.getInstance("SHA-256");try(InputStream in=Files.newInputStream(path)){byte[] block=new byte[65536];int count;while((count=in.read(block))!=-1)hash.update(block,0,count);}StringBuilder out=new StringBuilder();for(byte b:hash.digest())out.append(String.format("%02x",b&255));return out.toString();}catch(NoSuchAlgorithmException e){throw new IOException(e);}}
    static void copyBytes(Path path,byte[] value)throws IOException{if(Files.exists(path)){if(!Arrays.equals(value,Files.readAllBytes(path)))throw new IOException("目标偏好配置已存在，未覆盖："+path);return;}atomic(path,value);}
    static void writeJson(Path path,Object value)throws IOException{atomic(path,Json.write(value).getBytes(StandardCharsets.UTF_8));}
    static void atomic(Path path,byte[] bytes)throws IOException{Files.createDirectories(path.toAbsolutePath().getParent());Path stage=Files.createTempFile(path.toAbsolutePath().getParent(),".loglens-",".tmp");try{Files.write(stage,bytes);try{Files.move(stage,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(stage,path,StandardCopyOption.REPLACE_EXISTING);}}finally{Files.deleteIfExists(stage);}}
    static void show(Desktop owner){
        JPanel panel=new JPanel(new java.awt.BorderLayout(8,12));JTextArea details=new JTextArea("当前数据根目录：\n"+root()+"\n\nData：会话、收藏、偏好设置\nNetworkData：接口集合、网络配置、证书与临时响应\nmapping Files：混淆映射\nScreenshots：截图    Video：录屏\nJson：JSON 文档与格式转换导出\nExports：其他导出文件    Temp：临时编辑文件\n\n更换目录在下次启动时复制并校验，原目录保留。\n实时日志缓存在内存中。主动复制的日志保存在本机活动中，完整会话可主动导出。");details.setEditable(false);details.setOpaque(false);panel.add(details);JPanel actions=Desktop.flow();actions.add(ToolLayout.action("打开数据目录",()->{try{java.awt.Desktop.getDesktop().open(root().toFile());}catch(Exception e){owner.globalMessage(e.getMessage());}}));actions.add(ToolLayout.action("更换目录…",()->{JFileChooser c=new JFileChooser(root().toFile());c.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);if(c.showOpenDialog(owner.frame)!=JFileChooser.APPROVE_OPTION)return;Path target=c.getSelectedFile().toPath().toAbsolutePath().normalize();if(target.equals(root()))return;if(target.startsWith(root())){JOptionPane.showMessageDialog(owner.frame,"新目录不能位于当前数据目录内。");return;}try{locator().put("pendingDataRoot",target.toString());locator().flush();JOptionPane.showMessageDialog(owner.frame,"已设置下次启动迁移到：\n"+target+"\n本次仍使用当前目录，原文件不会删除。");}catch(Exception e){JOptionPane.showMessageDialog(owner.frame,e.getMessage());}}));panel.add(actions,java.awt.BorderLayout.SOUTH);JOptionPane.showMessageDialog(owner.frame,panel,"数据存储",JOptionPane.PLAIN_MESSAGE);
    }
}
