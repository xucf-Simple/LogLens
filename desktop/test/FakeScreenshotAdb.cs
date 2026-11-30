// Controlled screenshot bytes/latency only. No ADB service or physical device access.
using System;using System.IO;using System.Threading;
class FakeScreenshotAdb {
 static int Main(string[] args){string root=Path.GetDirectoryName(typeof(FakeScreenshotAdb).Assembly.Location),serial=args.Length>1?args[1]:"none";using(var log=new StreamWriter(new FileStream(Path.Combine(root,"screenshot-commands.log"),FileMode.Append,FileAccess.Write,FileShare.ReadWrite)))log.WriteLine(String.Join("\t",args));
  if(args.Length!=5||args[0]!="-s"||args[2]!="exec-out"||args[3]!="screencap"||args[4]!="-p"){Console.Error.WriteLine("Unexpected fixture command");return 1;}
  Thread.Sleep(serial=="slow"?650:250);if(serial=="fail"){Console.Error.WriteLine("fixture device offline");return 1;}
  using(Stream output=Console.OpenStandardOutput()){byte[] data=serial=="bad"?new byte[]{1,2,3}:File.ReadAllBytes(Path.Combine(root,"screenshot-fixture.png"));output.Write(data,0,data.Length);}return 0;
 }
}
