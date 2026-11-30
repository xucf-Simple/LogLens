import com.loglens.core.*;import com.loglens.core.Record;
import com.android.logcat.proto.*;import com.google.protobuf.ByteString;
import java.io.*;import java.util.*;
/** Uses shipped protocol/model classes as a data-only reference. No IDE or device startup. */
public final class ProtocolReferenceTest {
 public static void main(String[] args)throws Exception {
  LogcatEntryProto entry=LogcatEntryProto.newBuilder().setTimeSec(1710000000).setTimeNsec(123456789).setPriority(LogcatPriorityProto.ERROR).setUid(10001).setPid(321).setTid(322).setTag(ByteString.copyFromUtf8("Reference\u0000")).setMessage(ByteString.copyFromUtf8("原版协议生成的测试🙂\n")).setProcessName("com.example.reference").build();
  Record r=ProtoPump.parse(entry.toByteArray());if(r.nanoPart!=123456789||r.pid!=321||!r.level.equals("E")||!r.tag.equals("Reference")||!r.message.equals("原版协议生成的测试🙂")||!r.process.equals("com.example.reference"))throw new AssertionError("Original protobuf schema mismatch");
  Map<String,Object> fields=new LinkedHashMap<>(),device=new LinkedHashMap<>(),api=new LinkedHashMap<>(),id=new LinkedHashMap<>();api.put("majorVersion",35);api.put("minorVersion",0);id.put("pluginId","loglens-adb");id.put("isTemplate",false);id.put("identifier","fixture");fields.put("deviceId",id);fields.put("serialNumber","fixture");fields.put("isOnline",true);fields.put("release","15");fields.put("apiLevel",api);fields.put("featureLevel",35);fields.put("manufacturer","Fixture");fields.put("model","Fixture Phone");fields.put("type","HANDHELD");device.put("physicalDevice",fields);
  ByteArrayOutputStream json=new ByteArrayOutputStream();new LogArchive(Arrays.asList(r),"level:ERROR",new HashSet<>(),device).write(json);
  Class<?> helper=Class.forName("com.android.tools.idea.logcat.files.LogcatFileIoKt");Object gson=helper.getMethod("access$getGson$p").invoke(null);Class<?> dataType=Class.forName("com.android.tools.idea.logcat.files.LogcatFileData");Object data=gson.getClass().getMethod("fromJson",String.class,Class.class).invoke(gson,new String(json.toByteArray(),"UTF-8"),dataType);
  List<?> messages=(List<?>)dataType.getMethod("getLogcatMessages").invoke(data);Object message=messages.get(0),header=message.getClass().getMethod("getHeader").invoke(message);java.time.Instant time=(java.time.Instant)header.getClass().getMethod("getTimestamp").invoke(header);
  if(time.getNano()!=123456789||!message.getClass().getMethod("getMessage").invoke(message).equals(r.message))throw new AssertionError("Original JSON model mismatch");
  Object metadata=dataType.getMethod("getMetadata").invoke(data),originalDevice=metadata.getClass().getMethod("getDevice").invoke(metadata),level=originalDevice.getClass().getMethod("getApiLevel").invoke(originalDevice);if(!level.getClass().getMethod("getMajorVersion").invoke(level).equals(35))throw new AssertionError("Original device metadata mismatch");
  System.out.println("PASS original Studio protocol-generated record and original Logcat JSON model compatibility (data-only; no IDE UI)");
 }
}
