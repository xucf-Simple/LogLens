using System;using System.IO;using System.Text;using System.Security.Cryptography;
// Credential bytes travel only over anonymous stdin/stdout pipes, never command arguments.
class Secrets {
 static int Main(string[] args){try{
  if(args.Length!=1||(args[0]!="protect"&&args[0]!="unprotect"))return 2;
  using(var input=new StreamReader(Console.OpenStandardInput(),new UTF8Encoding(false,true))){char[] chars=new char[8193];int size=0,count;while((count=input.Read(chars,size,chars.Length-size))>0){size+=count;if(size>=chars.Length)return 2;}
   string value=new string(chars,0,size);Array.Clear(chars,0,chars.Length);byte[] entropy=Encoding.UTF8.GetBytes("LogLens Google Translation v1");string result;
   if(args[0]=="protect"){byte[] plain=Encoding.UTF8.GetBytes(value);try{result=Convert.ToBase64String(ProtectedData.Protect(plain,entropy,DataProtectionScope.CurrentUser));}finally{Array.Clear(plain,0,plain.Length);}}
   else {byte[] plain=ProtectedData.Unprotect(Convert.FromBase64String(value),entropy,DataProtectionScope.CurrentUser);try{result=new UTF8Encoding(false,true).GetString(plain);}finally{Array.Clear(plain,0,plain.Length);}}
   using(var output=new StreamWriter(Console.OpenStandardOutput(),new UTF8Encoding(false))){output.Write(result);}return 0;
  }
 }catch{Console.Error.Write("Credential protection failed");return 1;}}
}
