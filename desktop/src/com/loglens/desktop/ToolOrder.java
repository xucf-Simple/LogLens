package com.loglens.desktop;

import java.util.*;

/** Stable tool IDs, independent of translated labels, with forward-compatible restore. */
final class ToolOrder {
    static final int COMMON_LIMIT=5;
    final LinkedHashMap<String,String[]> catalog=new LinkedHashMap<>();
    final List<String> ids=new ArrayList<>();
    int commonLimit=COMMON_LIMIT;
    ToolOrder(String[][] tools){for(String[] tool:tools)catalog.put(tool[0],tool);restore(null);}
    void restore(Object saved){
        ids.clear();
        if(saved instanceof List)for(Object value:(List<?>)saved)if(value instanceof String&&catalog.containsKey(value)&&!ids.contains(value))ids.add((String)value);
        for(String id:catalog.keySet())if(!ids.contains(id))ids.add(id);
    }
    int normalizeCommonLimit(int limit){
        int max=Math.max(1,catalog.size());
        if(limit<=0)return max;
        return Math.max(1,Math.min(max,limit));
    }
    boolean setCommonLimit(int limit){
        int normalized=normalizeCommonLimit(limit);
        if(commonLimit==normalized)return false;
        commonLimit=normalized;
        return true;
    }
    void resetOrder(){restore(null);}
    List<String[]> entries(){List<String[]> values=new ArrayList<>();for(String id:ids)values.add(catalog.get(id));return values;}
    List<String> common(){return new ArrayList<>(ids.subList(0,Math.min(commonLimit,ids.size())));}
    boolean moveBefore(String id,int insertion){
        int from=ids.indexOf(id);if(from<0)return false;
        int next=Math.max(0,Math.min(ids.size(),insertion));if(next>from)next--;
        if(next==from)return false;ids.remove(from);ids.add(next,id);return true;
    }
}
