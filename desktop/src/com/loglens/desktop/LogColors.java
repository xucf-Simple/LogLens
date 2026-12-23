package com.loglens.desktop;
import java.awt.Color;import java.util.*;import java.util.regex.*;import javax.swing.text.*;

/** Bounded visual token coloring. Never modifies records, filtering or exported text. */
final class LogColors {
    static final int MAX_TEXT=65536,MAX_SPANS=512,MAX_RULES=64;
    static final String[] TYPES={"event","key","value","keyword"},TYPE_NAMES={"事件名","字段名","字段值（按字段名）","正文关键词"};
    final Map<String,Color> colors=new LinkedHashMap<>();final List<Rule> rules=new ArrayList<>();final Map<Integer,AttributeSet> attributes=new HashMap<>();boolean enabled=true;
    static final class Rule {boolean enabled=true;String type,match;Color color;Rule(String t,String m,Color c){type=t;match=m;color=c;}}
    static final class Span {final int start,end;final Color color;Span(int a,int b,Color c){start=a;end=b;color=c;}}
    static final Pattern KEYS=Pattern.compile("(?<![\\p{L}\\p{N}_])(?:\"((?:\\\\.|[^\"\\\\]){1,128})\"|'([^'\\r\\n]{1,128})'|([\\p{L}_][\\p{L}\\p{N}_.-]{0,127}))\\s*([=:])\\s*");
    static final Pattern EVENT=Pattern.compile("onEvent\\s*\\(\\s*\\)\\s*:\\s*([^,\\s}]{1,128})");
    static final Pattern NUMBER=Pattern.compile("-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");
    LogColors(){defaults();}
    void defaults(){colors.clear();rules.clear();enabled=true;colors.put("event",new Color(121,65,180));colors.put("key",new Color(0,119,135));colors.put("value",new Color(45,120,77));colors.put("number",new Color(175,99,21));colors.put("boolean",new Color(153,65,118));colors.put("link",new Color(46,111,210));}
    Color get(String key,Color fallback){Color value=colors.get(key);return value==null?fallback:value;}
    Color rule(String type,String match,Color fallback){for(int i=rules.size()-1;i>=0;i--){Rule r=rules.get(i);if(r.enabled&&r.type.equals(type)&&r.match.equals(match))return r.color;}return fallback;}
    private static boolean isNumber(String s){
        int n=s.length();if(n==0)return false;
        int i=0;if(s.charAt(0)=='-'){if(n==1)return false;i=1;}
        int digits=0;while(i<n&&s.charAt(i)>='0'&&s.charAt(i)<='9'){i++;digits++;}
        if(digits==0)return false;
        if(i<n&&s.charAt(i)=='.'){i++;int frac=0;while(i<n&&s.charAt(i)>='0'&&s.charAt(i)<='9'){i++;frac++;}if(frac==0)return false;}
        if(i<n&&(s.charAt(i)=='e'||s.charAt(i)=='E')){i++;if(i<n&&(s.charAt(i)=='+'||s.charAt(i)=='-'))i++;int exp=0;while(i<n&&s.charAt(i)>='0'&&s.charAt(i)<='9'){i++;exp++;}if(exp==0)return false;}
        return i==n;
    }
    List<Span> spans(String content){
        if(!enabled||content==null||content.isEmpty())return Collections.emptyList();
        String text=content.length()>MAX_TEXT?content.substring(0,MAX_TEXT):content;
        List<Span> out=null;
        if(text.indexOf('=')>=0||text.indexOf(':')>=0){
            Matcher keys=KEYS.matcher(text);
            while(keys.find()&&(out==null||out.size()<MAX_SPANS-4)){
                String key=keys.group(1)!=null?keys.group(1):keys.group(2)!=null?keys.group(2):keys.group(3);
                int from=keys.end();if(from>=text.length()||text.startsWith("//",from))continue;
                int a=keys.group(1)!=null?keys.start(1):keys.group(2)!=null?keys.start(2):keys.start(3),b=keys.group(1)!=null?keys.end(1):keys.group(2)!=null?keys.end(2):keys.end(3);
                if(out==null)out=new ArrayList<>(8);
                out.add(new Span(a,b,rule("key",key,get("key",Desktop.TEXT))));
                char c=text.charAt(from);if(c=='{'||c=='[')continue;
                int end=from;
                if(c=='\"'||c=='\''){boolean escaped=false;for(end=from+1;end<text.length();end++){char v=text.charAt(end);if(v==c&&!escaped){end++;break;}if(v=='\\'&&!escaped)escaped=true;else escaped=false;}}
                else {while(end<text.length()&&",}]\r\n".indexOf(text.charAt(end))<0)end++;while(end>from&&Character.isWhitespace(text.charAt(end-1)))end--;}
                if(end<=from)continue;
                String value=text.substring(from,end);
                Color color=get(isNumber(value)?"number":value.equals("true")||value.equals("false")||value.equals("null")?"boolean":"value",Desktop.TEXT);
                if(key.equals("event_name")||key.equals("eventName")||key.equals("event")){String name=value.length()>1&&(c=='\"'||c=='\'')?value.substring(1,value.length()-1):value;color=rule("event",name,get("event",color));}
                color=rule("value",key,color);
                out.add(new Span(from,end,color));
            }
        }
        if(text.indexOf("onEvent")>=0){
            Matcher event=EVENT.matcher(text);
            while(event.find()&&(out==null||out.size()<MAX_SPANS)){
                if(out==null)out=new ArrayList<>(4);
                out.add(new Span(event.start(1),event.end(1),rule("event",event.group(1),get("event",Desktop.TEXT))));
            }
        }
        if(!rules.isEmpty()){
            for(Rule rule:rules)if(rule.enabled&&rule.type.equals("keyword")&&!rule.match.isEmpty()){
                for(int start=0;out==null||out.size()<MAX_SPANS;){
                    int at=text.indexOf(rule.match,start);if(at<0)break;
                    if(out==null)out=new ArrayList<>(4);
                    out.add(new Span(at,at+rule.match.length(),rule.color));start=at+rule.match.length();
                }
            }
        }
        return out==null?Collections.emptyList():out;
    }
    void decorate(StyledDocument doc,int offset,String text){for(Span span:spans(text)){int rgb=span.color.getRGB();AttributeSet attrs=attributes.get(rgb);if(attrs==null){if(attributes.size()>=128)attributes.clear();SimpleAttributeSet created=new SimpleAttributeSet();StyleConstants.setForeground(created,span.color);attrs=created;attributes.put(rgb,attrs);}doc.setCharacterAttributes(offset+span.start,span.end-span.start,attrs,false);}}
    Map<String,Object> data(){Map<String,Object> palette=new LinkedHashMap<>();colors.forEach((key,c)->palette.put(key,c.getRGB()));List<Object> rs=new ArrayList<>();for(Rule r:rules)rs.add(WorkspaceState.map("enabled",r.enabled,"type",r.type,"match",r.match,"color",r.color.getRGB()));return WorkspaceState.map("enabled",enabled,"palette",palette,"rules",rs);}
    void restore(Map<?,?> data){defaults();enabled=!Boolean.FALSE.equals(data.get("enabled"));if(data.get("palette") instanceof Map){Map<?,?> values=(Map<?,?>)data.get("palette");for(String key:Arrays.asList("date","time","pid","tag","app","process","body","link","event","key","value","number","boolean"))if(values.get(key) instanceof Number)colors.put(key,new Color(((Number)values.get(key)).intValue()));}if(data.get("rules") instanceof List)for(Object item:(List<?>)data.get("rules")){if(!(item instanceof Map)||rules.size()>=MAX_RULES)continue;Map<?,?> r=(Map<?,?>)item;String type=Objects.toString(r.get("type"),""),match=Objects.toString(r.get("match"),"");if(!Arrays.asList(TYPES).contains(type)||match.isEmpty()||match.length()>256||!(r.get("color") instanceof Number))continue;Rule rule=new Rule(type,match,new Color(((Number)r.get("color")).intValue()));rule.enabled=!Boolean.FALSE.equals(r.get("enabled"));rules.add(rule);}}
}
