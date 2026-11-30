package com.loglens.core;
import java.io.*;import java.nio.charset.StandardCharsets;import java.util.*;import java.util.concurrent.*;import java.util.function.Consumer;
public final class StreamPump {
 public static void read(InputStream input,Consumer<Record> sink)throws IOException{final LogParser parser=new LogParser();final Object lock=new Object();final long[] last={0};ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"loglens-tail");t.setDaemon(true);return t;});timer.scheduleAtFixedRate(()->{synchronized(lock){if(last[0]>0&&System.currentTimeMillis()-last[0]>=250){for(Record r:parser.flush())sink.accept(r);last[0]=0;}}},100,100,TimeUnit.MILLISECONDS);
  try{BufferedReader reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8));String line;while((line=reader.readLine())!=null){synchronized(lock){for(Record r:parser.line(line))sink.accept(r);last[0]=System.currentTimeMillis();}}}finally{timer.shutdownNow();synchronized(lock){for(Record r:parser.flush())sink.accept(r);}}
 }
}
