package com.loglens.desktop;
import com.loglens.core.Json;import com.loglens.core.Record;
import java.util.*;

/** Data analysis is deterministic and independent of the visible tail/filter. */
final class LabModel {
    static Object path(Object value,String path){if(path.trim().isEmpty())return null;for(String key:path.replace("$.","").replace('[','.').replace("]","").split("\\.")){if(key.isEmpty()||key.equals("$"))continue;if(value instanceof Map)value=((Map<?,?>)value).get(key);else if(value instanceof List)try{value=((List<?>)value).get(Integer.parseInt(key));}catch(Exception e){return null;}else return null;}return value;}
    static Object document(String text){try{return Json.read(text);}catch(Exception ignored){}int at=text.indexOf('{'),end=text.lastIndexOf('}');if(at>=0&&end>at)try{return Json.read(text.substring(at,end+1));}catch(Exception ignored){}return null;}
    static String str(Object value){return value==null?"":String.valueOf(value);}
    static long number(Object value){return value instanceof Number?((Number)value).longValue():0;}
    static String signature(String value){String line=value.split("\\r?\\n",2)[0];return line.replaceAll("(?i)[0-9a-f]{8}-[0-9a-f-]{27,}","<id>").replaceAll("\\b\\d+\\b","#");}
    static List<Map<String,Object>> issues(List<Record> logs,List<Map<String,Object>> flows,long slow){
        Map<String,Map<String,Object>> groups=new LinkedHashMap<>();
        for(Record r:logs){String lower=r.message.toLowerCase(Locale.ROOT),kind=lower.contains("anr in ")||lower.contains("input dispatching timed out")?"无响应 ANR":Record.severity(r.level)>=4?lower.contains("fatal exception")?"崩溃":"错误日志":"";if(kind.isEmpty())continue;String title=r.tag+" · "+signature(r.message);addIssue(groups,kind,title,r.time,r.line(),r,null);}
        for(Map<String,Object> f:flows){String error=str(f.get("error")),kind=!error.isEmpty()?"网络异常":number(f.get("status"))>=400?"接口失败":number(f.get("elapsedMs"))>=slow?"慢请求":"";if(kind.isEmpty())continue;String address=NetworkState.safeUrl(str(f.get("url"))).split("\\?",2)[0],title=(f.containsKey("scenario")?"[故障模拟] ":"")+str(f.get("method"))+" "+address+" · "+str(f.get("status"));addIssue(groups,kind,title,(long)(NetworkWorkspace.num(f.get("time"))*1000),Json.write(f),null,f);}
        List<Map<String,Object>> result=new ArrayList<>(groups.values());result.sort((a,b)->Long.compare(number(b.get("last")),number(a.get("last"))));return result;
    }
    static void addIssue(Map<String,Map<String,Object>> groups,String kind,String title,long time,String sample,Record record,Map<String,Object> flow){String key=kind+"|"+title;Map<String,Object> g=groups.get(key);if(g==null){g=WorkspaceState.map("kind",kind,"title",title,"count",0,"first",time,"last",time,"samples",new ArrayList<String>());groups.put(key,g);}g.put("count",number(g.get("count"))+1);g.put("first",Math.min(number(g.get("first")),time));g.put("last",Math.max(number(g.get("last")),time));List<String> samples=(List<String>)g.get("samples");if(samples.size()<10)samples.add(sample);if(record!=null)g.put("record",record);if(flow!=null)g.put("flow",flow);}
    static List<Map<String,Object>> events(List<Map<String,Object>> evidence,Map<String,Object> config,boolean finish){
        List<Map<String,Object>> result=new ArrayList<>();List<String> order=lines(str(config.get("order")));List<EventFieldRule> required=EventFieldRule.parse(str(config.get("required")));Map<String,Integer> next=new HashMap<>();Map<String,Set<String>> seen=new LinkedHashMap<>();Map<String,Long> duplicates=new HashMap<>();long window=number(config.get("window"))*1000;
        evidence.sort((a,b)->Long.compare(number(a.get("time")),number(b.get("time"))));
        for(Map<String,Object> item:evidence){if(number(item.get("time"))<number(config.get("since")))continue;String raw=str(item.get("body"));AnalyticsDocument.Result parsed=AnalyticsDocument.read(raw,str(config.get("format")));if(!parsed.error.isEmpty()){result.add(WorkspaceState.map("time",number(item.get("time")),"name",parsed.name.isEmpty()?"无法解析事件":parsed.name,"session","","source",item.get("source"),"format",parsed.format,"result","解析失败："+parsed.error,"body",raw,"rawBody",raw,"passed",false));if(result.size()>=20000)return result;continue;}Object doc=parsed.value;List<?> batch=doc instanceof List?(List<?>)doc:Collections.singletonList(doc);Object nested=path(doc,str(config.get("array")));if(nested instanceof List)batch=(List<?>)nested;
            for(Object event:batch){Object nameValue=path(event,str(config.get("event")));if(nameValue==null)continue;String name=str(nameValue),session=str(path(event,str(config.get("session")))),id=str(path(event,str(config.get("identity"))));Object properties=path(event,str(config.get("properties")));List<String> problems=new ArrayList<>();
                for(EventFieldRule rule:required){String problem=rule.problem(properties);if(!problem.isEmpty())problems.add(problem);}
                String unique=id.isEmpty()?session+"|"+name+"|"+Json.write(properties):id;long time=number(item.get("time"));Long previous=duplicates.put(unique,time);boolean repeated=previous!=null&&time-previous<=window;if(repeated)problems.add(id.isEmpty()?"疑似重复":"事件标识重复");
                if(!order.isEmpty()){
                    if(session.isEmpty())problems.add("缺少会话标识，未判定顺序");
                    else {int index=order.indexOf(name),expected=next.getOrDefault(session,0);if(index>=0)seen.computeIfAbsent(session,x->new LinkedHashSet<>()).add(name);if(index>=0&&!repeated){if(index>expected)problems.add("跳过前序事件："+String.join(", ",order.subList(expected,index)));else if(index<expected)problems.add("事件顺序回退");next.put(session,Math.max(expected,index+1));}}
                }
                Map<String,Object> row=WorkspaceState.map("time",time,"name",name,"session",session,"source",item.get("source"),"format",parsed.format,"result",problems.isEmpty()?"通过":String.join("；",problems),"body",Json.write(event),"passed",problems.isEmpty());if(parsed.format.equals("key=value"))row.put("rawBody",raw);result.add(row);if(result.size()>=20000)return result;
            }
        }
        if(finish&&!order.isEmpty())for(Map.Entry<String,Set<String>> entry:seen.entrySet())for(String expected:order)if(!entry.getValue().contains(expected))result.add(WorkspaceState.map("time",System.currentTimeMillis(),"name",expected,"session",entry.getKey(),"source","本轮检查","result","漏报：本轮未见该事件","body","根据配置的事件顺序与当前缓存判断；未采集或已淘汰的记录不在检查范围。","passed",false));
        if(finish&&seen.isEmpty()&&!order.isEmpty())result.add(WorkspaceState.map("time",System.currentTimeMillis(),"name","无法判断漏报","session","","source","本轮检查","result","没有带会话标识的事件，请核对字段路径、数据源及采集范围。","body","","passed",false));
        return result;
    }
    static List<String> lines(String text){List<String> values=new ArrayList<>();for(String line:text.split("[,，\\r\\n]+"))if(!line.trim().isEmpty())values.add(line.trim());return values;}
}
