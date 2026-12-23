package com.loglens.desktop;

import com.loglens.core.Json;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.List;

/** Multi-engine translation client (MyMemory free, AI, local LibreTranslate, Google Cloud API). */
final class TranslationService {
    static final int MAX_CHARACTERS=20000,MAX_RESPONSE=1024*1024,CACHE_BYTES=1024*1024,MYMEMORY_CHUNK_BYTES=420;
    static final long CACHE_TTL=30*60*1000L;
    static final String DEFAULT_MYMEMORY_URL="https://api.mymemory.translated.net/get";
    static final String DEFAULT_LIBRE_URL="http://localhost:5000/translate";

    enum Engine {
        FREE("free","免 Key 免费翻译（MyMemory）"),
        AI("ai","AI 大模型翻译（复用 AI 配置）"),
        LIBRE("libre","本地 LibreTranslate（离线自托管）"),
        GOOGLE_API("google","Google Cloud 官方 API"),
        WEB("web","Google 网页快捷翻译（浏览器）");
        final String id,label;
        Engine(String id,String label){this.id=id;this.label=label;}
        public String toString(){return label;}
        static Engine byId(String id){
            if(id!=null)for(Engine e:values())if(e.id.equalsIgnoreCase(id.trim()))return e;
            return FREE;
        }
    }

    static final class Config {
        final String key,host,libreUrl,libreKey,myMemoryEmail;
        final int port;
        final Engine engine;
        Config(String key,String host,int port){
            this(key,host,port,Engine.FREE,DEFAULT_LIBRE_URL,"","");
        }
        Config(String key,String host,int port,Engine engine,String libreUrl,String libreKey,String myMemoryEmail){
            this.key=key==null?"":key.trim();
            this.host=host==null?"":host.trim();
            this.port=port;
            this.engine=engine==null?Engine.FREE:engine;
            this.libreUrl=libreUrl==null||libreUrl.trim().isEmpty()?DEFAULT_LIBRE_URL:libreUrl.trim();
            this.libreKey=libreKey==null?"":libreKey.trim();
            this.myMemoryEmail=myMemoryEmail==null?"":myMemoryEmail.trim();
        }
        void validateProxy(){
            if(!host.isEmpty()&&(host.length()>253||!host.matches("[A-Za-z0-9.\\-:]+")||port<1||port>65535))
                throw new IllegalArgumentException("请填写有效的 HTTP 代理主机和端口");
        }
        void validate(){
            if(key.isEmpty())throw new IllegalArgumentException("请先在翻译设置中填写 Google API Key");
            if(!key.matches("[A-Za-z0-9_-]{20,256}"))throw new IllegalArgumentException("API Key 格式无效，请核对复制的完整内容");
            validateProxy();
        }
        void validateLibre(){
            if(!TranslationSettings.validUrl(libreUrl))
                throw new IllegalArgumentException("请填写有效的 LibreTranslate 接口地址（http:// 或 https://）");
            if(libreKey.length()>256||libreKey.matches(".*[\\r\\n\\t].*"))
                throw new IllegalArgumentException("LibreTranslate Key 格式无效");
            validateProxy();
        }
        void validateMyMemory(){
            if(!TranslationSettings.validEmail(myMemoryEmail))
                throw new IllegalArgumentException("MyMemory 联系邮箱格式无效");
            validateProxy();
        }
    }

    static final class Call {
        volatile boolean cancelled;private HttpURLConnection connection;private Process process;
        synchronized void attach(HttpURLConnection next)throws InterruptedIOException{check();connection=next;}
        synchronized void attach(Process next)throws InterruptedIOException{check();process=next;}
        void cancel(){
            final HttpURLConnection active;final Process proc;
            synchronized(this){if(cancelled)return;cancelled=true;active=connection;proc=process;}
            if(active!=null){Thread stop=new Thread(active::disconnect,"loglens-translation-cancel");stop.setDaemon(true);stop.start();}
            if(proc!=null){Thread stop=new Thread(proc::destroyForcibly,"loglens-translation-proc-cancel");stop.setDaemon(true);stop.start();}
        }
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

    static final class Chunk {
        final String text,separator;
        Chunk(String text,String separator){this.text=text;this.separator=separator;}
    }

    interface Transport {String request(String method,String suffix,Map<String,Object> body,Config config,Call call)throws IOException;}
    final Transport transport;
    final LinkedHashMap<String,Entry> cache=new LinkedHashMap<>(16,.75f,true);int cacheBytes;
    String myMemoryEndpoint=DEFAULT_MYMEMORY_URL;
    int httpConnectTimeout=10000,httpReadTimeout=20000;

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

    Reply getCache(String id){
        synchronized(this){
            Entry hit=cache.get(id);
            if(hit!=null){
                if(System.currentTimeMillis()-hit.time<CACHE_TTL)return new Reply(hit.value.text,hit.value.detected,true);
                cache.remove(id);cacheBytes-=hit.bytes;
            }
        }
        return null;
    }

    void putCache(String id,String sourceText,Reply reply){
        int bytes=(sourceText.length()+reply.text.length())*2;
        if(bytes<=CACHE_BYTES)synchronized(this){
            Entry old=cache.put(id,new Entry(reply,bytes));
            if(old!=null)cacheBytes-=old.bytes;
            cacheBytes+=bytes;
            while(cache.size()>64||cacheBytes>CACHE_BYTES){
                String first=cache.keySet().iterator().next();
                cacheBytes-=cache.remove(first).bytes;
            }
        }
    }

    /** Dispatches translation to the selected in-app engine. */
    Reply translate(Engine engine,String text,String source,String target,Config config,LogAiService ai,Call call)throws IOException{
        Engine active=engine==null?Engine.FREE:engine;
        switch(active){
            case FREE:return translateFree(text,source,target,config,call);
            case AI:return translateAi(text,source,target,ai,call);
            case LIBRE:return translateLibre(text,source,target,config,call);
            case GOOGLE_API:return translate(text,source,target,config,call);
            default:throw new IllegalArgumentException("网页快捷翻译请在浏览器中使用，或切换到端内引擎");
        }
    }

    /** Official Google Cloud Translation Basic v2 request. */
    Reply translate(String text,String source,String target,Config config,Call call)throws IOException{
        validateText(text,source,target);config.validate();call.check();
        String id=digest("google\0"+config.key+"\0"+source+"\0"+target+"\0"+text);
        Reply cached=getCache(id);if(cached!=null)return cached;
        Map<String,Object> body=WorkspaceState.map("q",text,"target",target,"format","text","model","nmt");if(!source.equals("auto"))body.put("source",source);
        Map<?,?> root=object(transport.request("POST","",body,config,call));call.check();Object values=object(root.get("data")).get("translations");
        if(!(values instanceof List)||((List<?>)values).size()!=1)throw invalid();Map<?,?> value=object(((List<?>)values).get(0));Object translated=value.get("translatedText");
        if(!(translated instanceof String))throw invalid();String detected=Objects.toString(value.get("detectedSourceLanguage"),source.equals("auto")?"":source);if(!detected.isEmpty()&&!language(detected))detected="";
        Reply reply=new Reply(entities((String)translated),detected,false);call.check();
        putCache(id,text,reply);
        return reply;
    }

    /** Zero-config in-app free translation powered by MyMemory API with automatic UTF-8 chunking. */
    Reply translateFree(String text,String source,String target,Config config,Call call)throws IOException{
        validateText(text,source,target);config.validateMyMemory();call.check();
        String id=digest("free\0"+myMemoryEndpoint+"\0"+config.myMemoryEmail+"\0"+source+"\0"+target+"\0"+text);
        Reply cached=getCache(id);if(cached!=null)return cached;
        String resolvedSource="auto".equals(source)?detectLanguage(text,target):source;
        if("auto".equals(source)&&sameBaseLanguage(resolvedSource,target)){
            Reply same=new Reply(text,resolvedSource,false);
            putCache(id,text,same);
            return same;
        }
        String langPair=normalizeMyMemoryLang(resolvedSource)+"|"+normalizeMyMemoryLang(target);
        List<Chunk> chunks=splitChunks(text,MYMEMORY_CHUNK_BYTES);
        StringBuilder combined=new StringBuilder(text.length());
        for(Chunk chunk:chunks){
            call.check();
            if(chunk.text.trim().isEmpty()){
                combined.append(chunk.text).append(chunk.separator);
                continue;
            }
            String queryUrl=myMemoryEndpoint+(myMemoryEndpoint.contains("?")?"&":"?")
                +"q="+urlEncode(chunk.text)
                +"&langpair="+urlEncode(langPair)
                +(config.myMemoryEmail.isEmpty()?"":"&de="+urlEncode(config.myMemoryEmail));
            String raw=httpRequest("GET",queryUrl,null,config,call,false,"免费翻译（MyMemory）","");
            Map<?,?> root=object(raw,"免费翻译返回内容无效，请稍后重试");
            Object quotaFinished=root.get("quotaFinished");
            int status=parseIntStatus(root.get("responseStatus"),200);
            String details=Objects.toString(root.get("responseDetails"),"").replaceAll("[\\r\\n\\t]"," ").trim();
            if(Boolean.TRUE.equals(quotaFinished)||status==429){
                throw new IOException("免费翻译（MyMemory）今日免费额度已达上限，可切换为「AI 大模型翻译」或「本地 LibreTranslate」，或在引擎设置中填写邮箱提升额度");
            }
            if(status!=200){
                throw new IOException("免费翻译请求失败（状态 "+status+"）"+(details.isEmpty()?"":" · "+trimError(details)));
            }
            Object rd=root.get("responseData");
            if(!(rd instanceof Map))throw new IOException("免费翻译返回结构无效，请稍后重试");
            Object tr=((Map<?,?>)rd).get("translatedText");
            if(!(tr instanceof String))throw new IOException("免费翻译未返回译文，请稍后重试");
            String piece=entities((String)tr);
            if(piece.toUpperCase(Locale.ROOT).startsWith("MYMEMORY WARNING:")){
                throw new IOException("免费翻译（MyMemory）达到每日限额，建议切换为「AI 大模型翻译」或「本地 LibreTranslate」");
            }
            combined.append(piece).append(chunk.separator);
        }
        Reply reply=new Reply(combined.toString(),"auto".equals(source)?resolvedSource:"",false);
        call.check();
        putCache(id,text,reply);
        return reply;
    }

    /** In-app AI translation reusing the configured OpenAI-compatible LogAiService. */
    Reply translateAi(String text,String source,String target,LogAiService ai,Call call)throws IOException{
        validateText(text,source,target);call.check();
        if(ai==null)throw new IOException("AI 服务尚未初始化");
        LogAiService.Config aiCfg=ai.config();
        String apiKey=ai.key();
        String id=digest("ai\0"+aiCfg.endpoint+"\0"+aiCfg.model+"\0"+source+"\0"+target+"\0"+text);
        Reply cached=getCache(id);if(cached!=null)return cached;
        String translated=ai.translate(text,source,languageLabel(source),target,languageLabel(target),apiKey,call);
        Reply reply=new Reply(translated,"auto".equals(source)?detectLanguage(text,target):"",false);
        call.check();
        putCache(id,text,reply);
        return reply;
    }

    /** Self-hosted / offline LibreTranslate endpoint request. */
    Reply translateLibre(String text,String source,String target,Config config,Call call)throws IOException{
        validateText(text,source,target);config.validateLibre();call.check();
        String id=digest("libre\0"+config.libreUrl+"\0"+source+"\0"+target+"\0"+text);
        Reply cached=getCache(id);if(cached!=null)return cached;
        Map<String,Object> payload=WorkspaceState.map(
            "q",text,
            "source",normalizeLibreLang(source),
            "target",normalizeLibreLang(target),
            "format","text"
        );
        if(!config.libreKey.isEmpty())payload.put("api_key",config.libreKey);
        String raw=httpRequest("POST",config.libreUrl,payload,config,call,true,"本地 LibreTranslate",config.libreKey);
        Map<?,?> root=object(raw,"LibreTranslate 返回内容无效，请检查服务地址和版本");
        Object err=root.get("error");
        if(err instanceof String&&!((String)err).trim().isEmpty()){
            throw new IOException("LibreTranslate 返回错误："+redact(trimError((String)err),config.libreKey));
        }
        Object translated=root.get("translatedText");
        if(!(translated instanceof String))throw new IOException("LibreTranslate 未返回 translatedText 字段");
        String detected="";
        Object det=root.get("detectedLanguage");
        if(det instanceof Map){
            String code=Objects.toString(((Map<?,?>)det).get("language"),"");
            if(language(code))detected=code;
        }
        Reply reply=new Reply(entities((String)translated),detected,false);
        call.check();
        putCache(id,text,reply);
        return reply;
    }

    String httpRequest(String method,String targetUrl,Map<String,Object> body,Config config,Call call,boolean bypassLoopbackProxy,String label,String secret)throws IOException{
        call.check();
        URL url=new URL(targetUrl);
        boolean localHost=bypassLoopbackProxy&&isLoopbackHost(url.getHost());
        Proxy proxy=localHost||config.host.isEmpty()?Proxy.NO_PROXY:new Proxy(Proxy.Type.HTTP,InetSocketAddress.createUnresolved(config.host,config.port));
        HttpURLConnection connection=(HttpURLConnection)url.openConnection(proxy);
        call.attach(connection);
        try{
            connection.setConnectTimeout(httpConnectTimeout);
            connection.setReadTimeout(httpReadTimeout);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Accept","application/json");
            connection.setRequestProperty("User-Agent","LogLens/1.0");
            if(body!=null){
                byte[] bytes=Json.write(body).getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type","application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream stream=connection.getOutputStream()){call.check();stream.write(bytes);}
            }
            call.check();
            int status=connection.getResponseCode();
            InputStream raw=status>=200&&status<300?connection.getInputStream():connection.getErrorStream();
            String response="";
            if(raw!=null)try(InputStream stream=raw;ByteArrayOutputStream data=new ByteArrayOutputStream()){
                byte[] buf=new byte[4096];int count;
                while((count=stream.read(buf))!=-1){
                    call.check();
                    if(data.size()+count>MAX_RESPONSE)throw new IOException("翻译响应过大，已停止读取");
                    data.write(buf,0,count);
                }
                response=new String(data.toByteArray(),StandardCharsets.UTF_8);
            }
            call.check();
            if(status<200||status>=300){
                String detail="";
                try{
                    Map<?,?> errMap=object(response,"");
                    Object msg=errMap.get("error");
                    if(msg instanceof Map)msg=((Map<?,?>)msg).get("message");
                    if(msg instanceof String)detail=redact(trimError((String)msg),secret);
                }catch(IOException ignored){}
                String reason=status==401||status==403?"认证失败，请检查接口 Key 或访问权限"
                    :status==429?"请求频率或额度已达上限，请稍后重试或切换引擎"
                    :status>=300&&status<400?"接口返回重定向，已停止请求"
                    :status>=500?"服务暂时不可用，请稍后重试":"请求失败";
                throw new IOException(label+" "+reason+"（HTTP "+status+"）"+(detail.isEmpty()?"":" · "+detail));
            }
            return response;
        }catch(SocketTimeoutException e){
            throw new IOException("连接 "+label+" 超时，请检查网络、服务状态或 HTTP 代理");
        }catch(IOException e){
            call.check();
            if(e instanceof UnknownHostException||e instanceof ConnectException||e instanceof javax.net.ssl.SSLException)
                throw new IOException("无法连接 "+label+"，请检查服务是否启动、网络或 HTTP 代理设置");
            throw e;
        }finally{connection.disconnect();}
    }

    static boolean isLoopbackHost(String host){
        if(host==null)return false;
        String h=host.toLowerCase(Locale.ROOT);
        return h.equals("localhost")||h.equals("127.0.0.1")||h.equals("::1")||h.equals("[::1]");
    }

    static String normalizeMyMemoryLang(String code){
        if(code==null||code.isEmpty())return "en";
        if(code.equalsIgnoreCase("zh"))return "zh-CN";
        return code;
    }

    static String normalizeLibreLang(String code){
        if(code==null||code.isEmpty()||code.equalsIgnoreCase("auto"))return "auto";
        if(code.equalsIgnoreCase("zh-CN"))return "zh";
        if(code.equalsIgnoreCase("zh-TW"))return "zt";
        int dash=code.indexOf('-');
        return dash>0?code.substring(0,dash).toLowerCase(Locale.ROOT):code.toLowerCase(Locale.ROOT);
    }

    static boolean sameBaseLanguage(String a,String b){
        if(a==null||b==null)return false;
        if(a.equalsIgnoreCase(b))return true;
        String ba=a.contains("-")?a.substring(0,a.indexOf('-')):a;
        String bb=b.contains("-")?b.substring(0,b.indexOf('-')):b;
        return ba.equalsIgnoreCase(bb)&&!(a.equalsIgnoreCase("zh-CN")&&b.equalsIgnoreCase("zh-TW"))&&!(a.equalsIgnoreCase("zh-TW")&&b.equalsIgnoreCase("zh-CN"));
    }

    static String detectLanguage(String text,String target){
        if(text==null||text.isEmpty())return "en";
        int cjk=0,jp=0,ko=0,ru=0,ar=0,th=0,hi=0,latin=0;
        for(int i=0;i<text.length();){
            int cp=text.codePointAt(i);i+=Character.charCount(cp);
            Character.UnicodeBlock b=Character.UnicodeBlock.of(cp);
            if(b==Character.UnicodeBlock.HIRAGANA||b==Character.UnicodeBlock.KATAKANA)jp++;
            else if(b==Character.UnicodeBlock.HANGUL_SYLLABLES||b==Character.UnicodeBlock.HANGUL_JAMO)ko++;
            else if(b==Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS||b==Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A)cjk++;
            else if(b==Character.UnicodeBlock.CYRILLIC)ru++;
            else if(b==Character.UnicodeBlock.ARABIC)ar++;
            else if(b==Character.UnicodeBlock.THAI)th++;
            else if(b==Character.UnicodeBlock.DEVANAGARI)hi++;
            else if((cp>='A'&&cp<='Z')||(cp>='a'&&cp<='z'))latin++;
        }
        if(jp>=2)return "ja";
        if(ko>=2)return "ko";
        if(ru>=3)return "ru";
        if(ar>=3)return "ar";
        if(th>=3)return "th";
        if(hi>=3)return "hi";
        boolean targetZh=target!=null&&target.toLowerCase(Locale.ROOT).startsWith("zh");
        if(targetZh&&latin>=3&&cjk*2<latin)return "en";
        if(cjk>0&&cjk*2>=latin)return "zh-CN";
        if(latin>0)return "en";
        return targetZh?"en":"zh-CN";
    }

    /** Splits text into UTF-8 byte-bounded chunks preserving exact separators. */
    static List<Chunk> splitChunks(String text,int maxUtf8Bytes){
        List<Chunk> out=new ArrayList<>();
        if(text==null||text.isEmpty())return out;
        int limit=Math.max(64,maxUtf8Bytes);
        String[] lines=text.split("\n",-1);
        StringBuilder current=new StringBuilder();
        int currentBytes=0;
        for(int i=0;i<lines.length;i++){
            String line=lines[i];
            String sep=i<lines.length-1?"\n":"";
            int lineBytes=utf8Bytes(line);
            if(lineBytes>limit){
                if(current.length()>0){
                    out.add(new Chunk(current.toString(),"\n"));
                    current.setLength(0);currentBytes=0;
                }
                List<String> slices=splitLongLine(line,limit);
                for(int j=0;j<slices.size();j++){
                    out.add(new Chunk(slices.get(j),j==slices.size()-1?sep:""));
                }
                continue;
            }
            int addBytes=lineBytes+(current.length()>0?1:0);
            if(current.length()>0&&currentBytes+addBytes>limit){
                out.add(new Chunk(current.toString(),"\n"));
                current.setLength(0);currentBytes=0;
            }
            if(current.length()>0){current.append('\n');currentBytes++;}
            current.append(line);currentBytes+=lineBytes;
        }
        if(current.length()>0)out.add(new Chunk(current.toString(),""));
        return out;
    }

    private static List<String> splitLongLine(String line,int maxBytes){
        List<String> slices=new ArrayList<>();
        int start=0,len=line.length();
        while(start<len){
            int end=start,bytes=0,lastSentence=-1,lastSpace=-1;
            while(end<len){
                int cp=line.codePointAt(end);
                int charLen=Character.charCount(cp);
                int cpBytes=cp<0x80?1:cp<0x800?2:cp<0x10000?3:4;
                if(bytes+cpBytes>maxBytes&&end>start)break;
                bytes+=cpBytes;
                end+=charLen;
                if(cp=='。'||cp=='！'||cp=='？'||cp==';'||cp=='；'||((cp=='.'||cp=='!'||cp=='?')&&(end==len||Character.isWhitespace(line.charAt(end)))))lastSentence=end;
                else if(Character.isWhitespace(cp))lastSpace=end;
            }
            if(end<len){
                if(lastSentence>start+Math.max(16,(end-start)/3))end=lastSentence;
                else if(lastSpace>start+Math.max(16,(end-start)/3))end=lastSpace;
            }
            slices.add(line.substring(start,end));
            start=end;
        }
        return slices;
    }

    static int utf8Bytes(String s){return s.getBytes(StandardCharsets.UTF_8).length;}
    static String urlEncode(String s){try{return URLEncoder.encode(s,"UTF-8");}catch(UnsupportedEncodingException e){throw new AssertionError(e);}}
    static int parseIntStatus(Object value,int fallback){
        if(value instanceof Number)return ((Number)value).intValue();
        if(value instanceof String)try{return Integer.parseInt(((String)value).trim());}catch(NumberFormatException ignored){}
        return fallback;
    }
    static String trimError(String text){
        String clean=text==null?"":text.replaceAll("[\\r\\n\\t]+"," ").trim();
        return clean.length()>250?clean.substring(0,250)+"…":clean;
    }
    static String redact(String text,String secret){
        return secret==null||secret.isEmpty()?text:text.replace(secret,"[Key 已隐藏]");
    }
    static String languageLabel(String code){
        if("auto".equalsIgnoreCase(code))return "自动识别";
        for(String[] lang:TranslationWorkspace.COMMON)if(lang[0].equalsIgnoreCase(code))return lang[1]+" ("+lang[0]+")";
        return code;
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
    static Map<?,?> object(String text)throws IOException{return object(text,"Google 翻译返回内容无效，请稍后重试");}
    static Map<?,?> object(String text,String errorMessage)throws IOException{
        try{Object parsed=Json.read(text);if(!(parsed instanceof Map))throw new IOException(errorMessage);return (Map<?,?>)parsed;}
        catch(IllegalArgumentException e){throw new IOException(errorMessage);}
    }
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
