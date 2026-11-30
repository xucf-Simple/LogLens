using System;using System.IO;using System.Threading;
class FakeInstallerAdb {
 static int Main(string[] args){string folder=Path.GetDirectoryName(System.Reflection.Assembly.GetExecutingAssembly().Location);string stop=Path.Combine(folder,"stop");if(args.Length==1&&args[0]=="kill-server"){File.WriteAllText(stop,"stop");return 0;}File.WriteAllText(Path.Combine(folder,"ready"),"ready");while(!File.Exists(stop))Thread.Sleep(25);return 0;}
}
