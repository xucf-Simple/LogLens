// Owned delayed logcat-clear process fixture. Never contacts a phone or ADB server.
using System;using System.IO;using System.Text;using System.Threading;using System.Globalization;
class DelayedClearFixture {
 static long Now(){return (DateTime.UtcNow.Ticks-new DateTime(1970,1,1,0,0,0,DateTimeKind.Utc).Ticks)/TimeSpan.TicksPerMillisecond;}
 static string Stamp(long time){return (time/1000).ToString()+"."+(time%1000).ToString("000");}
 static void Row(long time,string text){Console.WriteLine("[ "+Stamp(time)+" 321: 322 I/ClearFixture ]\n"+text+"\n");Console.Out.Flush();}
 static int Main(string[] args){Console.OutputEncoding=new UTF8Encoding(false);string command=String.Join(" ",args);string target=args.Length>1?args[1]:"missing";string prefix=Path.Combine(Path.GetDirectoryName(typeof(DelayedClearFixture).Assembly.Location),target);
  if(command.Contains("getprop")){Console.WriteLine(command.Contains("sdk")?"35":command.Contains("manufacturer")?"Fixture":"15");return 0;}
  if(command.Contains(" ps ")){Console.WriteLine("PID NAME\n321 com.example.fixture");return 0;}
  if(command.Contains("list packages")){Console.WriteLine("package:com.example.fixture");return 0;}
  if(command.Contains(" date ")){Console.WriteLine(Stamp(Now()));return 0;}
  if(command.Contains("logcat -c")){File.AppendAllText(prefix+".calls","clear\n");File.WriteAllText(prefix+".started","started");long until=Now()+8000;while(!File.Exists(prefix+".release")&&Now()<until)Thread.Sleep(20);if(!File.Exists(prefix+".release")){Console.WriteLine("fixture clear release timed out");return 1;}if(target.EndsWith("failure")){Console.WriteLine("fixture clear denied");return 1;}return 0;}
  if(command.Contains("logcat")){Row(Now()-60000,"old device backlog");int n=0;while(true){Row(Now(),"fresh live "+n++);Thread.Sleep(75);}}
  return 1;
 }
}
