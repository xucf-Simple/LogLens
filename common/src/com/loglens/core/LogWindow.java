package com.loglens.core;
import java.util.*;
/** A display-only tail; whole records (including multiline stack traces) stay intact. */
public final class LogWindow {
 private LogWindow(){}
 public static boolean supported(int limit){return limit==0||limit==100||limit==200||limit==500;}
 public static List<Record> select(List<Record> matched,int limit){if(!supported(limit))throw new IllegalArgumentException("显示范围无效");return limit==0?matched:new ArrayList<>(matched.subList(Math.max(0,matched.size()-limit),matched.size()));}
}
