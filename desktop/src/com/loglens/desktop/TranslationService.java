package com.loglens.desktop;

import com.loglens.core.Json;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.List;

/** Explicit Google Cloud Translation Basic requests, independent of log capture. */
final class TranslationService {
    static final int MAX_CHARACTERS=20000,MAX_RESPONSE=1024*1024,CACHE_BYTES=1024*1024;
    static final long CACHE_TTL=30*60*1000L;
    static final class Config {
        final String key,host;final int port;
        Config(String key,String host,int port){this.key=key==null?"":key.trim();this.host=host==null?"":host.trim();this.port=port;}
        void validate(){
            if(key.isEmpty())throw new IllegalArgumentException("请先在翻译设置中填写 Google API Key");
            if(!key.matches("[A-Za-z0-9_-]{20,256}"))throw new IllegalArgumentException("API Key 格式无效，请核对复制的完整内容");
            if(!host.isEmpty()&&(host.length()>253||!host.matches("[A-Za-z0-9.\\-:]+")||port<1||port>65535))throw new IllegalArgumentException("请填写有效的 HTTP 代理主机和端口");
        }
    }
    static final class Call {
        volatile boolean cancelled;private HttpURLConnection connection;
        synchronized void attach(HttpURLConnection next)throws InterruptedIOException{check();connection=next;}
        void cancel(){final HttpURLConnection active;synchronized(this){if(cancelled)return;cancelled=true;active=connection;}if(active!=null){Thread stop=new Thread(active::disconnect,"loglens-translation-cancel");stop.setDaemon(true);stop.start();}}
        void check()throws InterruptedIOException{if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException("翻译请求已取消");}
    }
    static final class Reply {
        final String text,detected;final boolean cached;
        Reply(String text,String detected,boolean cached){this.text=text;this.detected=detected;this.cached=cached;}
    }
    static final class Language {
        final String code,name;
        Language(String code,String name){this.code=code;this.name=name;}
        public String toString(){return name+" ("+code+")";}
    }
    interface Transport {String request(String method,String suffix,Map<String,Object> body,Config config,Call call)throws IOException;}
    final Transport transport;
    final LinkedHashMap<String,Entry> cache=new LinkedHashMap<>(16,.75f,true);int cacheBytes;
    static final class Entry {final Reply value;final long time=System.currentTimeMillis();final int bytes;Entry(Reply v,int bytes){value=v;this.bytes=bytes;}}
    TranslationService(){this(new HttpTransport("https://translation.googleapis.com/language/translate/v2"));}
    TranslationService(Transport transport){this.transport=transport;}
    static void validateText(String text,String source,String target){
        if(text==null||text.trim().isEmpty())throw new IllegalArgumentException("请输入或从日志中带入待翻译文本");
        if(text.codePointCount(0,text.length())>MAX_CHARACTERS)throw new IllegalArgumentException("单次最多翻译 20000 个字符，请分段翻译");
        if(!language(target)||!"auto".equals(source)&&!language(source))throw new IllegalArgumentException("请选择有效的源语言和目标语言");
        if(source.equalsIgnoreCase(target))throw new IllegalArgumentException("源语言与目标语言相同，请选择其他目标语言");
    }
    static boolean language(String code){return code!=null&&code.matches("[A-Za-z]{2,8}(?:-[A-Za-z0-9]{2,8}){0,2}");}
    Reply translate(String text,String source,String target,Config config,Call call)throws IOException{
        validateText(text,source,target);config.validate();call.check();String id=digest(config.key+"\0"+source+"\0"+target+"\0"+text);
        synchronized(this){Entry hit=cache.get(id);if(hit!=null){if(System.currentTimeMillis()-hit.time<CACHE_TTL)return new Reply(hit.value.text,hit.value.detected,true);cache.remove(id);cacheBytes-=hit.bytes;}}
        Map<String,Object> body=WorkspaceState.map("q",text,"target",target,"format","text","model","nmt");if(!source.equals("auto"))body.put("source",source);
        Map<?,?> root=object(transport.request("POST","",body,config,call));call.check();Object values=object(root.get("data")).get("translations");
        if(!(values instanceof List)||((List<?>)values).size()!=1)throw invalid();Map<?,?> value=object(((List<?>)values).get(0));Object translated=value.get("translatedText");
        if(!(translated instanceof String))throw invalid();String detected=Objects.toString(value.get("detectedSourceLanguage"),source.equals("auto")?"":source);if(!detected.isEmpty()&&!language(detected))detected="";
        Reply reply=new Reply(entities((String)translated),detected,false);call.check();int bytes=(text.length()+reply.text.length())*2;
        if(bytes<=CACHE_BYTES)synchronized(this){Entry old=cache.put(id,new Entry(reply,bytes));if(old!=null)cacheBytes-=old.bytes;cacheBytes+=bytes;while(cache.size()>64||cacheBytes>CACHE_BYTES){String first=cache.keySet().iterator().next();cacheBytes-=cache.remove(first).bytes;}}
        return reply;
    }
    List<Language> languages(Config config,Call call)throws IOException{
        config.validate();Map<?,?> root=object(transport.request("GET","/languages?target=zh-CN&model=nmt",null,config,call));call.check();Object values=object(root.get("data")).get("languages");
        if(!(values instanceof List)||((List<?>)values).size()>1000)throw invalid();List<Language> result=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(Object raw:(List<?>)values){Map<?,?> value=object(raw);String code=Objects.toString(value.get("language"),""),name=Objects.toString(value.get("name"),code);if(language(code)&&seen.add(code))result.add(new Language(code,name.length()>100?code:name));}
        if(result.isEmpty())throw invalid();return result;
    }
    synchronized void clearCache(){cache.clear();cacheBytes=0;}
    static String digest(String value){try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));return Base64.getEncoder().encodeToString(bytes);}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    static IOException invalid(){return new IOException("Google 翻译返回内容无效，请稍后重试");}
    static Map<?,?> object(Object value)throws IOException{if(!(value instanceof Map))throw invalid();return (Map<?,?>)value;}
    static Map<?,?> object(String text)throws IOException{try{return object(Json.read(text));}catch(IllegalArgumentException e){throw invalid();}}
    static String entities(String text){
        StringBuilder out=new StringBuilder();for(int i=0;i<text.length();){char c=text.charAt(i);if(c!='&'){out.append(c);i++;continue;}int end=text.indexOf(';',i+1);if(end<0||end-i>16){out.append(c);i++;continue;}String entity=text.substring(i+1,end);Integer code=null;
            switch(entity){case "amp":code=38;break;case "lt":code=60;break;case "gt":code=62;break;case "quot":code=34;break;case "apos":code=39;break;case "nbsp":code=160;break;default:try{if(entity.startsWith("#x")||entity.startsWith("#X"))code=Integer.parseInt(entity.substring(2),16);else if(entity.startsWith("#"))code=Integer.parseInt(entity.substring(1));}catch(NumberFormatException ignored){}}
            if(code!=null&&Character.isValidCodePoint(code)&&!(code>=0xD800&&code<=0xDFFF)){out.appendCodePoint(code);i=end+1;}else {out.append(c);i++;}}
        return out.toString();
    }
    static final class HttpTransport implements Transport {
        final String endpoint;final int connectTimeout,readTimeout;
        HttpTransport(String endpoint){this(endpoint,10000,20000);}
        HttpTransport(String endpoint,int connectTimeout,int readTimeout){this.endpoint=endpoint;this.connectTimeout=connectTimeout;this.readTimeout=readTimeout;}
        public String request(String method,String suffix,Map<String,Object> body,Config config,Call call)throws IOException{
            config.validate();call.check();URL url=new URL(endpoint+suffix);Proxy proxy=config.host.isEmpty()?Proxy.NO_PROXY:new Proxy(Proxy.Type.HTTP,InetSocketAddress.createUnresolved(config.host,config.port));
            HttpURLConnection connection=(HttpURLConnection)url.openConnection(proxy);call.attach(connection);
            try{connection.setConnectTimeout(connectTimeout);connection.setReadTimeout(readTimeout);connection.setInstanceFollowRedirects(false);connection.setRequestMethod(method);connection.setRequestProperty("X-Goog-Api-Key",config.key);connection.setRequestProperty("Accept","application/json");
                if(body!=null){byte[] bytes=Json.write(body).getBytes(StandardCharsets.UTF_8);connection.setDoOutput(true);connection.setRequestProperty("Content-Type","application/json; charset=utf-8");connection.setFixedLengthStreamingMode(bytes.length);try(OutputStream stream=connection.getOutputStream()){call.check();stream.write(bytes);}}
                call.check();int status=connection.getResponseCode();InputStream raw=status>=200&&status<300?connection.getInputStream():connection.getErrorStream();String response="";
                if(raw!=null)try(InputStream stream=raw;ByteArrayOutputStream data=new ByteArrayOutputStream()){byte[] bytes=new byte[4096];int count;while((count=stream.read(bytes))!=-1){call.check();if(data.size()+count>MAX_RESPONSE)throw new IOException("翻译响应过大，已停止读取");data.write(bytes,0,count);}response=new String(data.toByteArray(),StandardCharsets.UTF_8);}
                call.check();if(status<200||status>=300)throw failure(status,response,config.key);return response;
            }catch(SocketTimeoutException e){throw new IOException("连接 Google 翻译超时，请检查网络或 HTTP 代理后重试");}
            catch(IOException e){call.check();if(e instanceof UnknownHostException||e instanceof ConnectException||e instanceof javax.net.ssl.SSLException)throw new IOException("无法连接 Google 翻译，请检查网络、HTTP 代理及系统时间");throw e;}
            finally{connection.disconnect();}
        }
    }
    static IOException failure(int code,String body,String key){
        String detail="";try{Object value=object(object(body).get("error")).get("message");if(value instanceof String)detail=((String)value).replace(key,"[Key 已隐藏]").replaceAll("[\\r\\n\\t]"," ");}catch(IOException ignored){}
        if(detail.length()>250)detail=detail.substring(0,250)+"…";
        String message=code==401||code==403?"访问被拒绝，请检查 API Key、API 启用状态、结算及 Key 限制":code==429?"请求达到配额或速率限制，请稍后重试或检查 Google Cloud 配额":code==400?"翻译参数无效，请核对文本和所选语言":code>=300&&code<400?"Google 翻译返回重定向，已停止请求":code>=500?"Google 翻译服务暂时不可用，请稍后重试":"Google 翻译请求失败";
        return new IOException(message+"（HTTP "+code+"）"+(detail.isEmpty()?"":" · "+detail));
    }
}
