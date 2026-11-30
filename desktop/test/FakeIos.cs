using System;using System.Text;using System.Threading;
class FakeIos {
 static int Main(string[] args){Console.OutputEncoding=new UTF8Encoding(false);string command=args.Length>0?args[0]:"";string udid="";foreach(string arg in args)if(arg.StartsWith("--udid="))udid=arg.Substring(7);
  if(command=="date"){Console.WriteLine("{\"TimeIntervalSince1970\":"+((DateTime.UtcNow.Ticks-new DateTime(1970,1,1,0,0,0,DateTimeKind.Utc).Ticks)/TimeSpan.TicksPerMillisecond/1000.0).ToString(System.Globalization.CultureInfo.InvariantCulture)+"}");return 0;}
  if(command=="list"){Console.WriteLine("{\"deviceList\":[\"fixture-ios\",\"fixture-legacy\"]}");return 0;}
  if(command=="info"){if(udid=="untrusted"){Console.WriteLine("{\"level\":\"ERROR\",\"msg\":\"PairingDialogResponsePending\"}");return 1;}Console.WriteLine("{\"DeviceName\":\"Fixture iPhone\",\"ProductVersion\":\""+(udid=="fixture-legacy"?"15.8.7":"26.0")+"\"}");return 0;}
  if(command=="ostrace"&&udid=="fixture-legacy"){Console.WriteLine("{\"level\":\"ERROR\",\"msg\":\"os_trace connection failed\",\"error\":\"InvalidService\"}");return 1;}
  if(command=="ostrace"){for(int i=0;i<3;i++){Console.WriteLine("{\"pid\":1234,\"threadId\":5678,\"timestamp\":\"2026-10-15T14:23:45.123456789+08:00\",\"level\":1,\"levelName\":\"Info\",\"imageName\":\"MyApp\",\"filename\":\"/private/MyApp.app/MyApp\",\"label\":{\"subsystem\":\"com.example.demo\",\"category\":\"Analytics\"},\"message\":\"event=demo_"+i+" 中文日志\\nfield=<private>\"}");Thread.Sleep(50);}while(true)Thread.Sleep(1000);}
  if(command=="syslog"){Console.WriteLine("{\"msg\":\"Oct 15 14:23:45 iPhone MyApp[1234] <Notice>: event=legacy 中文\"}");while(true)Thread.Sleep(1000);}return 1;
 }
}
