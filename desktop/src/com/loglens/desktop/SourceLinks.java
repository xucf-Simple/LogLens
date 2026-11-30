package com.loglens.desktop;

import java.util.regex.*;
import java.nio.file.*;

/** File/line/optional-column references; never infer Android IDs from Mini Program IDs. */
final class SourceLinks {
    static final String EXT="(?:java|kt|cpp|c|h|js|jsx|ts|tsx)";
    static final String REFERENCE="(?:[A-Za-z]:[/\\\\])?(?:[\\p{L}\\p{N}_$.-]+[/\\\\])*[\\p{L}\\p{N}_$.-]+\\."+EXT+":\\d+(?::\\d+)?";
    static final Pattern SOURCE=Pattern.compile("^(.+\\."+EXT+"):(\\d+)(?::(\\d+))?$");
    final String file;final int line,column;
    SourceLinks(String file,int line,int column){this.file=file;this.line=line;this.column=column;}
    static SourceLinks parse(String value){Matcher match=SOURCE.matcher(value);if(!match.matches())throw new IllegalArgumentException("源码位置格式不正确");int line=Integer.parseInt(match.group(2)),column=match.group(3)==null?1:Integer.parseInt(match.group(3));if(line<1||column<1)throw new IllegalArgumentException("源码行号或列号无效");return new SourceLinks(match.group(1).replace('\\','/'),line,column);}
    Path resolve(Desktop desktop){Path exact=desktop.sourceIndex.get(file);if(exact!=null&&Files.isRegularFile(exact))return exact;int slash=file.lastIndexOf('/');Path basename=desktop.sourceIndex.get(slash<0?file:file.substring(slash+1));return basename!=null&&Files.isRegularFile(basename)?basename:null;}
}
