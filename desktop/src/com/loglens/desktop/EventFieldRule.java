package com.loglens.desktop;

import com.loglens.core.Json;
import java.math.BigDecimal;
import java.util.*;

/** Required attribute names keep their old meaning; key=value also checks value. */
final class EventFieldRule {
    final String key;final boolean compare;final Object expected;
    EventFieldRule(String key,boolean compare,Object expected){this.key=key;this.compare=compare;this.expected=expected;}
    static List<EventFieldRule> parse(String text){
        List<EventFieldRule> result=new ArrayList<>();
        for(String line:text.split("\\r?\\n")){
            line=line.trim();if(line.isEmpty())continue;int equals=line.indexOf('=');
            if(equals<0){for(String key:LabModel.lines(line))result.add(new EventFieldRule(key,false,null));continue;}
            String key=line.substring(0,equals).trim(),value=line.substring(equals+1).trim();
            if(key.isEmpty())throw new IllegalArgumentException("属性规则缺少字段名："+line);
            AnalyticsDocument.Parser parser=new AnalyticsDocument.Parser("value="+value);Object fields;
            try{fields=parser.root();}catch(IllegalArgumentException error){throw new IllegalArgumentException("属性规则无效："+key+"；"+error.getMessage());}
            if(!(fields instanceof Map)||((Map<?,?>)fields).size()!=1)throw new IllegalArgumentException("key=value 属性规则请每行填写一项，带逗号的值请加引号："+key);
            result.add(new EventFieldRule(key,true,((Map<?,?>)fields).get("value")));
        }
        return result;
    }
    String problem(Object properties){
        Object actual=LabModel.path(properties,key);
        if(actual==null&&(!compare||expected!=null||!exists(properties,key)))return "缺字段："+key;
        if(compare&&!equal(actual,expected))return "字段值不符："+key+"（期望 "+Json.write(expected)+"，实际 "+Json.write(actual)+"）";
        return "";
    }
    static boolean exists(Object value,String path){
        if(path.trim().isEmpty())return false;
        for(String key:path.replace("$.","").replace('[','.').replace("]","").split("\\.")){
            if(key.isEmpty()||key.equals("$"))continue;
            if(value instanceof Map){Map<?,?> object=(Map<?,?>)value;if(!object.containsKey(key))return false;value=object.get(key);}
            else if(value instanceof List)try{value=((List<?>)value).get(Integer.parseInt(key));}catch(RuntimeException error){return false;}
            else return false;
        }
        return true;
    }
    static boolean equal(Object a,Object b){
        if(a instanceof Number&&b instanceof Number)try{return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()))==0;}catch(NumberFormatException error){return Objects.equals(a,b);}
        if(a instanceof Map&&b instanceof Map){Map<?,?> x=(Map<?,?>)a,y=(Map<?,?>)b;if(!x.keySet().equals(y.keySet()))return false;for(Object key:x.keySet())if(!equal(x.get(key),y.get(key)))return false;return true;}
        if(a instanceof List&&b instanceof List){List<?> x=(List<?>)a,y=(List<?>)b;if(x.size()!=y.size())return false;for(int i=0;i<x.size();i++)if(!equal(x.get(i),y.get(i)))return false;return true;}
        return Objects.equals(a,b);
    }
}
