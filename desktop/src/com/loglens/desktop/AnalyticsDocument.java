package com.loglens.desktop;

import com.loglens.core.Json;
import java.util.*;
import java.util.regex.*;

/** Parse data, never expressions: JSON and Java-style key=value event records. */
final class AnalyticsDocument {
    static final int MAX_TEXT=1024*1024,MAX_DEPTH=32,MAX_VALUES=20000;
    static final Pattern EVENT=Pattern.compile("\\bonEvent\\s*\\(\\s*\\)\\s*:\\s*([\\p{L}_][\\p{L}\\p{N}_.$-]*)");
    static final Pattern ASSIGNMENT=Pattern.compile("(?<![\\p{L}\\p{N}_.$-])([\\p{L}_][\\p{L}\\p{N}_.$-]*)\\s*=(?!=)");
    static final class Result {
        final Object value;final String format,error,name;
        Result(Object value,String format,String error,String name){this.value=value;this.format=format;this.error=error;this.name=name;}
    }
    static Object json(String text){try{return Json.read(text);}catch(RuntimeException ignored){return null;}}
    static Result read(String raw,String mode){
        String text=raw.trim();boolean kvOnly="kv".equals(mode),jsonOnly="json".equals(mode);
        if(!kvOnly){Object whole=json(text);if(whole!=null)return new Result(whole,"JSON","","");}
        Matcher event=EVENT.matcher(text);boolean named=event.find();String name=named?event.group(1):"";
        // An onEvent name sits outside its info object, so preserve the wrapper
        // before trying the old embedded-JSON compatibility path.
        if(!jsonOnly&&named)return keyValue(text.substring(event.end()),name,true);
        if(!kvOnly){Object embedded=LabModel.document(text);if(embedded!=null)return new Result(embedded,"JSON","","");}
        if(jsonOnly||text.isEmpty())return new Result(null,"","","");
        return keyValue(text,"",kvOnly);
    }
    static Result keyValue(String text,String name,boolean reportError){
        try{
            if(text.length()>MAX_TEXT)throw new IllegalArgumentException("key=value 正文超过 1MiB");
            text=text.trim();while(text.startsWith(",")||text.startsWith(";"))text=text.substring(1).trim();
            if(text.isEmpty()){if(name.isEmpty())return new Result(null,"","","");Map<String,Object> value=new LinkedHashMap<>();value.put("event_name",name);value.put("properties",new LinkedHashMap<>());return new Result(value,"key=value","",name);}
            Matcher prefixed=ASSIGNMENT.matcher(text);if(text.startsWith("[")&&prefixed.find()&&text.indexOf(']')>=0&&text.indexOf(']')<prefixed.start())text=text.substring(prefixed.start());
            if(!text.startsWith("{")&&!text.startsWith("[")){
                Matcher start=ASSIGNMENT.matcher(text);if(!start.find())return new Result(null,"key=value",name.isEmpty()?"":"onEvent 后没有可识别的属性字段",name);
                text=text.substring(start.start());
            }
            Parser parser=new Parser(text);Object value=parser.root();
            if(parser.assignments==0&&name.isEmpty())return new Result(null,"","","");
            if(!name.isEmpty()){
                if(!(value instanceof Map))throw new IllegalArgumentException("onEvent 属性必须为对象");
                Map<String,Object> fields=(Map<String,Object>)value;
                if(!fields.containsKey("properties")){
                    Object info=fields.get("info");
                    fields.put("properties",info instanceof Map?info:new LinkedHashMap<>(fields));
                }
                if(!fields.containsKey("event_name"))fields.put("event_name",name);
            }
            return new Result(value,"key=value","",name);
        }catch(IllegalArgumentException error){return new Result(null,"key=value",reportError?error.getMessage():"",name);}
    }
    static final class Parser {
        final String text;int at,values,assignments;
        Parser(String text){this.text=text;}
        IllegalArgumentException error(String message){return new IllegalArgumentException(message+"（位置 "+(at+1)+"）");}
        void ws(){while(at<text.length()&&Character.isWhitespace(text.charAt(at)))at++;}
        void separators(){while(at<text.length()&&(Character.isWhitespace(text.charAt(at))||text.charAt(at)==','||text.charAt(at)==';'))at++;}
        Object root(){ws();Object value=at<text.length()&&text.charAt(at)=='{'?object(0,true):at<text.length()&&text.charAt(at)=='['?array(0):object(0,false);ws();if(at!=text.length())throw error("字段后有多余内容");return value;}
        void budget(int depth){if(depth>MAX_DEPTH)throw error("字段嵌套超过 32 层");if(++values>MAX_VALUES)throw error("字段数量超过限制");}
        boolean keyChar(char c){return Character.isLetterOrDigit(c)||c=='_'||c=='.'||c=='$'||c=='-';}
        String key(){ws();if(at==text.length())throw error("缺少字段名");if(text.charAt(at)=='\''||text.charAt(at)=='"')return quoted();int start=at;while(at<text.length()&&keyChar(text.charAt(at)))at++;if(start==at)throw error("字段名无效");return text.substring(start,at);}
        Map<String,Object> object(int depth,boolean braced){
            budget(depth);if(braced)at++;Map<String,Object> value=new LinkedHashMap<>();separators();
            while(at<text.length()){
                if(braced&&text.charAt(at)=='}'){at++;return value;}
                String key=key();ws();if(at==text.length()||(text.charAt(at)!='='&&text.charAt(at)!=':'))throw error("字段缺少 = 或 :");char separator=text.charAt(at++);if(separator=='='){assignments++;if(at<text.length()&&text.charAt(at)=='=')throw error("不支持表达式 ==");}
                if(value.containsKey(key))throw error("字段重复："+key);
                value.put(key,value(depth+1));int before=at;separators();
                if(at<text.length()&&(!braced||text.charAt(at)!='}')&&before==at)throw error("字段之间缺少逗号或空白");
            }
            if(braced)throw error("对象缺少右括号 }");return value;
        }
        List<Object> array(int depth){
            budget(depth);at++;List<Object> list=new ArrayList<>();ws();if(at<text.length()&&text.charAt(at)==']'){at++;return list;}
            while(at<text.length()){list.add(value(depth+1));ws();if(at==text.length())break;char separator=text.charAt(at++);if(separator==']')return list;if(separator!=','&&separator!=';')throw error("数组元素之间缺少逗号");ws();}
            throw error("数组缺少右括号 ]");
        }
        boolean nextAssignment(int index){
            while(index<text.length()&&Character.isWhitespace(text.charAt(index)))index++;
            int start=index;while(index<text.length()&&keyChar(text.charAt(index)))index++;if(index==start)return false;
            while(index<text.length()&&Character.isWhitespace(text.charAt(index)))index++;
            return index<text.length()&&text.charAt(index)=='='&&(index+1==text.length()||text.charAt(index+1)!='=');
        }
        Object value(int depth){
            budget(depth);ws();if(at==text.length())return "";char first=text.charAt(at);
            if(first=='{')return object(depth,true);if(first=='[')return array(depth);if(first=='\''||first=='"')return quoted();
            int start=at;while(at<text.length()){
                char c=text.charAt(at);if(c==','||c==';'||c=='}'||c==']')break;
                if(Character.isWhitespace(c)&&nextAssignment(at))break;at++;
            }
            String token=text.substring(start,at).trim();Object scalar=json(token);
            if(scalar instanceof Double&&!Double.isFinite((Double)scalar))return token;
            if(scalar instanceof Number&&token.matches("[+-]?0[0-9]+"))return token;
            return scalar instanceof Number||scalar instanceof Boolean||token.equals("null")?scalar:token;
        }
        String quoted(){
            char quote=text.charAt(at++);StringBuilder value=new StringBuilder();
            while(at<text.length()){
                char c=text.charAt(at++);if(c==quote)return value.toString();
                if(c!='\\'){value.append(c);continue;}if(at==text.length())throw error("字符串转义不完整");c=text.charAt(at++);
                if(c=='u'){if(at+4>text.length())throw error("Unicode 转义不完整");try{value.append((char)Integer.parseInt(text.substring(at,at+4),16));}catch(NumberFormatException error){throw error("Unicode 转义无效");}at+=4;}
                else if(c=='n')value.append('\n');else if(c=='r')value.append('\r');else if(c=='t')value.append('\t');else if(c=='b')value.append('\b');else if(c=='f')value.append('\f');else if(c=='\\'||c==quote||c=='/')value.append(c);else value.append('\\').append(c);
            }
            throw error("字符串缺少结束引号");
        }
    }
}
