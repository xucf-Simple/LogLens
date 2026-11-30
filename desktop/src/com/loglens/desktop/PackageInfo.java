package com.loglens.desktop;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import javax.xml.parsers.*;
import org.w3c.dom.*;

/** Reads package identity before presenting an installation confirmation. */
final class PackageInfo {
    final Path path;final AppInfo app;final boolean ios;final long bytes;final String sha256;
    PackageInfo(Path path,AppInfo app,boolean ios)throws Exception{this.path=path.toAbsolutePath();this.app=app;this.ios=ios;bytes=Files.size(path);sha256=hash(path);}
    static String aapt(){File bundled=new File(System.getProperty("loglens.home",System.getProperty("user.dir")),Platform.windows()?"aapt2/aapt2.exe":"aapt2/aapt2");return bundled.isFile()?bundled.getAbsolutePath():new File(Platform.windows()?"tools/aapt2/aapt2.exe":"tools/macos/aapt2").getAbsolutePath();}
    static PackageInfo read(Path path,boolean ios)throws Exception{
        String suffix=ios?".ipa":".apk";if(!Files.isRegularFile(path)||!path.toString().toLowerCase(Locale.ROOT).endsWith(suffix))throw new IOException("请选择单个 "+suffix+" 文件；暂不支持 AAB、XAPK 或分包安装。");
        AppInfo app;
        if(ios){try(ZipFile zip=new ZipFile(path.toFile())){ZipEntry info=null;Enumeration<? extends ZipEntry> entries=zip.entries();while(entries.hasMoreElements()){ZipEntry e=entries.nextElement();if(e.getName().matches("Payload/[^/]+\\.app/Info\\.plist")){if(info!=null)throw new IOException("IPA 中有多个主应用，无法确定安装目标");info=e;}}if(info==null)throw new IOException("IPA 缺少主应用 Info.plist");Object value=plist(readBounded(zip.getInputStream(info),4*1024*1024));if(!(value instanceof Map))throw new IOException("Info.plist 不是字典");Map<?,?> m=(Map<?,?>)value;app=new AppInfo(str(m,"CFBundleIdentifier"),first(str(m,"CFBundleDisplayName"),str(m,"CFBundleName")),str(m,"CFBundleShortVersionString"),str(m,"CFBundleVersion"),str(m,"CFBundleExecutable"));}}
        else {String output=new Adb(aapt()).exec(30000,"dump","badging",path.toAbsolutePath().toString());app=badging(output);if(Pattern.compile("^package:.*\\ssplit='[^']+'",Pattern.MULTILINE).matcher(output).find())throw new IOException("这是分包 APK，请选择完整的单文件 APK。");}
        return new PackageInfo(path,app,ios);
    }
    static AppInfo badging(String output)throws IOException{Matcher p=Pattern.compile("^package: (.+)$",Pattern.MULTILINE).matcher(output);if(!p.find())throw new IOException("无法读取 APK 包名和版本");String fields=p.group(1);Matcher l=Pattern.compile("^application-label(?:-zh-CN)?:'([^']*)'",Pattern.MULTILINE).matcher(output);String label="";while(l.find()){label=l.group(1);if(output.substring(l.start()).startsWith("application-label-zh-CN"))break;}return new AppInfo(attr(fields,"name"),label,attr(fields,"versionName"),attr(fields,"versionCode"),"");}
    static String attr(String text,String key){Matcher m=Pattern.compile("(?:^|\\s)"+key+"='([^']*)'").matcher(text);return m.find()?m.group(1):"";}
    static String str(Map<?,?> m,String key){return Objects.toString(m.get(key),"");}static String first(String a,String b){return a.isEmpty()?b:a;}
    static String hash(Path path)throws Exception{MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=Files.newInputStream(path)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}StringBuilder value=new StringBuilder();for(byte b:md.digest())value.append(String.format(Locale.ROOT,"%02x",b&255));return value.toString();}
    void unchanged()throws Exception{if(!Files.isRegularFile(path)||Files.size(path)!=bytes||!hash(path).equals(sha256))throw new IOException("测试包在确认后已发生改变，请重新选择并核对。");}
    static byte[] readBounded(InputStream input,int limit)throws IOException{try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>limit)throw new IOException("元数据过大");out.write(b,0,n);}return out.toByteArray();}}
    static Object plist(byte[] data)throws Exception{if(data.length>=8&&new String(data,0,8,StandardCharsets.US_ASCII).equals("bplist00"))return new BinaryPlist(data).root();DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setFeature("http://xml.org/sax/features/external-general-entities",false);f.setFeature("http://xml.org/sax/features/external-parameter-entities",false);f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd",false);f.setXIncludeAware(false);f.setExpandEntityReferences(false);Document d=f.newDocumentBuilder().parse(new ByteArrayInputStream(data));Element root=d.getDocumentElement();if(!root.getTagName().equals("plist"))throw new IOException("无效的 plist");for(Node n=root.getFirstChild();n!=null;n=n.getNextSibling())if(n instanceof Element)return xml((Element)n,0);throw new IOException("空 plist");}
    static Object xml(Element e,int depth)throws IOException{if(depth>40)throw new IOException("plist 嵌套过深");List<Element> children=new ArrayList<>();for(Node n=e.getFirstChild();n!=null;n=n.getNextSibling())if(n instanceof Element)children.add((Element)n);if(e.getTagName().equals("dict")){Map<String,Object> m=new LinkedHashMap<>();if(children.size()%2!=0)throw new IOException("plist 字典不完整");for(int i=0;i<children.size();i+=2){if(!children.get(i).getTagName().equals("key"))throw new IOException("plist 字典缺少键");m.put(children.get(i).getTextContent(),xml(children.get(i+1),depth+1));}return m;}if(e.getTagName().equals("array")){List<Object> l=new ArrayList<>();for(Element child:children)l.add(xml(child,depth+1));return l;}return e.getTextContent();}
    /** Bounded reader for the string/dictionary/array types in binary Info.plist. */
    static final class BinaryPlist {
        final byte[] b;final int offSize,refSize,count,top,table;int budget=100000;
        BinaryPlist(byte[] b)throws IOException{this.b=b;if(b.length<40)throw new IOException("二进制 plist 不完整");int t=b.length-32;offSize=b[t+6]&255;refSize=b[t+7]&255;count=num(t+8,8);top=num(t+16,8);table=num(t+24,8);if(offSize<1||offSize>8||refSize<1||refSize>8||count<1||count>50000||top>=count||table<8||(long)table+(long)count*offSize>t)throw new IOException("二进制 plist 索引无效");}
        int num(int p,int size)throws IOException{if(size<1||size>8||p<0||p>b.length-size)throw new IOException("plist 越界");long n=0;for(int i=0;i<size;i++){if(n>Integer.MAX_VALUE/256L)throw new IOException("plist 数值过大");n=(n<<8)|(b[p+i]&255);}if(n>Integer.MAX_VALUE)throw new IOException("plist 数值过大");return (int)n;}
        Object root()throws IOException{return obj(top,0);}
        Object obj(int id,int depth)throws IOException{if(--budget<0||depth>40||id<0||id>=count)throw new IOException("plist 结构无效或嵌套过深");int p=num(table+id*offSize,offSize);if(p<8||p>=table)throw new IOException("plist 对象位置无效");int marker=b[p++]&255,type=marker>>4,len=marker&15;if(type==0)return marker==9?Boolean.TRUE:marker==8?Boolean.FALSE:"";if(type==1){int size=1<<len;if(size>8)throw new IOException("plist 整数过大");return num(p,size);}if(type==2||type==3)return "";if(len==15){int im=b[p++]&255;if(im>>4!=1||(im&15)>3)throw new IOException("plist 长度无效");int size=1<<(im&15);len=num(p,size);p+=size;}int unit=type==6?2:type==10?refSize:type==13?2*refSize:1;if((long)p+(long)len*unit>table)throw new IOException("plist 内容越界");if(type==5||type==6)return new String(b,p,len*unit,type==6?StandardCharsets.UTF_16BE:StandardCharsets.US_ASCII);if(type==10){List<Object> list=new ArrayList<>();for(int i=0;i<len;i++)list.add(obj(num(p+i*refSize,refSize),depth+1));return list;}if(type==13){Map<String,Object> map=new LinkedHashMap<>();for(int i=0;i<len;i++)map.put(String.valueOf(obj(num(p+i*refSize,refSize),depth+1)),obj(num(p+(len+i)*refSize,refSize),depth+1));return map;}return "";}
    }
}
