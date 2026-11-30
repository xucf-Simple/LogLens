package com.loglens.desktop;

import com.loglens.core.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Only explicit connection settings persist; texts and translations stay in memory. */
final class TranslationSettings {
    final Path file;final Codec codec;
    interface Codec {String protect(String key)throws IOException;String unprotect(String encoded)throws IOException;}
    static final class Saved {String encoded="",host="";int port=7890;boolean remember=true;}
    TranslationSettings(Path file,Codec codec){this.file=file;this.codec=codec;}
    static TranslationSettings local(){Path home=Paths.get(System.getProperty("loglens.home",System.getProperty("user.dir")));Path helper=home.resolve("LogLensSecrets.exe");if(!Files.isRegularFile(helper)&&Files.isRegularFile(home.resolve("build/LogLensSecrets.exe")))helper=home.resolve("build/LogLensSecrets.exe");return new TranslationSettings(StoragePaths.workspace().toAbsolutePath().getParent().resolve("translation-settings.json"),Platform.windows()?new WindowsCodec(helper):new SessionOnlyCodec());}
    Saved load()throws IOException{
        Saved saved=new Saved();if(!Files.exists(file))return saved;if(Files.size(file)>65536)throw new IOException("翻译设置文件过大");
        try{Object raw=Json.read(new String(Files.readAllBytes(file),StandardCharsets.UTF_8));if(!(raw instanceof Map))throw new IllegalArgumentException();Map<?,?> data=(Map<?,?>)raw;Object version=data.get("version");if(!(version instanceof Number)||((Number)version).intValue()!=1)throw new IllegalArgumentException();saved.encoded=Objects.toString(data.get("protectedKey"),"");saved.host=Objects.toString(data.get("proxyHost"),"");Object port=data.get("proxyPort");if(port instanceof Number)saved.port=((Number)port).intValue();saved.remember=!Boolean.FALSE.equals(data.get("rememberKey"));if(saved.encoded.length()>8192||!saved.host.matches("[A-Za-z0-9.\\-:]*")||saved.port<1||saved.port>65535)throw new IllegalArgumentException();return saved;}
        catch(IllegalArgumentException e){throw new IOException("翻译设置文件无效，请重新配置；原文件已保留");}
    }
    void save(String key,String host,int port,boolean remember)throws IOException{
        if(!key.isEmpty())new TranslationService.Config(key,host,port).validate();else if(!host.isEmpty()&&(!host.matches("[A-Za-z0-9.\\-:]+")||port<1||port>65535))throw new IOException("HTTP 代理配置无效");
        String encoded=remember&&!key.isEmpty()?codec.protect(key):"";
        StoragePaths.writeJson(file,WorkspaceState.map("version",1,"protectedKey",encoded,"rememberKey",remember,"proxyHost",host,"proxyPort",port));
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
