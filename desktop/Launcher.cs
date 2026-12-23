using System;using System.IO;using System.Diagnostics;using System.Net.Sockets;using System.Text;using System.Threading;using System.Windows.Forms;
class Launcher {
 [STAThread] static int Main(string[] args){string home=Path.GetDirectoryName(System.Reflection.Assembly.GetExecutingAssembly().Location);bool qa=args.Length==2&&args[0]=="--qa";if(qa)return Run(home,args,true);bool created;using(var mutex=new Mutex(true,"Local\\LogLensDesktop",out created)){if(!created){if(ForwardToRunning(args))return 0;MessageBox.Show("日志镜已经打开。","日志镜 · LogLens");return 0;}return Run(home,args,false);}}
 static bool ForwardToRunning(string[] args){
  string local=Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
  string ipcPath=Path.Combine(local,"LogLensData",".loglens-ipc");
  for(int attempt=0;attempt<4;attempt++){
   try{
    if(File.Exists(ipcPath)){
     string[] lines=File.ReadAllLines(ipcPath,Encoding.UTF8);
     if(lines.Length>=2){
      int port;
      if(int.TryParse(lines[0].Trim(),out port)&&port>0&&port<=65535){
       string token=lines[1].Trim();
       if(token.Length>0){
        using(var client=new TcpClient()){
         var ar=client.BeginConnect("127.0.0.1",port,null,null);
         if(ar.AsyncWaitHandle.WaitOne(1200,false)){
          client.EndConnect(ar);
          client.SendTimeout=1500;client.ReceiveTimeout=1500;
          using(var stream=client.GetStream())
          using(var writer=new StreamWriter(stream,new UTF8Encoding(false)))
          using(var reader=new StreamReader(stream,Encoding.UTF8)){
           bool sentAny=false;
           if(args!=null){
            for(int i=0;i<args.Length;i++){
             string a=args[i];
             if(string.IsNullOrWhiteSpace(a))continue;
             writer.Write(token+"\t"+a.Replace("\r"," ").Replace("\n"," ")+"\n");
             sentAny=true;
            }
           }
           if(!sentAny)writer.Write(token+"\t__ACTIVATE__\n");
           writer.Write("\n");
           writer.Flush();
           string reply=reader.ReadLine();
           if(reply=="OK")return true;
          }
         }
        }
       }
      }
     }
    }
   }catch{}
   Thread.Sleep(250);
  }
  return false;
 }
 static string QuoteArg(string arg){
  if(string.IsNullOrEmpty(arg))return "\"\"";
  var sb=new StringBuilder();sb.Append('"');
  int slashes=0;
  for(int i=0;i<arg.Length;i++){
   char c=arg[i];
   if(c=='\\'){slashes++;continue;}
   if(c=='"'){sb.Append('\\',slashes*2+1);sb.Append('"');slashes=0;continue;}
   if(slashes>0){sb.Append('\\',slashes);slashes=0;}
   sb.Append(c);
  }
  if(slashes>0)sb.Append('\\',slashes*2);
  sb.Append('"');
  return sb.ToString();
 }
 static int Run(string home,string[] args,bool qa){try{string java=Path.Combine(home,"runtime","bin",qa?"java.exe":"javaw.exe");string baseArgs="--enable-native-access=ALL-UNNAMED -Dsun.java2d.d3d=false -Xms64m -Xmx1024m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=20 -XX:G1PeriodicGCInterval=30000 -XX:+G1PeriodicGCInvokesConcurrent -XX:+UseStringDeduplication "+"\"-Dloglens.home="+home+"\" -jar \""+Path.Combine(home,"app","loglens.jar")+"\"";if(qa)baseArgs+=" --qa \""+Path.GetFullPath(args[1])+"\"";else if(args!=null&&args.Length>0){for(int i=0;i<args.Length;i++)if(!string.IsNullOrWhiteSpace(args[i]))baseArgs+=" "+QuoteArg(args[i]);}var info=new ProcessStartInfo(java,baseArgs);info.UseShellExecute=false;info.CreateNoWindow=true;WorkingDirectory(info,home);using(var p=Process.Start(info)){p.WaitForExit();return p.ExitCode;}}catch(Exception e){if(qa)Console.Error.WriteLine(e);else MessageBox.Show("启动失败："+e.Message,"日志镜 · LogLens");return 1;}}
 static void WorkingDirectory(ProcessStartInfo info,string home){info.WorkingDirectory=home;}
}
