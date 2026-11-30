package com.loglens.core;
import java.util.*;
/** Character-bounded history with monotonic cursors for incremental consumers. */
public final class LogBuffer {
 private Record[] rows=new Record[16];private int head,size,chars;private long sequence;public long dropped;public volatile int limit;
 public static final class Delta {public final List<Record> rows;public final long first,start,next;public final int total;Delta(List<Record> r,long f,long s,long n,int t){rows=r;first=f;start=s;next=n;total=t;}}
 public LogBuffer(int limit){if(limit<1)throw new IllegalArgumentException("缓存容量无效");this.limit=limit;}
 public synchronized void setLimit(int value){if(value<1)throw new IllegalArgumentException("缓存容量无效");limit=value;trim();if(rows.length>64&&size<rows.length/4)resize(Math.max(16,size*2));}
 private void resize(int capacity){Record[] next=new Record[capacity];for(int i=0;i<size;i++)next[i]=rows[(head+i)%rows.length];rows=next;head=0;}
 private void trim(){while(chars>limit&&size>0){Record old=rows[head];rows[head]=null;head=(head+1)%rows.length;size--;chars-=old.message.length();dropped++;}}
 public synchronized void add(Record r){if(size==rows.length)resize(rows.length*2);rows[(head+size)%rows.length]=r;size++;sequence++;chars+=r.message.length();trim();}
 public synchronized Delta since(long cursor){long first=sequence-size,start=Math.max(first,Math.min(cursor,sequence));List<Record> result=new ArrayList<>((int)(sequence-start));for(int i=(int)(start-first);i<size;i++)result.add(rows[(head+i)%rows.length]);return new Delta(result,first,start,sequence,size);}
 public synchronized List<Record> snapshot(){List<Record> result=new ArrayList<>(size);for(int i=0;i<size;i++)result.add(rows[(head+i)%rows.length]);return result;}
 public synchronized void clear(){rows=new Record[16];head=size=chars=0;dropped=0;}
 public synchronized long cursor(){return sequence;}
 public synchronized int size(){return size;}
}
