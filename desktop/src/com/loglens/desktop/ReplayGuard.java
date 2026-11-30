package com.loglens.desktop;

import com.loglens.core.Record;
import java.util.*;

/** Exact replay multiplicity without concatenating and retaining a second full log string. */
final class ReplayGuard {
    final Map<Key,Integer> counts=new HashMap<>();
    final long earliest;
    final String source;
    static final class Key {
        final Record row;final int hash;
        Key(Record row){this.row=row;long time=row.time;int h=(int)(time^(time>>>32));h=31*h+row.nanoPart;h=31*h+row.pid;h=31*h+row.tid;h=31*h+row.level.hashCode();h=31*h+row.tag.hashCode();hash=31*h+row.message.hashCode();}
        public int hashCode(){return hash;}
        public boolean equals(Object other){if(!(other instanceof Key))return false;Record b=((Key)other).row;return row.time==b.time&&row.nanoPart==b.nanoPart&&row.pid==b.pid&&row.tid==b.tid&&row.level.equals(b.level)&&row.tag.equals(b.tag)&&row.message.equals(b.message);}
    }
    ReplayGuard(List<Record> snapshot){this(snapshot,null);}
    ReplayGuard(List<Record> snapshot,String source){this.source=source;long first=Long.MAX_VALUE;for(Record row:snapshot){if(source!=null&&!source.equals(row.source))continue;Key key=new Key(row);counts.put(key,counts.getOrDefault(key,0)+1);if(!row.system)first=Math.min(first,row.time);}earliest=first==Long.MAX_VALUE?Long.MIN_VALUE:first;}
    boolean consume(Record row){if(counts.isEmpty()||source!=null&&!source.equals(row.source))return false;Key key=new Key(row);Integer count=counts.get(key);if(count==null)return false;if(count==1)counts.remove(key);else counts.put(key,count-1);return true;}
}
