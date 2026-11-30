package com.loglens.desktop;

/** JSONC comments only; strings, exact numbers and duplicate fields remain unchanged. */
final class JsonComments {
    static final class Result {
        final String text;final int comments;
        Result(String text,int comments){this.text=text;this.comments=comments;}
    }
    static Result clean(String source){
        Result stripped=strip(source);
        if(stripped.comments==0)return stripped;
        String formatted=JsonStructure.format(stripped.text,true);
        if(formatted.length()>JsonStructure.MAX_TEXT)throw new JsonStructure.Invalid("清理并格式化的结果超过 8 MiB，请拆分文档",0);
        return new Result(formatted,stripped.comments);
    }
    /** Offset-preserving JSONC view for editors and request validation. */
    static Result strip(String source){
        if(source.length()>JsonStructure.MAX_TEXT)throw new JsonStructure.Invalid("清除注释最多支持 8 MiB 文本",0);
        StringBuilder stripped=new StringBuilder(source);boolean quoted=false,escaped=false;int comments=0;
        for(int i=0;i<source.length();i++){
            if((i&8191)==0&&Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            char c=source.charAt(i);
            if(quoted){if(c=='"'&&!escaped)quoted=false;escaped=c=='\\'&&!escaped;continue;}
            if(c=='"'){quoted=true;escaped=false;continue;}
            if(c!='/'||i+1>=source.length())continue;
            char next=source.charAt(i+1);if(next!='/'&&next!='*')continue;
            comments++;int start=i;i+=2;
            if(next=='/'){
                while(i<source.length()&&source.charAt(i)!='\r'&&source.charAt(i)!='\n')i++;
                blank(stripped,start,i);i--;
            }else{
                while(i+1<source.length()&&!(source.charAt(i)=='*'&&source.charAt(i+1)=='/'))i++;
                if(i+1>=source.length())throw new JsonStructure.Invalid("多行注释未闭合，缺少 */",start);
                blank(stripped,start,i+2);i++;
            }
        }
        if(comments==0)return new Result(source,0);
        // Whitespace preserves token boundaries and original error locations; 1/*x*/2
        // must remain invalid instead of silently becoming the different number 12.
        return new Result(stripped.toString(),comments);
    }
    static void blank(StringBuilder text,int from,int to){for(int i=from;i<to;i++)if(text.charAt(i)!='\r'&&text.charAt(i)!='\n')text.setCharAt(i,' ');}
}
