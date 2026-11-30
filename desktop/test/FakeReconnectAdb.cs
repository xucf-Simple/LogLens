// Own file-fed transport: timestamp-aware replay, no real device or ADB server.
using System;using System.IO;using System.Text;using System.Threading;using System.Globalization;
class FakeReconnectAdb {
 static string Root=Path.GetDirectoryName(typeof(FakeReconnectAdb).Assembly.Location);
 static void Log(string value){for(int i=0;i<30;i++)try{File.AppendAllText(Path.Combine(Root,"reconnect-fixture-commands.txt"),value+"\n",new UTF8Encoding(false));return;}catch(IOException){Thread.Sleep(10);}}
 // A reader must not lock out the test's append writer on Windows. Only consume
 // newline-complete snapshots so concurrent appends cannot expose partial records.
 static string[] Feed(string path){using(var stream=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.ReadWrite))using(var reader=new StreamReader(stream,Encoding.UTF8)){string value=reader.ReadToEnd();int end=value.LastIndexOf('\n');return end<0?new string[0]:value.Substring(0,end).Split('\n');}}
 static int Main(string[] args){Console.OutputEncoding=new UTF8Encoding(false);string command=String.Join(" ",args);Log(command);string serial="phoneA";int si=Array.IndexOf(args,"-s");if(si>=0)serial=args[si+1];
  if(command.Contains("getprop")){Console.WriteLine(command.Contains("sdk")?"35":command.Contains("manufacturer")?"Fixture":"15");return 0;}
  if(command.Contains(" ps ")){Console.WriteLine("PID NAME\n777 com.example.reconnect");return 0;}
  if(command.Contains("list packages")){Console.WriteLine("package:com.example.reconnect");return 0;}
  if(command.Contains(" date ")){Console.WriteLine(File.ReadAllText(Path.Combine(Root,"reconnect-fixture-clock.txt")).Trim());return 0;}
  if(command.Contains("logcat -c"))return 1;
  if(command.Contains("logcat")){long floor=long.MinValue;int ti=Array.IndexOf(args,"-T");if(ti>=0)floor=(long)(decimal.Parse(args[ti+1],CultureInfo.InvariantCulture)*1000);int seen=0;string feed=Path.Combine(Root,"reconnect-fixture-"+serial+".txt");Console.WriteLine("--------- beginning of main");Console.Out.Flush();while(true){string[] lines;try{lines=Feed(feed);}catch(IOException){Thread.Sleep(20);continue;}for(;seen<lines.Length;seen++){int tab=lines[seen].IndexOf('\t');if(tab<0)continue;long time=long.Parse(lines[seen].Substring(0,tab),CultureInfo.InvariantCulture);if(time<floor)continue;Console.WriteLine("[ "+(time/1000)+"."+(time%1000).ToString("D3")+" 777: 778 D/Stable ]");Console.WriteLine(lines[seen].Substring(tab+1)+"\n");}Console.Out.Flush();Thread.Sleep(25);}}
  return 1;
 }
}
