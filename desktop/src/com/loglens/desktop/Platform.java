package com.loglens.desktop;
import java.nio.file.*;
import java.util.Locale;
/** Host-specific executable and writable data locations. */
final class Platform {
    static boolean windows(){return System.getProperty("os.name","").toLowerCase(Locale.ROOT).startsWith("windows");}
    static int macMajor(){try{return Integer.parseInt(System.getProperty("os.version","0").split("\\.")[0]);}catch(NumberFormatException e){return 0;}}
    static Path defaultDataRoot(){return defaultDataRoot(System.getProperty("os.name",""),System.getProperty("user.home"),System.getenv("LOCALAPPDATA"));}
    static Path defaultDataRoot(String os,String home){return defaultDataRoot(os,home,null);}
    static Path defaultDataRoot(String os,String home,String localAppData){
        if(os.toLowerCase(Locale.ROOT).startsWith("windows")){
            if(localAppData!=null&&!localAppData.trim().isEmpty())return Paths.get(localAppData,"LogLensData");
            return Paths.get(home,"AppData","Local","LogLensData");
        }
        if(os.toLowerCase(Locale.ROOT).contains("mac")||os.equalsIgnoreCase("Darwin"))return Paths.get(home,"Library","Application Support","LogLens");
        return Paths.get(home,".local","share","LogLens");
    }
}
