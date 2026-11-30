package com.loglens.desktop;

import java.net.URLDecoder;
import java.util.*;
import java.util.regex.*;

/** Best-effort credential scrubbing. Preview remains required because arbitrary prose has no schema. */
final class DiagnosticRedactor {
    static final String HIDDEN="[REDACTED]";
    static final String KEYS="(?:authorization|proxy[-_]?authorization|cookie|set[-_]?cookie|password|passwd|pwd|(?:access[-_]?|refresh[-_]?|id[-_]?)?token|api[-_]?key|client[-_]?secret|secret|private[-_]?key)";
    static final Pattern PAIR=Pattern.compile("(?i)((?:[\"']?)"+KEYS+"(?:[\"']?)\\s*[:=]\\s*)(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|[^\\s&;,}\\]\\r\\n]+)");
    static final Pattern HEADER=Pattern.compile("(?im)^([ \\t]*(?:proxy-)?authorization|[ \\t]*(?:set-)?cookie)([ \\t]*:[ \\t]*)[^\\r\\n]*");
    static final Pattern BEARER=Pattern.compile("(?i)\\b(Bearer|Basic)[ \\t]+[A-Za-z0-9_./+~=-]+");
    static final Pattern PEM=Pattern.compile("(?s)-----BEGIN [^-\\r\\n]*PRIVATE KEY-----.*?(?:-----END [^-\\r\\n]*PRIVATE KEY-----|\\z)");
    static final Pattern USERINFO=Pattern.compile("(?i)(https?://|ftp://)[^\\s/@]+@");
    static final Pattern ENCODED=Pattern.compile("\\S+");
    static String plain(String value){
        String s=PEM.matcher(value).replaceAll(HIDDEN);
        s=HEADER.matcher(s).replaceAll("$1$2"+HIDDEN);
        s=PAIR.matcher(s).replaceAll("$1\""+HIDDEN+"\"");
        s=BEARER.matcher(s).replaceAll("$1 "+HIDDEN);
        s=USERINFO.matcher(s).replaceAll("$1"+HIDDEN+"@");
        s=s.replaceAll("AIza[0-9A-Za-z_-]{30,}",HIDDEN);
        String home=System.getProperty("user.home","");
        if(!home.isEmpty()){s=s.replace(home,"[HOME]").replace(home.replace('\\','/'),"[HOME]").replace(home.replace("\\","\\\\"),"[HOME]");}
        return s;
    }
    static String text(String value){
        if(value==null)return "";String s=plain(value);if(s.contains("\\\"")){String decoded=s.replace("\\\"","\"");if(!plain(decoded).equals(decoded))s=plain(decoded);}if(s.indexOf('%')<0)return s;Matcher m=ENCODED.matcher(s);StringBuffer result=new StringBuffer();
        while(m.find()){String chunk=m.group(),decoded=chunk;boolean secret=false;
            if(chunk.indexOf('%')>=0&&chunk.length()<=65536)for(int i=0;i<2;i++)try{String next=URLDecoder.decode(decoded,"UTF-8");if(!plain(next).equals(next)){secret=true;break;}if(next.equals(decoded))break;decoded=next;}catch(Exception ignored){break;}
            m.appendReplacement(result,Matcher.quoteReplacement(secret?"[REDACTED_ENCODED]":chunk));
        }m.appendTail(result);return result.toString();
    }
    static Object value(Object v){
        if(v instanceof Map){Map<String,Object> out=new LinkedHashMap<>();for(Map.Entry<?,?> e:((Map<?,?>)v).entrySet()){String k=String.valueOf(e.getKey());out.put(k,k.replaceAll("[-_]","").matches("(?i)authorization|proxyauthorization|cookie|setcookie|password|passwd|pwd|token|accesstoken|refreshtoken|idtoken|apikey|clientsecret|secret|privatekey")?HIDDEN:value(e.getValue()));}return out;}
        if(v instanceof Collection){List<Object> out=new ArrayList<>();for(Object item:(Collection<?>)v)out.add(value(item));return out;}
        return v instanceof String?text((String)v):v;
    }
}
