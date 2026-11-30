// Explicit Deep Link command fixture; no ADB server or real phone is contacted.
using System;using System.IO;using System.Text;using System.Threading;
class FakeDeepLinkAdb {
 static int Main(string[] args){Console.OutputEncoding=new UTF8Encoding(false);string cmd=String.Join(" ",args);File.AppendAllText(Path.Combine(Path.GetDirectoryName(typeof(FakeDeepLinkAdb).Assembly.Location),"deeplink-commands.txt"),String.Join("\t",args)+"\n",Encoding.UTF8);
  if(!cmd.Contains("shell am start -W -a android.intent.action.VIEW -d")){Console.WriteLine("unexpected fixture command");return 1;}
  if(cmd.Contains("unhandled-fixture")){Console.WriteLine("Error: Activity not started, unable to resolve Intent");return 0;}
  if(cmd.Contains("timeout-fixture")){Console.WriteLine("Status: timeout");return 0;}
  if(cmd.Contains("slow-fixture"))Thread.Sleep(350);
  Console.WriteLine("Starting: Intent { act=android.intent.action.VIEW }\nStatus: ok\nActivity: com.example.fixture/.MainActivity\nTotalTime: 123\nComplete");return 0;
 }
}
