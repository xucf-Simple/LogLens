package com.loglens.desktop;

import com.loglens.core.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.prefs.*;

/** File-backed Preferences API, preserving existing callers and typed values. */
final class DataPreferences extends AbstractPreferences {
    final Path file;final Map<String,String> values=new LinkedHashMap<>();
    DataPreferences(Path file)throws IOException{super(null,"");this.file=file;if(Files.exists(file)){Object data=Json.read(new String(Files.readAllBytes(file),StandardCharsets.UTF_8));if(!(data instanceof Map))throw new IOException("偏好配置不是对象");for(Map.Entry<?,?> entry:((Map<?,?>)data).entrySet())if(entry.getValue() instanceof String)values.put(entry.getKey().toString(),(String)entry.getValue());}}
    protected void putSpi(String key,String value){values.put(key,value);persist();}
    protected String getSpi(String key){return values.get(key);}
    protected void removeSpi(String key){values.remove(key);persist();}
    protected void removeNodeSpi()throws BackingStoreException{throw new BackingStoreException("不能移除数据配置根节点");}
    protected String[] keysSpi(){return values.keySet().toArray(new String[0]);}
    protected String[] childrenNamesSpi(){return new String[0];}
    protected AbstractPreferences childSpi(String name){throw new UnsupportedOperationException("配置不使用子节点");}
    protected void syncSpi(){}protected void flushSpi(){persist();}
    void persist(){try{StoragePaths.writeJson(file,values);}catch(IOException e){throw new UncheckedIOException("保存偏好设置失败："+file,e);}}
}
