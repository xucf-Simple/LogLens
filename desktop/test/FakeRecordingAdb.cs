// Screen recording process fixture. Never connects to ADB or a physical device.
using System;using System.IO;using System.Text;using System.Threading;
class FakeRecordingAdb {
 static int Main(string[] args){Console.OutputEncoding=new UTF8Encoding(false);string root=Path.GetDirectoryName(typeof(FakeRecordingAdb).Assembly.Location),serial=args.Length>1?args[1]:"none",command=String.Join(" ",args);File.AppendAllText(Path.Combine(root,"recording-commands.log"),String.Join("\t",args)+"\n");
  if(command.Contains("screenrecord --help")){Console.WriteLine(serial=="modern"?"--time-limit TIME\n Default is 180. Set to 0 to remove the time limit.":"--time-limit TIME\n Set the maximum recording time. Default / maximum is 180.");return 0;}
  if(command.Contains("settings get")){Console.WriteLine(serial=="unset-taps"?"null":"0");return 0;}
  if(command.Contains("settings put")&&serial=="touch-denied"){Console.WriteLine("Permission denial: WRITE_SETTINGS");return 1;}
  if(command.Contains("settings put")||command.Contains("settings delete"))return 0;
  if(command.Contains("wm size")){Console.WriteLine("Physical size: 1080x2408\nOverride size: 720x1280");return 0;}
  if(command.Contains("exec screenrecord")){if(serial=="missing-pid"){Console.WriteLine("error: device offline");return 1;}Console.WriteLine("fixture informational line before process marker");Console.WriteLine("LOGLENS_SCREENRECORD_PID=4321");Console.Out.Flush();if(serial.StartsWith("portable-")){Console.WriteLine("Unable to open '/sdcard/fixture.mp4': Permission denied");return 1;}if(serial=="codec-failure"){Console.WriteLine("ERROR: unable to configure AVC codec at 1080x2408 (err=-38)");return 2;}if(serial=="stop-test"){string stop=Path.Combine(root,"recording-stop.marker");for(int i=0;i<300&&!File.Exists(stop);i++)Thread.Sleep(20);return File.Exists(stop)?130:2;}Thread.Sleep(100);return 0;}
  if(command.Contains("kill -2 4321")){File.WriteAllText(Path.Combine(root,"recording-stop.marker"),"stopped");return 0;}
  if(command.Contains(" pull ")){if(serial=="pull-failure"){Console.WriteLine("error: device offline during pull");return 1;}if(serial=="empty-video")File.WriteAllBytes(args[args.Length-1],new byte[0]);else File.Copy(Path.Combine(root,"fake-recording.mp4"),args[args.Length-1],true);return 0;}
  if(command.Contains("rm -f"))return 0;Console.WriteLine("Unexpected recording fixture command: "+command);return 1;
 }
}
