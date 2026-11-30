// Hidden console owner for one recording process. STOP/parent EOF sends Ctrl+C,
// allowing the recorder to finish its container before LogLens reads the file.
using System;using System.Diagnostics;using System.IO;using System.Runtime.InteropServices;using System.Text;using System.Threading;
class RecordingBridge {
 [DllImport("kernel32.dll",SetLastError=true)]static extern bool AttachConsole(uint pid);
 [DllImport("kernel32.dll")]static extern bool FreeConsole();
 [DllImport("kernel32.dll",SetLastError=true)]static extern bool GenerateConsoleCtrlEvent(uint kind,uint group);
 [DllImport("kernel32.dll")]static extern bool SetConsoleCtrlHandler(IntPtr handler,bool add);
 static readonly object outputLock=new object();static void Print(string text){lock(outputLock){Console.Out.WriteLine(text);Console.Out.Flush();}}
 static string Quote(string value){var b=new StringBuilder("\"");int slashes=0;foreach(char c in value){if(c=='\\'){slashes++;continue;}if(c=='\"'){b.Append('\\',slashes*2+1);b.Append(c);}else{b.Append('\\',slashes);b.Append(c);}slashes=0;}b.Append('\\',slashes*2);return b.Append('"').ToString();}
 static void Stop(Process child){
  if(child.HasExited)return;FreeConsole();if(!AttachConsole((uint)child.Id))throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error(),"无法连接录屏进程控制台");
  try{SetConsoleCtrlHandler(IntPtr.Zero,true);if(!GenerateConsoleCtrlEvent(0,0))throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error(),"无法发送录屏停止指令");}finally{FreeConsole();}
 }
 [STAThread]static int Main(string[] args){
  Console.SetOut(new StreamWriter(Console.OpenStandardOutput(),new UTF8Encoding(false)){AutoFlush=true});Console.SetIn(new StreamReader(Console.OpenStandardInput(),Encoding.UTF8));if(args.Length<2){Print("ERROR: 录屏桥接参数不完整");return 2;}Process child=null;int failed=0;
  try{
   var info=new ProcessStartInfo(args[0]);var joined=new StringBuilder();for(int i=1;i<args.Length;i++){if(i>1)joined.Append(' ');joined.Append(Quote(args[i]));}info.Arguments=joined.ToString();info.WorkingDirectory=Path.GetDirectoryName(Path.GetFullPath(args[0]));info.UseShellExecute=false;info.CreateNoWindow=false;info.WindowStyle=ProcessWindowStyle.Hidden;info.RedirectStandardOutput=true;info.RedirectStandardError=true;info.StandardOutputEncoding=Encoding.UTF8;info.StandardErrorEncoding=Encoding.UTF8;
   child=new Process();child.StartInfo=info;child.OutputDataReceived+=(s,e)=>{if(e.Data!=null)Print(e.Data);};child.ErrorDataReceived+=(s,e)=>{if(e.Data!=null)Print(e.Data);};child.Start();child.BeginOutputReadLine();child.BeginErrorReadLine();
   Process recording=child;var reader=new Thread(()=>{try{Console.In.ReadLine();if(!recording.HasExited){Stop(recording);if(!recording.WaitForExit(10000)){Print("ERROR: 录屏进程未响应停止指令");Interlocked.Exchange(ref failed,1);recording.Kill();}}}catch(Exception e){Print("ERROR: "+e.Message);Interlocked.Exchange(ref failed,1);try{if(!recording.HasExited)recording.Kill();}catch{}}});reader.IsBackground=true;reader.Start();
   child.WaitForExit();return failed!=0?2:child.ExitCode;
  }catch(Exception e){Print("ERROR: "+e.Message);return 2;}
  finally{try{if(child!=null&&!child.HasExited)child.Kill();}catch{}}
 }
}
