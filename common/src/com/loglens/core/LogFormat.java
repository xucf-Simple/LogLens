package com.loglens.core;
import java.util.*;
/** Fixed-width fields, identical ordering for standard/compact views. */
public final class LogFormat {
    public boolean date=true,time=true,pid=true,tid=true,tag=true,app=true,process=false,level=true,duplicates=false,repeatTag=true,repeatApp=true,repeatProcess=true,colorizeTag=true;
    public int tagWidth=23,appWidth=35,processWidth=35,fontSize=14;
    public String fontFamily="JetBrains Mono";
    public String mode="Standard";
    public void standard(){date=true;time=true;pid=true;tid=true;tag=true;app=true;process=false;level=true;mode="Standard";}
    public void compact(){date=false;time=true;pid=false;tid=true;tag=false;app=false;process=false;level=true;mode="Compact";}
    public void screenshotView(){date=false;time=false;pid=false;tid=false;tag=false;app=false;process=false;level=true;mode="Custom";}
    public List<String> columns(Record r,Record prev){List<String> cols=new ArrayList<>();
        if(date&&time)cols.add(field(r.date(),10,null,false));
        if(time)cols.add(field(r.clock(),12,null,false));
        if(pid)cols.add(formatPid(r.pid,r.tid,tid));
        if(tag)cols.add(field(r.tag,tagWidth,prev==null?null:prev.tag,duplicates||!repeatTag));
        if(app)cols.add(field(r.app.isEmpty()?r.process:r.app,appWidth,prev!=null&&prev.pid==r.pid?r.app.isEmpty()?r.process:r.app:null,duplicates||!repeatApp));
        if(process)cols.add(field(r.process,processWidth,prev!=null&&prev.pid==r.pid?r.process:null,duplicates||!repeatProcess));
        return cols;
    }
    private static String formatPid(int pid,int tid,boolean showTid){
        String p=Integer.toString(pid);
        StringBuilder b=new StringBuilder(showTid?12:6);
        if(showTid){
            for(int i=p.length();i<5;i++)b.append(' ');
            b.append(p).append('-');
            String t=Integer.toString(tid);
            b.append(t);
            for(int i=t.length();i<5;i++)b.append(' ');
            b.append(' ');
        }else{
            b.append(p);
            for(int i=p.length();i<5;i++)b.append(' ');
            b.append(' ');
        }
        return b.toString();
    }
    private String field(String value,int width,String previous,boolean hide){if(hide&&value.equals(previous))value="";if(value.length()>width)value=value.substring(0,Math.max(0,width-1))+"…";StringBuilder b=new StringBuilder(value);while(b.length()<width)b.append(' ');return b.append(' ').toString();}
    public String text(Record r,Record previous){if(r.system)return r.message+"\n";StringBuilder prefix=new StringBuilder();for(String s:columns(r,previous))prefix.append(s);if(level)prefix.append(r.level).append("  ");String indent=String.join("",Collections.nCopies(prefix.length()," "));return prefix+r.message.replace("\n","\n"+indent)+"\n";}
    public Map<String,Object> data(){Map<String,Object> m=new LinkedHashMap<>();for(String name:Arrays.asList("date","time","pid","tid","tag","app","process","level","duplicates","repeatTag","repeatApp","repeatProcess","colorizeTag","tagWidth","appWidth","processWidth","fontSize","fontFamily","mode"))try{m.put(name,getClass().getField(name).get(this));}catch(Exception e){throw new IllegalStateException(e);}return m;}
    public void restore(Map<?,?> m){for(Map.Entry<?,?> entry:m.entrySet())try{java.lang.reflect.Field f=getClass().getField(entry.getKey().toString());Object v=entry.getValue();if(f.getType()==int.class)f.setInt(this,((Number)v).intValue());else f.set(this,v);}catch(Exception ignored){}tagWidth=Math.max(10,Math.min(120,tagWidth));appWidth=Math.max(10,Math.min(120,appWidth));processWidth=Math.max(10,Math.min(120,processWidth));fontSize=Math.max(9,Math.min(36,fontSize));}
}
