package com.loglens.desktop;

import com.loglens.core.Record;
import java.lang.ref.*;
import java.util.*;

/** Bounded weak canonical storage. Each session still owns its independent retention window.
 * A recipient bit is consumed only once per canonical record, so identical repeated events
 * remain distinct occurrences inside a session (fold/find/marker identity must not alias).
 */
final class SharedLogStore {
    static final long INDEX_BUDGET=32L*1024*1024;
    final int maxEntries;
    final LinkedHashMap<Long,List<Entry>> index=new LinkedHashMap<>(256,.75f,true);
    final LinkedHashMap<String,String> metadata=new LinkedHashMap<>(256,.75f,true);
    final ReferenceQueue<Record> collected=new ReferenceQueue<>();
    int entries;long owners,shared;
    static final class Entry extends WeakReference<Record>{final long hash;long recipients;Entry(Record r,long h,long owner,ReferenceQueue<Record> queue){super(r,queue);hash=h;recipients=owner;}}
    SharedLogStore(){this((int)(INDEX_BUDGET/192));}
    SharedLogStore(int maxEntries){this.maxEntries=Math.max(1,maxEntries);}
    synchronized long register(){for(int i=0;i<64;i++){long bit=1L<<i;if((owners&bit)==0){owners|=bit;return bit;}}return 0;}
    synchronized void release(long owner){owners&=~owner;}
    /** Mark a pre-existing published row copied into a favorite's independent buffer. */
    synchronized void retain(Record row,long owner){
        if(owner==0)return;List<Entry> bucket=index.get(hash(row));
        if(bucket!=null)for(Entry entry:bucket)if(entry.get()==row){entry.recipients|=owner;return;}
        // An evicted lookup must not re-index an old row with incomplete recipient ownership.
    }
    private String compact(String value){
        if(value==null||value.isEmpty()||value.length()>512)return value;
        String previous=metadata.get(value);if(previous!=null)return previous;
        metadata.put(value,value);if(metadata.size()>4096)metadata.remove(metadata.keySet().iterator().next());return value;
    }
    synchronized Record canonical(Record row,long owner){
        // Publication happens after transport enrichment. Published records are read-only.
        row.level=compact(row.level);row.tag=compact(row.tag);row.app=compact(row.app);row.process=compact(row.process);
        row.source=compact(row.source);row.platform=compact(row.platform);row.subsystem=compact(row.subsystem);row.category=compact(row.category);
        if(owner==0)return row;
        drain();long hash=hash(row);List<Entry> bucket=index.get(hash);
        if(bucket!=null)for(Entry entry:bucket){Record existing=entry.get();if(existing!=null&&(entry.recipients&owner)==0&&same(existing,row)){entry.recipients|=owner;shared++;return existing;}}
        if(bucket!=null&&bucket.size()>=64)return row; // Bound degenerate repeated-event/hash-collision work.
        if(bucket==null){bucket=new ArrayList<>(1);index.put(hash,bucket);}
        bucket.add(new Entry(row,hash,owner,collected));entries++;
        // Evict only weak lookup metadata. Session-owned history is never discarded.
        while(entries>maxEntries){Iterator<Map.Entry<Long,List<Entry>>> iterator=index.entrySet().iterator();Map.Entry<Long,List<Entry>> first=iterator.next();entries-=first.getValue().size();iterator.remove();}
        return row;
    }
    synchronized void drain(){Entry entry;while((entry=(Entry)collected.poll())!=null){List<Entry> bucket=index.get(entry.hash);if(bucket!=null&&bucket.remove(entry)){entries--;if(bucket.isEmpty())index.remove(entry.hash);}}}
    synchronized void releaseIndex(){index.clear();metadata.clear();entries=0;while(collected.poll()!=null){}}
    void maintain(){Runtime runtime=Runtime.getRuntime();long used=runtime.totalMemory()-runtime.freeMemory(),headroom=runtime.maxMemory()-used;if(headroom<Math.max(256L*1024*1024,runtime.maxMemory()/5))releaseIndex();else drain();}
    static long mix(long hash,long next){return (hash^next)*0x100000001b3L;}
    static long hash(Record r){long h=mix(0xcbf29ce484222325L,r.time);h=mix(h,r.nanoPart);h=mix(h,r.pid);h=mix(h,r.tid);h=mix(h,r.system?1:0);h=mix(h,r.level.hashCode());h=mix(h,r.tag.hashCode());h=mix(h,r.message.hashCode());h=mix(h,r.app.hashCode());h=mix(h,r.process.hashCode());h=mix(h,r.source.hashCode());h=mix(h,r.platform.hashCode());h=mix(h,r.subsystem.hashCode());return mix(h,r.category.hashCode());}
    static boolean same(Record a,Record b){return a.time==b.time&&a.nanoPart==b.nanoPart&&a.pid==b.pid&&a.tid==b.tid&&a.system==b.system&&Objects.equals(a.level,b.level)&&Objects.equals(a.tag,b.tag)&&Objects.equals(a.message,b.message)&&Objects.equals(a.app,b.app)&&Objects.equals(a.process,b.process)&&Objects.equals(a.source,b.source)&&Objects.equals(a.platform,b.platform)&&Objects.equals(a.subsystem,b.subsystem)&&Objects.equals(a.category,b.category);}
}
