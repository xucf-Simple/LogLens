package com.loglens.core;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.zip.*;

/** Reads Studio JSON, legacy LogLens NDJSON, text and bugreport ZIP streams. */
public final class LogArchive {
    public final List<Record> records;
    public final String filter;
    public final Set<String> mine;
    public final Map<String,Object> device;
    public LogArchive(List<Record> records,String filter,Set<String> mine,Map<String,Object> device){this.records=records;this.filter=filter;this.mine=mine;this.device=device;}
    private static final long MAX=32L*1024*1024;
    public static LogArchive read(InputStream input)throws IOException {
        PushbackInputStream in=new PushbackInputStream(input,4);byte[] magic=new byte[4];int n=in.read(magic);if(n>0)in.unread(magic,0,n);
        if(n>=2&&magic[0]=='P'&&magic[1]=='K') {
            ZipInputStream zip=new ZipInputStream(in);ZipEntry entry;long total=0;
            while((entry=zip.getNextEntry())!=null){if(entry.isDirectory())continue;
                String name=entry.getName();boolean candidate=name.matches("(?i).*(bugreport.*\\.txt|\\.log|\\.json|\\.ndjson)$");
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] block=new byte[8192];int count;
                while((count=zip.read(block))!=-1){total+=count;if(total>MAX)throw new IOException("ZIP 解压内容超过 32MB");if(candidate)bytes.write(block,0,count);}
                if(candidate)return read(new ByteArrayInputStream(bytes.toByteArray()));
            }
            throw new IOException("ZIP 内没有可识别的日志文件");
        }
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] block=new byte[8192];int count;
        while((count=in.read(block))!=-1){if(bytes.size()+count>MAX)throw new IOException("文件超过 32MB，请分段导入");bytes.write(block,0,count);}
        String text=new String(bytes.toByteArray(),StandardCharsets.UTF_8).replaceFirst("^\\uFEFF","");
        if(text.trim().startsWith("{")) {
            Object value=null;try{value=Json.read(text);}catch(IllegalArgumentException ignored){}
            if(value instanceof Map && ((Map<?,?>)value).get("logcatMessages") instanceof List) {
                Map<?,?> obj=(Map<?,?>)value;List<Record> rows=new ArrayList<>();
                for(Object message:(List<?>)obj.get("logcatMessages")) {
                    if(rows.size()>=50000)throw new IOException("导入超过 50000 条");
                    if(!(message instanceof Map))throw new IOException("日志对象无效");
                    Map<?,?> m=(Map<?,?>)message;Object header=m.get("header");if(!(header instanceof Map))throw new IOException("缺少日志头信息");Map<?,?> h=(Map<?,?>)header;
                    Object timestamp=h.get("timestamp");long ms;
                    try{if(timestamp instanceof Map){Map<?,?> t=(Map<?,?>)timestamp;ms=number(t.get("seconds"))*1000+number(t.get("nanos"))/1000000;}else if(timestamp instanceof Number)ms=number(timestamp);else ms=Instant.parse(String.valueOf(timestamp)).toEpochMilli();}
                    catch(RuntimeException e){throw new IOException("日志时间戳无效",e);}
                    String level=string(h.get("logLevel"));int severity=Record.severity(level);if(severity<0)throw new IOException("日志等级无效");
                    Record r=new Record(ms,(int)number(h.get("pid")),(int)number(h.get("tid")),"VDIWEA".substring(severity,severity+1),string(h.get("tag")),string(m.get("message")));
                    if(timestamp instanceof Map)r.nanoPart=(int)number(((Map<?,?>)timestamp).get("nanos"));r.app=string(h.get("applicationId"));r.process=string(h.get("processName"));r.source="文件";if(m.get("loglensIos") instanceof Map){Map<?,?> ios=(Map<?,?>)m.get("loglensIos");r.platform="iOS";r.subsystem=string(ios.get("subsystem"));r.category=string(ios.get("category"));}r.system=r.tag.equals("Logcat")&&r.pid==-1||Boolean.TRUE.equals(m.get("loglensSystem"));rows.add(r);
                }
                Map<?,?> meta=obj.get("metadata") instanceof Map?(Map<?,?>)obj.get("metadata"):Collections.emptyMap();Set<String> mine=new HashSet<>();
                if(meta.get("projectApplicationIds") instanceof List)for(Object app:(List<?>)meta.get("projectApplicationIds"))mine.add(string(app));
                Map<String,Object> device=new LinkedHashMap<>();if(meta.get("device") instanceof Map)for(Map.Entry<?,?> e:((Map<?,?>)meta.get("device")).entrySet())device.put(string(e.getKey()),e.getValue());
                return new LogArchive(rows,string(meta.get("filter")),mine,device);
            }
            return new LogArchive(LogFiles.load(new ByteArrayInputStream(bytes.toByteArray())),"",new HashSet<>(),new LinkedHashMap<>());
        }
        LogParser parser=new LogParser();List<Record> rows=new ArrayList<>();boolean bugreport=text.contains("DUMP OF SERVICE")||text.startsWith("========================================================");boolean section=!bugreport;
        for(String line:text.split("\\r?\\n",-1)) {
            if(line.length()>1048576)throw new IOException("单行日志超过 1MB");
            if(bugreport&&line.startsWith("------ ")){section=line.matches("(?i).*(SYSTEM LOG|EVENT LOG|RADIO LOG|LOGCAT).*" );continue;}
            if(!section)continue;
            line=line.replaceFirst("^(\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3}) +\\w+ +(\\d+ +\\d+ [VDIWEAF] )","$1 $2");
            java.util.regex.Matcher firebase=java.util.regex.Pattern.compile("^(\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3}): ([VDIWEAF])/([^()]+)\\((\\d+)\\): (.*)$").matcher(line);
            if(firebase.matches())line=firebase.group(1)+" "+firebase.group(4)+" "+firebase.group(4)+" "+firebase.group(2)+" "+firebase.group(3)+": "+firebase.group(5);
            for(Record r:parser.line(line)){if(r.system&&r.tag.equals("原始文本")&&!rows.isEmpty()&&!rows.get(rows.size()-1).system){Record previous=rows.get(rows.size()-1);previous.message+="\n"+r.message;}else rows.add(r);}if(rows.size()>50000)throw new IOException("导入超过 50000 条");
        }
        rows.addAll(parser.flush());boolean valid=false;for(Record r:rows)if(!r.system){valid=true;break;}if(!valid)throw new IOException("未识别到 long / threadtime / Firebase 日志记录");
        return new LogArchive(rows,"",new HashSet<>(),new LinkedHashMap<>());
    }
    public void write(OutputStream output)throws IOException {
        Map<String,Object> meta=new LinkedHashMap<>();meta.put("device",device);meta.put("filter",filter);meta.put("projectApplicationIds",mine);
        Writer w=new BufferedWriter(new OutputStreamWriter(output,StandardCharsets.UTF_8));w.write("{\n  \"metadata\": "+Json.write(meta)+",\n  \"logcatMessages\": [\n");
        String[] levels={"VERBOSE","DEBUG","INFO","WARN","ERROR","ASSERT"};boolean first=true;
        for(Record r:records){if(!first)w.write(",\n");first=false;Map<String,Object> h=new LinkedHashMap<>();h.put("logLevel",levels[Math.max(0,Record.severity(r.level))]);h.put("pid",r.pid);h.put("tid",r.tid);h.put("applicationId",r.app);h.put("processName",r.process);h.put("tag",r.tag);Map<String,Object> t=new LinkedHashMap<>();t.put("seconds",Math.floorDiv(r.time,1000));t.put("nanos",r.nanoPart);h.put("timestamp",t);Map<String,Object> m=new LinkedHashMap<>();m.put("header",h);m.put("message",r.message);if(r.platform.equals("iOS")){Map<String,Object> ios=new LinkedHashMap<>();ios.put("subsystem",r.subsystem);ios.put("category",r.category);m.put("loglensIos",ios);}if(r.system)m.put("loglensSystem",true);w.write("    "+Json.write(m));}
        w.write("\n  ]\n}\n");w.flush();
    }
    private static String string(Object v){return v==null?"":String.valueOf(v);}
    private static long number(Object v){return v instanceof Number?((Number)v).longValue():0;}
}
