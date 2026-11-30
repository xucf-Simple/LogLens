// Console capture fixture: exercises the real hidden bridge and graceful Ctrl+C.
using System;using System.IO;using System.Threading;
class FakeRecorder {
 static int Main(string[] args){string root=Path.GetDirectoryName(typeof(FakeRecorder).Assembly.Location),serial="",file="";foreach(string arg in args){if(arg.StartsWith("--serial="))serial=arg.Substring(9);if(arg.StartsWith("--record="))file=arg.Substring(9);}string log=Path.Combine(root,"portable-recording.log");File.AppendAllText(log,String.Join("\t",args)+"\n");
  if(serial=="portable-failure"){File.Copy(Path.Combine(root,"fake-recording.mp4"),file,true);Console.Error.WriteLine("ERROR: fixture encoder initialization failed");return 2;}
  var stopped=new ManualResetEvent(false);Console.CancelKeyPress+=(s,e)=>{e.Cancel=true;stopped.Set();};File.Copy(Path.Combine(root,"fake-recording.mp4"),file,true);Console.WriteLine("INFO: Recording started to mkv file: "+file);Console.Out.Flush();
  if(serial=="portable-stop"){if(!stopped.WaitOne(10000)){Console.Error.WriteLine("ERROR: fixture never received graceful stop");return 2;}File.AppendAllText(log,"GRACEFUL_STOP\t"+serial+"\n");}else Thread.Sleep(500);return 0;
 }
}
