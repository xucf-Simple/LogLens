package com.loglens.core;
import java.time.*;
import java.time.format.*;
import java.util.*;
public final class Record {
 private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm:ss.SSS"),DATE=DateTimeFormatter.ofPattern("yyyy-MM-dd");
 private static final String[] SHORT_LEVELS={"V","D","I","W","E","A"},LONG_LEVELS={"VERBOSE","DEBUG","INFO","WARN","ERROR","ASSERT"};
 public long time; public int nanoPart,pid,tid; public String level,tag,message,app="",process="",source=""; public boolean system; public String platform="",subsystem="",category="";
 private long cachedTime=Long.MIN_VALUE; private String cachedDate,cachedClock;
 public Record(long time,int pid,int tid,String level,String tag,String message){this.time=time;this.nanoPart=(int)(Math.floorMod(time,1000)*1000000);this.pid=pid;this.tid=tid;this.level=level;this.tag=tag;this.message=message;this.process=pid==0?"kernel":"pid-"+pid;}
 public static int severity(String s){if(s==null||s.isEmpty())return -1;if(s.length()==1){switch(s.charAt(0)){case 'V':case 'v':return 0;case 'D':case 'd':return 1;case 'I':case 'i':return 2;case 'W':case 'w':return 3;case 'E':case 'e':return 4;case 'A':case 'a':case 'F':case 'f':return 5;default:return -1;}}for(int i=0;i<LONG_LEVELS.length;i++)if(LONG_LEVELS[i].equalsIgnoreCase(s))return i;return -1;}
 private void ensureTimeStrings(){if(cachedTime==time&&cachedClock!=null&&cachedDate!=null)return;ZonedDateTime zdt=Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault());cachedDate=DATE.format(zdt);cachedClock=CLOCK.format(zdt);cachedTime=time;}
 public String clock(){ensureTimeStrings();return cachedClock;}
 public String date(){ensureTimeStrings();return cachedDate;}
 public String line(){return date()+" "+clock()+" "+pid+"-"+tid+" "+tag+" "+(platform.equals("iOS")&&app.isEmpty()?process:app)+" "+level+": "+message;}
 public Map<String,Object> data(){Map<String,Object> m=new LinkedHashMap<>();m.put("time",time);m.put("pid",pid);m.put("tid",tid);m.put("level",level);m.put("tag",tag);m.put("message",message);m.put("package",app);m.put("process",process);m.put("source",source);m.put("system",system);if(!platform.isEmpty()){m.put("platform",platform);m.put("subsystem",subsystem);m.put("category",category);}return m;}
 public static Record from(Map<?,?> m){Record r=new Record(num(m.get("time")),(int)num(m.get("pid")),(int)num(m.get("tid")),str(m,"level","I"),str(m,"tag",""),str(m,"message",""));r.app=str(m,"package",str(m,"applicationId",""));r.process=str(m,"process",str(m,"processName","pid-"+r.pid));r.source=str(m,"source","导入");r.system=Boolean.TRUE.equals(m.get("system"));r.platform=str(m,"platform","");r.subsystem=str(m,"subsystem","");r.category=str(m,"category","");return r;}
 private static long num(Object o){return o instanceof Number?((Number)o).longValue():0;} private static String str(Map<?,?>m,String k,String fallback){Object v=m.get(k);return v==null?fallback:String.valueOf(v);}
}
