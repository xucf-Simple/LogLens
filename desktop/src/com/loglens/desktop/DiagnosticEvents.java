package com.loglens.desktop;
import java.util.*;
/** Session-scoped bounded in-memory operation history; never persisted automatically. */
final class DiagnosticEvents {
    final ArrayDeque<Map<String,Object>> events=new ArrayDeque<>();String previous="";
    synchronized void add(String kind,String text){String s=DiagnosticRedactor.text(text==null?"":text.substring(0,Math.min(8192,text.length())));if(s.length()>1024)s=s.substring(0,1024)+"…";String key=kind+":"+s;if(key.equals(previous))return;previous=key;events.add(WorkspaceState.map("time",System.currentTimeMillis(),"kind",kind,"message",s));while(events.size()>100)events.removeFirst();}
    synchronized List<Map<String,Object>> snapshot(){return new ArrayList<>(events);}
}
