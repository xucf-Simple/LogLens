package com.loglens.desktop;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Query rows retain original spelling until the corresponding name or value is edited. */
final class DeepLinkModel {
    String scheme,route,fragment;
    boolean queryPresent,fragmentPresent,queryEncoded;
    final List<Param> params=new ArrayList<>();
    static String validate(String input){
        String raw=input==null?"":input,value=raw.trim();
        if(value.isEmpty())throw new IllegalArgumentException("请先输入完整 Deep Link");
        if(raw.length()>8192)throw new IllegalArgumentException("链接过长，最多支持 8192 个字符");
        for(int i=0;i<raw.length();){
            int cp=raw.codePointAt(i);i+=Character.charCount(cp);
            if(Character.isISOControl(cp)&&cp!='\t'&&cp!='\r'&&cp!='\n')throw new IllegalArgumentException("链接含不支持的控制字符");
            if(cp>=0xd800&&cp<=0xdfff)throw new IllegalArgumentException("链接含不完整的 Unicode 字符");
        }
        value=normalizeQuery(value);
        if(value.length()>8192)throw new IllegalArgumentException("编码后的链接过长，最多支持 8192 个字符");
        if(value.matches("(?s).*[\\x00-\\x20\\x7f].*"))throw new IllegalArgumentException("协议、主机、路径或 Fragment 含空格或控制字符，请检查链接");
        try{URI uri=new URI(value);if(uri.getScheme()==null||!uri.getScheme().matches("[A-Za-z][A-Za-z0-9+.-]*"))throw new Exception();}
        catch(Exception e){throw new IllegalArgumentException("链接格式无效，请检查协议、空格和百分号编码");}
        return value;
    }
    /** Escape only unsafe query data, preserving delimiters and existing percent escapes. */
    static String normalizeQuery(String value){
        int question=value.indexOf('?'),hash=value.indexOf('#');
        if(question<0||hash>=0&&hash<question)return value;
        int end=hash<0?value.length():hash;StringBuilder out=new StringBuilder(value.length());out.append(value,0,question+1);
        for(int i=question+1;i<end;){
            int cp=value.codePointAt(i);i+=Character.charCount(cp);
            if(Character.isWhitespace(cp)||Character.isSpaceChar(cp)||"\"<>\\^`{|}".indexOf(cp)>=0)out.append(encode(new String(Character.toChars(cp))));
            else out.appendCodePoint(cp);
        }
        return out.append(value,end,value.length()).toString();
    }
    static DeepLinkModel parse(String input){
        String value=validate(input);DeepLinkModel result=new DeepLinkModel();result.queryEncoded=!value.equals(input.trim());
        int hash=value.indexOf('#');result.fragmentPresent=hash>=0;result.fragment=hash>=0?value.substring(hash+1):"";
        String rest=hash>=0?value.substring(0,hash):value;int question=rest.indexOf('?');result.queryPresent=question>=0;
        String base=question>=0?rest.substring(0,question):rest;int colon=base.indexOf(':');result.scheme=base.substring(0,colon);result.route=base.substring(colon+1);
        if(question>=0)for(String pair:rest.substring(question+1).split("&",-1))result.params.add(new Param(pair));
        return result;
    }
    String generate(){
        if(scheme==null||!scheme.matches("[A-Za-z][A-Za-z0-9+.-]*"))throw new IllegalArgumentException("协议格式无效，例如 shareit、https");
        if(route==null||route.indexOf('?')>=0||route.indexOf('#')>=0)throw new IllegalArgumentException("主机与路径中不能包含未编码的 ? 或 #");
        StringBuilder value=new StringBuilder(scheme).append(':').append(route);
        if(queryPresent||!params.isEmpty()){value.append('?');for(int i=0;i<params.size();i++){if(i>0)value.append('&');value.append(params.get(i).render());}}
        if(fragmentPresent||!fragment.isEmpty())value.append('#').append(fragment);
        return validate(value.toString());
    }
    static final class Param {
        String key,value;boolean equals;
        final String originalKey,originalValue,rawKey,rawValue;
        Param(String raw){int at=raw.indexOf('=');equals=at>=0;rawKey=at>=0?raw.substring(0,at):raw;rawValue=at>=0?raw.substring(at+1):"";key=originalKey=decode(rawKey);value=originalValue=decode(rawValue);}
        Param(){this("=");}
        String render(){return (key.equals(originalKey)?rawKey:encode(key))+(equals?"="+(value.equals(originalValue)?rawValue:encode(value)):"");}
    }
    static String decode(String raw){
        StringBuilder result=new StringBuilder();
        for(int i=0;i<raw.length();){
            if(raw.charAt(i)!='%'){result.append(raw.charAt(i++));continue;}
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            while(i<raw.length()&&raw.charAt(i)=='%'){
                if(i+2>=raw.length())throw new IllegalArgumentException("百分号编码不完整");int a=Character.digit(raw.charAt(i+1),16),b=Character.digit(raw.charAt(i+2),16);
                if(a<0||b<0)throw new IllegalArgumentException("百分号编码无效");bytes.write((a<<4)|b);i+=3;
            }
            try{result.append(StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes.toByteArray())));}
            catch(CharacterCodingException e){throw new IllegalArgumentException("参数不是有效的 UTF-8 编码，请检查原始链接");}
        }
        return result.toString();
    }
    static String encode(String value){
        StringBuilder encoded=new StringBuilder();byte[] bytes=value.getBytes(StandardCharsets.UTF_8);char[] hex="0123456789ABCDEF".toCharArray();
        for(byte b:bytes){int c=b&255;if(c>='A'&&c<='Z'||c>='a'&&c<='z'||c>='0'&&c<='9'||c=='-'||c=='.'||c=='_'||c=='~')encoded.append((char)c);else encoded.append('%').append(hex[c>>>4]).append(hex[c&15]);}
        return encoded.toString();
    }
}
