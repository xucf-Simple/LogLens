package com.loglens.core;
import java.time.*;
import java.util.*;
import java.util.regex.*;
public final class LogParser {
 private static final Pattern EPOCH=Pattern.compile("^\\[\\s*(\\d+)\\.(\\d{3,9})\\s+(\\d+)\\s*:\\s*([0-9a-fA-Fx]+)\\s+([VDIWEAF])/(.*?)\\s*\\]$");
 private static final Pattern LONG=Pattern.compile("^\\[\\s*(\\d\\d)-(\\d\\d)\\s+(\\d\\d):(\\d\\d):(\\d\\d)\\.(\\d{3})\\s+(\\d+)\\s*:\\s*(\\w+)\\s+([VDIWEAF])/(.*?)\\s*\\]$");
 private static final Pattern THREAD=Pattern.compile("^(\\d\\d)-(\\d\\d)\\s+(\\d\\d):(\\d\\d):(\\d\\d)\\.(\\d{3})\\s+(\\d+)\\s+(\\d+)\\s+([VDIWEAF])\\s+([^:]+):\\s?(.*)$");
 private Record pending; private StringBuilder body=new StringBuilder();
 public List<Record> line(String input){String s=input.replace("\r","");List<Record> out=new ArrayList<>();
  if(s.startsWith("--------- ")){flushInto(out);Record r=new Record(System.currentTimeMillis(),0,0,"I","LogLens",s);r.system=true;out.add(r);return out;}
  Matcher e=EPOCH.matcher(s),l=LONG.matcher(s),t=THREAD.matcher(s);Record next=null;
  try{if(e.matches()){long ms=Long.parseLong(e.group(1))*1000+Integer.parseInt((e.group(2)+"000").substring(0,3));next=new Record(ms,Integer.parseInt(e.group(3)),threadId(e.group(4)),e.group(5),e.group(6).trim(),"");}
   else if(l.matches()){next=new Record(date(l),Integer.parseInt(l.group(7)),threadId(l.group(8)),l.group(9),l.group(10).trim(),"");}
   else if(t.matches()){flushInto(out);next=new Record(date(t),Integer.parseInt(t.group(7)),Integer.parseInt(t.group(8)),t.group(9),t.group(10).trim(),t.group(11));out.add(next);return out;}
  }catch(RuntimeException ignored){}
  if(next!=null){flushInto(out);pending=next;}else if(pending!=null){if(body.length()<262144){if(body.length()>0)body.append('\n');body.append(s);}}else if(!s.trim().isEmpty()){Record r=new Record(System.currentTimeMillis(),0,0,"I","原始文本",s);r.system=true;out.add(r);}return out;
 }
 private static int threadId(String s){return s.startsWith("0x")?Integer.parseInt(s.substring(2),16):Integer.parseInt(s);}
 private static long date(Matcher m){int year=Year.now().getValue();LocalDateTime dt=LocalDateTime.of(year,Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)),Integer.parseInt(m.group(4)),Integer.parseInt(m.group(5)),Integer.parseInt(m.group(6))*1000000);return dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();}
 private void flushInto(List<Record> out){if(pending!=null){pending.message=body.toString().replaceFirst("\\n+$","");out.add(pending);pending=null;body.setLength(0);}}
 public List<Record> flush(){List<Record> out=new ArrayList<>();flushInto(out);return out;}
}
