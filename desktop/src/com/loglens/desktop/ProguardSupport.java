package com.loglens.desktop;
import com.android.tools.r8.retrace.*;import java.nio.file.*;import java.nio.file.attribute.*;import java.lang.ref.WeakReference;import java.util.*;import java.util.regex.Pattern;
/** Uses the same R8 Retrace engine as the inspected original, keeping raw logs intact. */
final class ProguardSupport {
    final Path path;final RetraceCommand.Builder builder;
    static final Pattern STACK=Pattern.compile("(?s).*\n\\s*at .+\\(.+\\)\n.*");
    static final LinkedHashMap<Path,Cached> CACHE=new LinkedHashMap<>(8,.75f,true);
    static final class Cached{final BasicFileAttributes attrs;final WeakReference<ProguardSupport> value;Cached(BasicFileAttributes attrs,ProguardSupport value){this.attrs=attrs;this.value=new WeakReference<>(value);}}
    static synchronized ProguardSupport open(Path path)throws java.io.IOException{
        Path key=path.toRealPath();BasicFileAttributes attrs=Files.readAttributes(key,BasicFileAttributes.class);Cached cached=CACHE.get(key);ProguardSupport previous=cached==null?null:cached.value.get();
        if(previous!=null&&cached.attrs.size()==attrs.size()&&cached.attrs.lastModifiedTime().equals(attrs.lastModifiedTime())&&Objects.equals(cached.attrs.fileKey(),attrs.fileKey()))return previous;
        ProguardSupport next=new ProguardSupport(path);CACHE.put(key,new Cached(attrs,next));while(CACHE.size()>8)CACHE.remove(CACHE.keySet().iterator().next());return next;
    }
    ProguardSupport(Path path){this.path=path;builder=RetraceCommand.builder().setMappingSupplier(ProguardMappingSupplier.builder().setProguardMapProducer(ProguardMapProducer.fromPath(path)).build());Retrace.run(builder.setStackTrace(Collections.emptyList()).setRetracedStackTraceConsumer(lines->{}).build());}
    synchronized String rewrite(String message){if(!STACK.matcher(message).matches())return message;List<String> output=new ArrayList<>();try{Retrace.run(builder.setStackTrace(Arrays.asList(message.split("\n",-1))).setRetracedStackTraceConsumer(output::addAll).build());}finally{builder.setStackTrace(Collections.emptyList()).setRetracedStackTraceConsumer(lines->{});}String next=String.join("\n",output);return next.equals(message)?message:"已根据以下映射还原堆栈："+path+"\n"+next;}
}
