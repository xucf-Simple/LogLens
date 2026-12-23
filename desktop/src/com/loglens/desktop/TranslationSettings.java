package com.loglens.desktop;

import com.loglens.core.Json;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Only explicit connection settings persist; texts and translations stay in memory. */
final class TranslationSettings {
    final Path file;final Codec codec;
    interface Codec {String protect(String key)throws IOException;String unprotect(String encoded)throws IOException;}
    static final class Saved {
        String encoded="",host="",engine=TranslationService.Engine.FREE.id,libreUrl=TranslationService.DEFAULT_LIBRE_URL,libreEncoded="",myMemoryEmail="";
        int port=7890;boolean remember=true;
    }
    TranslationSettings(Path file,Codec codec){this.file=file;this.codec=codec;}
    static TranslationSettings local(){Path home=Paths.get(System.getProperty("loglens.home",System.getProperty("user.dir")));Path helper=home.resolve("LogLensSecrets.exe");if(!Files.isRegularFile(helper)&&Files.isRegularFile(home.resolve("build/LogLensSecrets.exe")))helper=home.resolve("build/LogLensSecrets.exe");return new TranslationSettings(StoragePaths.workspace().toAbsolutePath().getParent().resolve("translation-settings.json"),Platform.windows()?new WindowsCodec(helper):new SessionOnlyCodec());}
    static boolean validUrl(String raw){
        if(raw==null||raw.trim().isEmpty())return false;
        try{
            URI uri=URI.create(raw.trim());
            String scheme=uri.getScheme();
            return scheme!=null&&(scheme.equalsIgnoreCase("http")||scheme.equalsIgnoreCase("https"))
                &&uri.getHost()!=null&&!uri.getHost().isEmpty()&&uri.getUserInfo()==null;
        }catch(IllegalArgumentException e){return false;}
    }
    static boolean validEmail(String raw){
        if(raw==null||raw.isEmpty())return true;
        return raw.length()<=160&&raw.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
    }
    Saved load()throws IOException{
        Saved saved=new Saved();if(!Files.exists(file))return saved;if(Files.size(file)>65536)throw new IOException("翻译设置文件过大");
        try{
            Object raw=Json.read(new String(Files.readAllBytes(file),StandardCharsets.UTF_8));
            if(!(raw instanceof Map))throw new IllegalArgumentException();
            Map<?,?> data=(Map<?,?>)raw;
            Object version=data.get("version");
            if(!(version instanceof Number)||((Number)version).intValue()!=1)throw new IllegalArgumentException();
            saved.encoded=Objects.toString(data.get("protectedKey"),"");
            saved.host=Objects.toString(data.get("proxyHost"),"");
            Object port=data.get("proxyPort");
            if(port instanceof Number)saved.port=((Number)port).intValue();
            saved.remember=!Boolean.FALSE.equals(data.get("rememberKey"));
            String engine=Objects.toString(data.get("engine"),TranslationService.Engine.FREE.id);
            saved.engine=TranslationService.Engine.byId(engine).id;
            String libreUrl=Objects.toString(data.get("libreUrl"),"").trim();
            saved.libreUrl=libreUrl.isEmpty()?TranslationService.DEFAULT_LIBRE_URL:libreUrl;
            saved.libreEncoded=Objects.toString(data.get("protectedLibreKey"),"");
            saved.myMemoryEmail=Objects.toString(data.get("myMemoryEmail"),"").trim();
            if(saved.encoded.length()>8192||saved.libreEncoded.length()>8192
                ||!saved.host.matches("[A-Za-z0-9.\\-:]*")||saved.port<1||saved.port>65535
                ||!validUrl(saved.libreUrl)||!validEmail(saved.myMemoryEmail))throw new IllegalArgumentException();
            return saved;
        }catch(IllegalArgumentException e){throw new IOException("翻译设置文件无效，请重新配置；原文件已保留");}
    }
    void save(String key,String host,int port,boolean remember)throws IOException{
        save(key,host,port,remember,TranslationService.Engine.FREE.id,TranslationService.DEFAULT_LIBRE_URL,"","");
    }
    void save(String key,String host,int port,boolean remember,String engine,String libreUrl,String libreKey,String myMemoryEmail)throws IOException{
        String cleanKey=key==null?"":key.trim();
        String cleanHost=host==null?"":host.trim();
        String cleanLibreUrl=libreUrl==null||libreUrl.trim().isEmpty()?TranslationService.DEFAULT_LIBRE_URL:libreUrl.trim();
        String cleanLibreKey=libreKey==null?"":libreKey.trim();
        String cleanEmail=myMemoryEmail==null?"":myMemoryEmail.trim();
        if(!cleanKey.isEmpty())new TranslationService.Config(cleanKey,cleanHost,port).validate();
        else if(!cleanHost.isEmpty()&&(!cleanHost.matches("[A-Za-z0-9.\\-:]+")||port<1||port>65535))throw new IOException("HTTP 代理配置无效");
        if(!validUrl(cleanLibreUrl))throw new IOException("LibreTranslate 地址无效，须以 http:// 或 https:// 开头");
        if(cleanLibreKey.length()>256||cleanLibreKey.matches(".*[\\r\\n\\t].*"))throw new IOException("LibreTranslate Key 格式无效");
        if(!validEmail(cleanEmail))throw new IOException("MyMemory 联系邮箱格式无效");
        String encoded=remember&&!cleanKey.isEmpty()?codec.protect(cleanKey):"";
        String libreEncoded=remember&&!cleanLibreKey.isEmpty()?codec.protect(cleanLibreKey):"";
        Map<String,Object> payload=WorkspaceState.map(
            "version",1,
            "protectedKey",encoded,
            "rememberKey",remember,
            "proxyHost",cleanHost,
            "proxyPort",port,
            "engine",TranslationService.Engine.byId(engine).id,
            "libreUrl",cleanLibreUrl,
            "protectedLibreKey",libreEncoded,
            "myMemoryEmail",cleanEmail
        );
        StoragePaths.writeJson(file,payload);
    }
    static final class SessionOnlyCodec implements Codec {
        public String protect(String key)throws IOException{throw new IOException("Mac 测试版 API Key 仅供本次运行使用，请取消记住 Key");}
        public String unprotect(String encoded)throws IOException{throw new IOException("此平台不支持恢复 Windows 加密 Key，请重新填写并仅供本次使用");}
    }
    static final class WindowsCodec implements Codec {
        final Path helper;WindowsCodec(Path helper){this.helper=helper.toAbsolutePath();}
        public String protect(String key)throws IOException{return run("protect",key);}
        public String unprotect(String encoded)throws IOException{return run("unprotect",encoded);}
        String run(String mode,String input)throws IOException{
            if(!Files.isRegularFile(helper))throw new IOException("缺少 Windows 凭据加密组件，请使用完整安装包");
            Process process=new ProcessBuilder(helper.toString(),mode).directory(helper.getParent().toFile()).start();
            try{try(OutputStream out=process.getOutputStream()){out.write(input.getBytes(StandardCharsets.UTF_8));}
                if(!process.waitFor(10,TimeUnit.SECONDS)){process.destroyForcibly();throw new IOException("Windows 凭据加密服务响应超时");}
                if(process.exitValue()!=0)throw new IOException("无法在当前 Windows 账户下读取或保存 Key，请重新填写并保存");
                try(InputStream stream=process.getInputStream();ByteArrayOutputStream data=new ByteArrayOutputStream()){byte[] bytes=new byte[512];int count;while((count=stream.read(bytes))!=-1){if(data.size()+count>8192)throw new IOException("凭据加密组件返回内容无效");data.write(bytes,0,count);}return new String(data.toByteArray(),StandardCharsets.UTF_8);}
            }catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException("凭据操作已取消");}
            finally{process.destroy();}
        }
    }
}
