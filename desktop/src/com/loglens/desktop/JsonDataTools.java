package com.loglens.desktop;

import com.loglens.core.Json;
import java.math.BigInteger;
import java.util.*;

/** Local, bounded transformations over the lossless model; never parses numbers as doubles. */
final class JsonDataTools {
    static final int MAX_DIFFS=5000,MAX_OUTPUT=32*1024*1024;
    static final class Difference {
        final String kind,path,before,after;final JsonStructure.Node left,right;
        Difference(String kind,String path,JsonStructure a,JsonStructure.Node left,JsonStructure b,JsonStructure.Node right){this.kind=kind;this.path=path;this.left=left;this.right=right;before=left==null?"":a.raw(left);after=right==null?"":b.raw(right);}
    }
    static final class Comparison {
        final JsonStructure left,right;final List<Difference> differences=new ArrayList<>();boolean truncated;
        Comparison(String a,String b){left=parse(a,"左侧");right=parse(b,"右侧");compare(left.root,right.root,"$");}
        void add(String kind,String path,JsonStructure.Node a,JsonStructure.Node b){if(differences.size()==MAX_DIFFS){truncated=true;return;}differences.add(new Difference(kind,path,left,a,right,b));}
        void compare(JsonStructure.Node a,JsonStructure.Node b,String path){
            if(truncated)return;
            if(a==null){add("新增",path,null,b);return;}if(b==null){add("删除",path,a,null);return;}
            if(!a.type.equals(b.type)){add("类型变化",path,a,b);return;}
            if(a.type.equals("object")){Map<String,JsonStructure.Node> am=fields(a),bm=fields(b);for(Map.Entry<String,JsonStructure.Node> entry:am.entrySet())compare(entry.getValue(),bm.get(entry.getKey()),path+"["+Json.write(entry.getKey())+"]");for(Map.Entry<String,JsonStructure.Node> entry:bm.entrySet())if(!am.containsKey(entry.getKey()))compare(null,entry.getValue(),path+"["+Json.write(entry.getKey())+"]");}
            else if(a.type.equals("array")){for(int i=0;i<Math.max(a.children.size(),b.children.size())&&!truncated;i++)compare(i<a.children.size()?a.children.get(i):null,i<b.children.size()?b.children.get(i):null,path+"["+i+"]");}
            else {boolean same=a.type.equals("string")?a.string.equals(b.string):a.type.equals("number")?number(a.literal).equals(number(b.literal)):a.literal.equals(b.literal);if(!same)add("值变化",path,a,b);}
        }
        String report(){StringBuilder out=new StringBuilder("类型\t路径\t左侧\t右侧\n");for(Difference d:differences)out.append(d.kind).append('\t').append(d.path).append('\t').append(d.before.replace("\n","\\n").replace("\r","\\r").replace("\t","\\t")).append('\t').append(d.after.replace("\n","\\n").replace("\r","\\r").replace("\t","\\t")).append('\n');if(truncated)out.append("结果已截断，仅显示前 ").append(MAX_DIFFS).append(" 处差异\n");return out.toString();}
    }
    // Canonical decimal coefficient and exponent, including exponents beyond BigDecimal's
    // integer scale. This compares huge JSON numbers without rounding or expanding zeros.
    static String number(String raw){int e=Math.max(raw.indexOf('e'),raw.indexOf('E'));String base=e<0?raw:raw.substring(0,e);BigInteger exponent=e<0?BigInteger.ZERO:new BigInteger(raw.substring(e+1));boolean negative=base.startsWith("-");if(negative)base=base.substring(1);int dot=base.indexOf('.');if(dot>=0){exponent=exponent.subtract(BigInteger.valueOf(base.length()-dot-1));base=base.substring(0,dot)+base.substring(dot+1);}int start=0,end=base.length();while(start<end&&base.charAt(start)=='0')start++;if(start==end)return "0";while(base.charAt(end-1)=='0')end--;exponent=exponent.add(BigInteger.valueOf(base.length()-end));return (negative?"-":"")+base.substring(start,end)+"e"+exponent;}
    static Map<String,JsonStructure.Node> fields(JsonStructure.Node n){Map<String,JsonStructure.Node> result=new LinkedHashMap<>();for(JsonStructure.Node child:n.children)result.put(child.key,child);return result;}
    static String sortKeysPretty(String value,String label){JsonStructure model=parse(value,label);StringBuilder out=new StringBuilder();writeSorted(model,model.root,0,out);return out.toString();}
    private static void writeSorted(JsonStructure m,JsonStructure.Node n,int depth,StringBuilder out){
        if(!n.container()){out.append(m.raw(n));return;}
        boolean obj=n.type.equals("object");
        out.append(obj?'{':'[');
        if(!n.children.isEmpty()){
            List<JsonStructure.Node> items=new ArrayList<>(n.children);
            if(obj)items.sort(Comparator.comparing(c->c.key));
            for(int i=0;i<items.size();i++){
                if(i>0)out.append(',');
                out.append('\n');indent(out,depth+1);
                JsonStructure.Node child=items.get(i);
                if(obj)out.append(m.text,child.keyStart,child.keyEnd).append(": ");
                writeSorted(m,child,depth+1,out);
            }
            out.append('\n');indent(out,depth);
        }
        out.append(obj?'}':']');
    }
    static JsonStructure parse(String value,String label){try{JsonStructure model=new JsonStructure(value);unique(model.root);return model;}catch(JsonStructure.Invalid ex){int[] lc=JsonEditorFeatures.lineColumn(value,ex.offset);throw new IllegalArgumentException(label+"第 "+lc[0]+" 行，第 "+lc[1]+" 列："+ex.getMessage());}}
    static void unique(JsonStructure.Node node){if(node.type.equals("object")){Set<String> keys=new HashSet<>();for(JsonStructure.Node child:node.children)if(!keys.add(child.key))throw new IllegalArgumentException("同一对象含重复字段 “"+child.key+"”，请先消除重复字段再对比或转换");}for(JsonStructure.Node child:node.children)unique(child);}
    static String convert(String value,String format){JsonStructure model=parse(value,"");StringBuilder out=new StringBuilder();if(format.equals("YAML")){yaml(model,model.root,0,out);out.append('\n');}else if(format.equals("XML")){out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");xml(model,model.root,"json",0,out);}else if(format.equals("CSV"))csv(model,out);else throw new IllegalArgumentException("不支持的格式："+format);limit(out);return out.toString();}
    static void limit(StringBuilder out){if(out.length()>MAX_OUTPUT)throw new IllegalArgumentException("转换结果超过 32 MiB，请缩小数据范围");}
    static void indent(StringBuilder out,int depth){for(int i=0;i<depth;i++)out.append("  ");}
    static String scalar(JsonStructure m,JsonStructure.Node n){return n.type.equals("string")?Json.write(n.string):n.container()?m.raw(n):n.literal;}
    static void yaml(JsonStructure m,JsonStructure.Node n,int depth,StringBuilder out){
        if(!n.container()||n.children.isEmpty()){if(n.type.equals("number")&&(n.literal.indexOf('e')>=0||n.literal.indexOf('E')>=0))out.append("!!float ");out.append(n.type.equals("object")?"{}":n.type.equals("array")?"[]":scalar(m,n));return;}
        for(int i=0;i<n.children.size();i++){if(i>0)out.append('\n');indent(out,depth);JsonStructure.Node child=n.children.get(i);if(n.type.equals("object"))out.append(Json.write(child.key)).append(':');else out.append('-');if(child.container()&&!child.children.isEmpty()){out.append('\n');yaml(m,child,depth+1,out);}else{out.append(' ');yaml(m,child,depth+1,out);}limit(out);}
    }
    static String xmlEscape(String value){StringBuilder out=new StringBuilder();for(int i=0;i<value.length();){int c=value.codePointAt(i);i+=Character.charCount(c);if(!(c==9||c==10||c==13||c>=32&&c<=0xd7ff||c>=0xe000&&c<=0xfffd||c>=0x10000&&c<=0x10ffff))throw new IllegalArgumentException("内容含 XML 1.0 无法表示的控制字符或孤立代理字符，无法无损转换");switch(c){case '&':out.append("&amp;");break;case '<':out.append("&lt;");break;case '>':out.append("&gt;");break;case '"':out.append("&quot;");break;case '\r':out.append("&#13;");break;case '\n':out.append("&#10;");break;case '\t':out.append("&#9;");break;default:out.appendCodePoint(c);}}return out.toString();}
    static void xml(JsonStructure m,JsonStructure.Node n,String tag,int depth,StringBuilder out){indent(out,depth);out.append('<').append(tag).append(" type=\"").append(n.type).append('"');if(n.key!=null)out.append(" name=\"").append(xmlEscape(n.key)).append('"');if(n.type.equals("null")){out.append("/>\n");return;}out.append('>');if(n.container()){out.append('\n');for(JsonStructure.Node child:n.children){xml(m,child,n.type.equals("object")?"field":"item",depth+1,out);limit(out);}indent(out,depth);}else out.append(xmlEscape(n.type.equals("string")?n.string:n.literal));out.append("</").append(tag).append(">\n");}
    static void csv(JsonStructure model,StringBuilder out){JsonStructure.Node root=model.root;if(!root.type.equals("array"))throw new IllegalArgumentException("CSV 需要对象数组，例如 [{\"name\":\"甲\",\"age\":20}]");LinkedHashSet<String> columns=new LinkedHashSet<>();for(JsonStructure.Node row:root.children){if(!row.type.equals("object"))throw new IllegalArgumentException("CSV 每一行必须是对象，暂不支持混合类型数组");for(JsonStructure.Node cell:row.children)columns.add(cell.key);}List<String> names=new ArrayList<>(columns);csvRow(names,out);for(JsonStructure.Node row:root.children){Map<String,JsonStructure.Node> fields=fields(row);List<String> cells=new ArrayList<>();for(String name:names){JsonStructure.Node cell=fields.get(name);cells.add(cell==null?"":cell.type.equals("string")?cell.string:cell.container()?JsonStructure.format(model.raw(cell),false):cell.literal);}csvRow(cells,out);limit(out);}}
    static void csvRow(List<String> cells,StringBuilder out){for(int i=0;i<cells.size();i++){if(i>0)out.append(',');out.append('"').append(cells.get(i).replace("\"","\"\"")).append('"');}out.append("\r\n");}
}
