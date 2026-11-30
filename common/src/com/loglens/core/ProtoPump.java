package com.loglens.core;
import java.io.*;import java.nio.charset.StandardCharsets;import java.util.function.Consumer;
/** Android 16 logcat --proto: eight-byte LE frame size + LogcatEntryProto. */
public final class ProtoPump {
    public static void read(InputStream input,Consumer<Record> consumer)throws IOException {
        boolean first=true;while(true){byte[] header=new byte[8];int n=input.read();if(n<0)return;header[0]=(byte)n;exact(input,header,1,7);
            if(first&&new String(header,StandardCharsets.US_ASCII).equals("--------")){int c;int count=0;while((c=input.read())!=-1&&c!='\n'){if(++count>1024)throw new IOException("二进制日志前导数据无效");}first=false;continue;}first=false;
            long size=0;for(int i=0;i<8;i++)size|=(header[i]&255L)<<(8*i);if(size<0||size>2097152)throw new IOException("二进制日志帧长度无效");byte[] body=new byte[(int)size];exact(input,body,0,body.length);consumer.accept(parse(body));
        }
    }
    private static void exact(InputStream in,byte[] bytes,int offset,int length)throws IOException{int end=offset+length;while(offset<end){int n=in.read(bytes,offset,end-offset);if(n<0)throw new EOFException("二进制日志帧不完整");if(n>0)offset+=n;}}
    public static Record parse(byte[] bytes)throws IOException {
        Cursor c=new Cursor(bytes);long sec=0,nanos=0,pid=0,tid=0;int priority=4;String tag="",message="",process="";
        while(c.at<bytes.length){long key=c.varint();int field=(int)(key>>>3),wire=(int)(key&7);if(field==0)throw new IOException("二进制日志字段无效");if(wire==0){long value=c.varint();if(field==1)sec=value;else if(field==2)nanos=value;else if(field==3)priority=(int)value;else if(field==5)pid=value;else if(field==6)tid=value;}
            else if(wire==2){long length=c.varint();if(length<0||length>bytes.length-c.at)throw new IOException("二进制日志文本长度无效");String value=new String(bytes,c.at,(int)length,StandardCharsets.UTF_8);c.at+=(int)length;if(field==7)tag=value.endsWith("\u0000")?value.substring(0,value.length()-1):value;else if(field==8)message=value.endsWith("\n")?value.substring(0,value.length()-1):value;else if(field==9)process=value;}
            else if(wire==1)c.skip(8);else if(wire==5)c.skip(4);else throw new IOException("不支持的二进制日志字段类型");
        }
        String level=priority==2?"V":priority==3?"D":priority==4?"I":priority==5?"W":priority==6?"E":priority==8?"A":"I";
        if(nanos<0||nanos>=1000000000L)throw new IOException("日志时间戳的纳秒值无效");Record r=new Record(sec*1000+nanos/1000000,(int)pid,(int)tid,level,tag,message);r.nanoPart=(int)nanos;if(!process.isEmpty())r.process=process;return r;
    }
    static final class Cursor {final byte[] bytes;int at;Cursor(byte[] bytes){this.bytes=bytes;}long varint()throws IOException{long value=0;for(int shift=0;shift<64;shift+=7){if(at==bytes.length)throw new EOFException("二进制日志整数不完整");int b=bytes[at++]&255;value|=(long)(b&127)<<shift;if((b&128)==0)return value;}throw new IOException("二进制日志整数无效");}void skip(int n)throws IOException{if(n>bytes.length-at)throw new EOFException("二进制日志字段不完整");at+=n;}}
}
