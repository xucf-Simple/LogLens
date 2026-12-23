package com.loglens.core;
import java.util.*;
import java.util.regex.*;

/** Standalone query interpreter based on the inspected Logcat grammar. */
public final class Query {
    private static final Pattern STACK=Pattern.compile("\n\\s*at .+\\(.+\\)\n");
    private static final Set<String> FIREBASE=new HashSet<>(Arrays.asList("AppInstallOperation","AppInviteActivity","AppInviteAgent","AppInviteAnalytics","AppInviteLogger","BackgroundTask","ClassMapper","Connection","DataOperation","EventRaiser","FA","FirebaseAppIndex","FirebaseDatabase","FirebaseInstanceId","FirebaseMessaging","FirebaseRemoteConfig","NetworkRequest","Persistence","PersistentConnection","RepoOperation","RunLoop","StorageTask","SyncTree","Transaction","WebSocket"));
    interface Node { boolean match(Record record, long now); }
    private final Node root;
    public final boolean valid;
    public final String error;
    private Query(Node root, String error) { this.root = root; this.error = error; valid = error == null; }
    public boolean matches(Record record) { return record.system || matchesContent(record); }
    /** Evaluate structured process markers against the actual query, without the operational-notice bypass. */
    public boolean matchesContent(Record record) { return root.match(record, System.currentTimeMillis()); }
    public boolean matchesContent(Record record, long now) { return root.match(record, now); }
    static boolean containsIgnoreCase(String haystack, String needle) {
        int nLen = needle.length();
        if (nLen == 0) return true;
        int hLen = haystack.length();
        if (nLen > hLen) return false;
        char firstLo = Character.toLowerCase(needle.charAt(0));
        char firstUp = Character.toUpperCase(needle.charAt(0));
        int max = hLen - nLen;
        for (int i = 0; i <= max; i++) {
            char c = haystack.charAt(i);
            if ((c == firstLo || c == firstUp) && haystack.regionMatches(true, i, needle, 0, nLen)) {
                return true;
            }
        }
        return false;
    }
    public static Query compile(String input) { return compile(input, false, Collections.emptySet(),false); }
    public static Query compile(String input, boolean matchCase, Set<String> mine) {return compile(input,matchCase,mine,!mine.isEmpty());}
    public static Query compile(String input, boolean matchCase, Set<String> mine,boolean project) {
        
        Parser p = new Parser(input, matchCase, new HashSet<>(mine),project);
        Node node = input.isEmpty() ? (r,t)->true : input.trim().isEmpty() ? new Term("",input,matchCase,mine,project) : p.top();
        if (p.peek() != null) throw new IllegalArgumentException("多余的括号或运算符");
        return new Query(node, null);
    }
    /** Syntax errors fall back to the complete input as a plain line filter. */
    public static Query parse(String input, boolean matchCase, Set<String> mine) {return parse(input,matchCase,mine,!mine.isEmpty());}
    public static Query parse(String input,boolean matchCase,Set<String> mine,boolean project) {
        try { return compile(input, matchCase, mine,project); }
        catch (IllegalArgumentException e) { return new Query(new Term("",input,matchCase,mine,project),e.getMessage()); }
    }
    public static boolean looksLikeJson(String msg){
        if(msg==null||msg.length()<4)return false;
        int openObj=msg.indexOf('{'),closeObj=openObj>=0?msg.lastIndexOf('}'):-1;
        if(openObj>=0&&closeObj>openObj+2){
            int colon=msg.indexOf(':',openObj+1);
            int quote=msg.indexOf('"',openObj+1);
            if(colon>openObj&&colon<closeObj&&quote>openObj&&quote<colon)return true;
        }
        String trimmed=msg.trim();
        if(trimmed.startsWith("[")&&trimmed.endsWith("]")&&trimmed.length()>=4){
            int innerObj=trimmed.indexOf('{',1),innerQuote=trimmed.indexOf('"',1);
            if(innerObj>0&&trimmed.indexOf(':',innerObj)>innerObj)return true;
            if(innerQuote>0&&trimmed.indexOf(',',innerQuote)>innerQuote)return true;
        }
        return false;
    }
    static Node and(Node a, Node b) { return (r,t)->a.match(r,t)&&b.match(r,t); }
    static Node or(Node a, Node b) { return (r,t)->a.match(r,t)||b.match(r,t); }
    static final class Term implements Node {
        final String key, value,foldedValue; final boolean neg, exact, sensitive, needsFullLine; final Pattern regex;
        final Set<String> mine;final boolean project; int level = -1; long age = -1;
        Term(String prefix, String value, boolean sensitive, Set<String> mine,boolean project) {this.project=project;
            this.neg=prefix.startsWith("-"); String k=neg?prefix.substring(1):prefix;
            boolean isRegex=k.endsWith("~"); exact=k.endsWith("=");
            key=isRegex||exact?k.substring(0,k.length()-1):k;
            this.value=value;foldedValue=value.toLowerCase(Locale.ROOT); this.sensitive=sensitive; this.mine=mine;
            boolean fullLine = false;
            if (key.isEmpty() || key.equals("line")) {
                for (int i = 0; i < value.length(); i++) {
                    char ch = value.charAt(i);
                    if (ch == ' ' || ch == ':' || ch == '-' || (ch >= '0' && ch <= '9')) { fullLine = true; break; }
                }
            }
            this.needsFullLine = fullLine;
            
            if (key.equals("level")) { level=Record.severity(value); if(!Arrays.asList("verbose","debug","info","warn","error","assert").contains(value.toLowerCase(Locale.ROOT)))throw new IllegalArgumentException("无效日志等级"); }
            if (key.equals("age")) {
                if(!value.matches("\\d+[smhd]"))throw new IllegalArgumentException("时间示例：age:5m");
                long scale=value.endsWith("s")?1000:value.endsWith("m")?60000:value.endsWith("h")?3600000:86400000;
                try { age=Math.multiplyExact(Long.parseLong(value.substring(0,value.length()-1)),scale); }
                catch(Exception e){throw new IllegalArgumentException("时间范围过大");}
            }
            if(key.equals("is") && !Arrays.asList("verbose","debug","info","warn","error","assert","crash","stacktrace","firebase","json").contains(value))
                throw new IllegalArgumentException("无效 is 条件");
            try { regex=isRegex?Pattern.compile(value,sensitive?0:Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE):null; }
            catch(PatternSyntaxException e){throw new IllegalArgumentException("正则表达式格式不正确（位置："+(e.getIndex()+1)+"）");}
        }
        public boolean match(Record r,long now) {
            boolean yes;
            if(key.equals("name")) yes=true;
            else if(key.equals("level")) yes=Record.severity(r.level)>=level;
            else if(key.equals("age")) yes=now-r.time<=age;
            else if(key.equals("is")) {
                int severity=Record.severity(value);
                if(severity>=0)yes=Record.severity(r.level)==severity;
                else if(value.equals("crash"))yes=Record.severity(r.level)==4&&r.tag.equals("AndroidRuntime")&&r.message.startsWith("FATAL EXCEPTION")||Record.severity(r.level)==5&&(r.tag.equals("DEBUG")||r.tag.equals("libc"));
                else if(value.equals("firebase"))yes=FIREBASE.contains(r.tag);
                else if(value.equals("json"))yes=looksLikeJson(r.message);
                else yes=STACK.matcher(r.message).find();
            } else if(key.equals("package")&&!neg&&!exact&&regex==null&&value.equals("mine")&&project){yes=mine.contains(r.app);if(!yes&&Record.severity(r.level)>=4)for(String id:mine)if(r.message.contains(id)){yes=true;break;}}
            else if((key.isEmpty()||key.equals("line"))&&regex==null&&!exact) {
                yes = matchString(r.message) || matchString(r.tag) || matchString(r.app) || matchString(r.process) || matchString(r.level);
                if (!yes && needsFullLine) yes = matchString(r.line());
            } else {
                String s=key.equals("tag")?r.tag:key.equals("package")?r.app:key.equals("process")?r.process:key.equals("subsystem")?r.subsystem:key.equals("category")?r.category:key.equals("platform")?(r.platform.isEmpty()?"Android":r.platform):key.equals("message")?r.message:r.line();
                yes=regex!=null?regex.matcher(s).find():exact?(sensitive?s.equals(value):s.equalsIgnoreCase(value)):matchString(s);
            }
            return neg?!yes:yes;
        }
        private boolean matchString(String s) {
            return sensitive ? s.contains(value) : containsIgnoreCase(s, foldedValue);
        }
        String group(){if(neg||key.isEmpty()||key.equals("name")||key.equals("package")&&value.equals("mine")&&project)return null;if(key.equals("is"))return Record.severity(value)>=0?"level":value.equals("firebase")?"tag":"is";return key;}
    }
    static final class Token { String prefix,value; Token(String p,String v){prefix=p;value=v;} }
    static final class Parser {
        final List<Token> tokens=new ArrayList<>(); int at; final boolean sensitive;final boolean project; final Set<String> mine;
        Parser(String input,boolean sensitive,Set<String> mine,boolean project) {this.project=project;
            this.sensitive=sensitive;this.mine=mine;
            Pattern keyPattern=Pattern.compile("(?:-?(?:tag|package|process|message|line|subsystem|category|platform)[~=]?|level|age|is|name):");
            for(int i=0;i<input.length();) {
                if(Character.isWhitespace(input.charAt(i))){i++;continue;}
                char ch=input.charAt(i);
                if(ch=='('||ch==')'||(ch=='&'||ch=='|')&&(i+1==input.length()||input.charAt(i+1)!=ch)) {tokens.add(new Token("op",String.valueOf(ch)));i++;continue;}
                String prefix="";Matcher key=keyPattern.matcher(input);key.region(i,input.length());if(key.lookingAt()){prefix=key.group();prefix=prefix.substring(0,prefix.length()-1);i=key.end();while(i<input.length()&&Character.isWhitespace(input.charAt(i)))i++;}
                if(i==input.length())throw new IllegalArgumentException("条件缺少值");
                boolean stringKey=prefix.matches("-?(tag|package|process|message|line|subsystem|category|platform)[~=]?");boolean quoted=(input.charAt(i)=='\''||input.charAt(i)=='"')&&(prefix.isEmpty()||stringKey);
                StringBuilder value=new StringBuilder();
                if(quoted){char quote=input.charAt(i++);boolean closed=false;while(i<input.length()){char c=input.charAt(i++);if(c=='\\'&&i<input.length()&&input.charAt(i)==quote){value.append(quote);i++;}else if(c==quote){closed=true;break;}else value.append(c);}if(!closed)throw new IllegalArgumentException("引号未闭合");}
                else {int start=i;while(i<input.length()){char c=input.charAt(i);if(Character.isWhitespace(c)||c=='('||c==')'||(c=='&'||c=='|')&&(i+1==input.length()||input.charAt(i+1)!=c)||prefix.isEmpty()&&c==':'&&i!=start)break;i++;
                    if(c=='\\'&&i<input.length()){char next=input.charAt(i++);if(" :'\"\\".indexOf(next)<0)value.append('\\');value.append(next);}
                    else {value.append(c);if((c=='&'||c=='|')&&i<input.length()&&input.charAt(i)==c){value.append(c);i++;}}}
                    if(value.length()==0)throw new IllegalArgumentException("条件缺少值");
                    if(prefix.equals("name")){String name=value.toString();if(name.length()>=2&&((name.charAt(0)=='"'&&name.endsWith("\""))||(name.charAt(0)=='\''&&name.endsWith("'"))))value=new StringBuilder(name.substring(1,name.length()-1));}
                }
                tokens.add(new Token(prefix,value.toString()));
            }
        }
        Token peek(){return at<tokens.size()?tokens.get(at):null;}
        boolean take(String s){Token p=peek();if(p!=null&&p.prefix.equals("op")&&p.value.equals(s)){at++;return true;}return false;}
        Node top(){Map<String,Node> groups=new LinkedHashMap<>();int unique=0;while(peek()!=null){Node n=orExpr();String key=n instanceof Term?((Term)n).group():null;if(key==null)key="#"+unique++;groups.put(key,groups.containsKey(key)?or(groups.get(key),n):n);}Node n=(r,t)->true;for(Node g:groups.values())n=and(n,g);return n;}
        Node orExpr(){Node n=andExpr();while(take("|"))n=or(n,andExpr());return n;}
        Node andExpr(){Node n=atom();while(take("&"))n=and(n,atom());return n;}
        Node atom(){if(take("(")){Node n=orExpr();if(!take(")"))throw new IllegalArgumentException("括号未闭合或缺少运算符");return (r,t)->n.match(r,t);}Token t=peek();if(t==null||t.prefix.equals("op"))throw new IllegalArgumentException("运算符缺少条件");at++;return new Term(t.prefix,t.value,sensitive,mine,project);}
    }
}
