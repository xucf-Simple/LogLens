package com.loglens.desktop;

import java.util.*;

/** An installed application identity, never inferred from a log subsystem. */
final class AppInfo {
    final String id,name,version,build,executable;
    AppInfo(String id,String name,String version,String build,String executable){
        if(!validId(id))throw new IllegalArgumentException("应用标识无效："+id);
        this.id=id;this.name=name==null||name.isEmpty()?id:name;this.version=Objects.toString(version,"");this.build=Objects.toString(build,"");this.executable=Objects.toString(executable,"");
    }
    static boolean validId(String id){return id!=null&&id.length()<256&&id.matches("[A-Za-z0-9_][A-Za-z0-9_.-]*");}
    String versionText(){return version.isEmpty()?(build.isEmpty()?"版本未知":"构建 "+build):version+(build.isEmpty()?"":" ("+build+")");}
    Map<String,Object> data(){return WorkspaceState.map("id",id,"name",name,"version",version,"build",build,"executable",executable);}
    static AppInfo from(Map<?,?> data){return new AppInfo(IosBridge.string(data,"id"),IosBridge.string(data,"name"),IosBridge.string(data,"version"),IosBridge.string(data,"build"),IosBridge.string(data,"executable"));}
    public String toString(){return name+(name.equals(id)?"":" · "+id)+" · "+versionText();}
}
