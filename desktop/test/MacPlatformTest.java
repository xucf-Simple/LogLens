package com.loglens.desktop;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
/** Host-independent platform routing, no native Mac execution is claimed. */
public final class MacPlatformTest {
    static int checks;
    static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    public static void main(String[] args)throws Exception{
        Path out=Paths.get(args[0]).toAbsolutePath();Files.createDirectories(out);
        String originalOS=System.getProperty("os.name"),originalVersion=System.getProperty("os.version"),originalHome=System.getProperty("loglens.home");
        check(Platform.defaultDataRoot("Mac OS X","/Users/test").equals(Paths.get("/Users/test","Library","Application Support","LogLens")),"Mac writable data outside application");
        check(Platform.defaultDataRoot("Darwin","/Users/test").equals(Paths.get("/Users/test","Library","Application Support","LogLens")),"Darwin is not Windows");
        check(Platform.defaultDataRoot("Windows 11","test").equals(Paths.get("test","AppData","Local","LogLensData")),"Windows default uses user-profile path without hardcoded D drive");
        check(Platform.defaultDataRoot("Windows 11","test","C:\\Users\\test\\AppData\\Local").equals(Paths.get("C:\\Users\\test\\AppData\\Local","LogLensData")),"Windows default uses LOCALAPPDATA without colliding with legacy folder");
        check(Platform.defaultDataRoot("Linux","/home/test").equals(Paths.get("/home/test",".local","share","LogLens")),"other host user data");
        Path home=Files.createTempDirectory(out,"mac tools ");
        for(String file:new String[]{"adb/adb","ios/ios","ios/legacy/ios","media/ffmpeg","adb/adb.exe","ios/ios.exe","media/ffmpeg.exe"}){Path p=home.resolve(file);Files.createDirectories(p.getParent());Files.write(p,new byte[]{1});}
        try{
            System.setProperty("loglens.home",home.toString());System.setProperty("os.name","Mac OS X");System.setProperty("os.version","14.7.1");
            check(!Platform.windows(),"Mac detected");check(Adb.bundled().equals(home.resolve("adb/adb").toString()),"bundled Mac adb");
            check(new IosBridge().path.equals(home.resolve(Platform.macMajor()<26?"ios/legacy/ios":"ios/ios").toString()),"bundled Mac iOS");check(VideoCompatibility.encoder().equals(home.resolve("media/ffmpeg")),"bundled Mac encoder");
            check(Platform.macMajor()==14&&new IosBridge().legacyService(),"older Mac uses traditional iOS service directly");
            System.setProperty("os.version","26.0");check(Platform.macMajor()==26&&!new IosBridge().legacyService(),"newer Mac uses latest iOS component");check(new IosBridge().path.equals(home.resolve("ios/ios").toString()),"newer Mac component path");
            System.setProperty("os.name","Darwin");check(!Platform.windows(),"Darwin does not match win substring");
            System.setProperty("os.name","Windows 11");check(Platform.windows(),"Windows detected");
            check(Adb.bundled().equals(home.resolve("adb/adb.exe").toString()),"Windows adb retained");check(new IosBridge().path.equals(home.resolve("ios/ios.exe").toString()),"Windows iOS retained");check(VideoCompatibility.encoder().equals(home.resolve("media/ffmpeg.exe")),"Windows encoder retained");
        }finally{System.setProperty("os.name",originalOS);System.setProperty("os.version",originalVersion);if(originalHome==null)System.clearProperty("loglens.home");else System.setProperty("loglens.home",originalHome);}
        TranslationSettings.SessionOnlyCodec codec=new TranslationSettings.SessionOnlyCodec();
        try{codec.protect("fixture-secret-never-transmit");throw new AssertionError("Mac must not pretend to encrypt");}catch(java.io.IOException expected){check(expected.getMessage().contains("本次"),"explicit credential persistence limitation");}
        Path settings=out.resolve("session-only-settings.json");TranslationSettings store=new TranslationSettings(settings,codec);
        store.save("fixture-secret-never-transmit","",7890,false);String saved=new String(Files.readAllBytes(settings),StandardCharsets.UTF_8);
        check(!saved.contains("fixture-secret-never-transmit"),"session API key never written to settings");check(!store.load().remember&&store.load().encoded.isEmpty(),"non-sensitive settings restore without key");
        Map<String,Object> result=new LinkedHashMap<>();result.put("result","PASS");result.put("assertions",checks);result.put("macNativeExecution",false);result.put("fixtureOnly",true);
        Files.write(out.resolve("validation.json"),com.loglens.core.Json.write(result).getBytes(StandardCharsets.UTF_8));
        System.out.println("PASS Mac platform routing: "+checks+" assertions; host-independent fixtures, Windows paths retained, session credentials not persisted");System.exit(0);
    }
}
