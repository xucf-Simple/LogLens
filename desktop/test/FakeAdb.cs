// Deterministic process fixture. Never connects to a device or real ADB server.
using System;using System.IO;using System.Threading;using System.Text;
class FakeAdb {
 static int Main(string[] args){Console.OutputEncoding=new UTF8Encoding(false);string command=String.Join(" ",args);string marker=Path.Combine(Path.GetDirectoryName(typeof(FakeAdb).Assembly.Location),"fake-clear.marker");
  if(command.Contains("screencap")){byte[] image=File.ReadAllBytes(Path.Combine(Path.GetDirectoryName(typeof(FakeAdb).Assembly.Location),"fake-screen.png"));Console.OpenStandardOutput().Write(image,0,image.Length);return 0;}
  if(command.Contains(" date ")){Console.WriteLine("1710000000.000000000");return 0;}
  if(command.Contains("getprop")){Console.WriteLine(command.Contains("sdk")?"35":command.Contains("manufacturer")?"Fixture":"15");return 0;}
  if(command.Contains(" ps ")){Console.WriteLine("PID NAME\n321 com.example.fixture\n322 com.example.fixture:worker");return 0;}
  if(command.Contains("list packages")){Console.WriteLine("package:com.example.fixture");return 0;}
  if(command.Contains("logcat -c")){if(command.Contains("-s clear-failure ")){Console.WriteLine("fixture clear denied");return 1;}File.WriteAllText(marker,"cleared");return 0;}
  if(command.Contains("logcat")){int start=File.Exists(marker)?100:0;while(true){int n=start++;for(int repeat=0;repeat<2;repeat++){Console.WriteLine("[ "+(1710000000+n)+".123 321: 322 I/Fixture ]");Console.WriteLine("synthetic message "+n+"\n");}Console.Out.Flush();Thread.Sleep(90);}}
  return 1;
 }
}
