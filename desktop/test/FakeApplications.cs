// Application management fixture: records argv, never talks to ADB or an iPhone.
using System;using System.IO;using System.Text;
class FakeApplications {
 static int Main(string[] args){Console.OutputEncoding=new UTF8Encoding(false);string cmd=String.Join(" ",args);string trace=Path.Combine(Path.GetDirectoryName(typeof(FakeApplications).Assembly.Location),"application-commands.txt");File.AppendAllText(trace,String.Join("\t",args)+"\n",Encoding.UTF8);
  if(args.Length>0&&args[0]=="apps"){Console.WriteLine("[{\"CFBundleIdentifier\":\"com.example.fixture\",\"CFBundleName\":\"Fixture App\",\"CFBundleShortVersionString\":\"2.4\",\"CFBundleVersion\":\"24\",\"CFBundleExecutable\":\"Fixture\"}]");return 0;}
  if(args.Length>0&&args[0]=="ps"){if(cmd.Contains("blocked")){Console.WriteLine("{\"level\":\"ERROR\",\"msg\":\"developer service unavailable\"}");return 1;}Console.WriteLine("[]");return 0;}
  if(cmd.Contains("list packages")){Console.WriteLine("package:com.example.fixture versionCode:24\npackage:com.example.other versionCode:7");return 0;}
  if(cmd.Contains("activity activities")){
    if(cmd.Contains("fixture-window"))Console.WriteLine("mResumedActivity: null");
    else Console.WriteLine("* Hist #0: ActivityRecord{dead u0 com.example.old/.OldActivity t9}\n  topResumedActivity=ActivityRecord{123 u0 com.example.fixture/.CurrentActivity t5}");
    return 0;
  }
  if(cmd.Contains("window windows")){Console.WriteLine("mCurrentFocus=Window{123 u0 com.example.window/com.example.window.Screen}");return 0;}
  if(cmd.Contains("dumpsys package")){Console.WriteLine("  versionCode=24 minSdk=26\n  versionName=2.4");return 0;}
  if(cmd.Contains("pm path")){Console.WriteLine("package:/data/app/fixture/base.apk");return 0;}
  if(cmd.Contains("resolve-activity")){Console.WriteLine("com.example.fixture/.MainActivity");return 0;}
  if(cmd.Contains("install -r")&&cmd.Contains("rejected")){Console.WriteLine("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]");return 0;}
  if(cmd.Contains("pm clear")&&cmd.Contains("denied")){Console.WriteLine("Exception occurred while executing clear:\njava.lang.SecurityException: PID 14218 does not have permission android.permission.CLEAR_APP_USER_DATA to clear data of package com.example.fixture");return 1;}
  if(cmd.Contains("install -r")||cmd.StartsWith("install --path=")||cmd.Contains("uninstall")||cmd.Contains("pm clear")){Console.WriteLine("Success");return 0;}
  if(cmd.Contains("am start")||cmd.Contains("force-stop")||cmd.Contains("launch")||cmd.Contains("kill")){Console.WriteLine("OK");return 0;}
  Console.WriteLine("unexpected fixture command: "+cmd);return 1;
 }
}
