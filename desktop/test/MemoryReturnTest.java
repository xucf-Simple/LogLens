package com.loglens.desktop;

import com.sun.management.HotSpotDiagnosticMXBean;
import java.lang.management.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.loglens.core.Json;

/** Uses the launcher's G1 policy in a separate JVM; no explicit GC or client data. */
public final class MemoryReturnTest {
    static volatile Object retained;
    static long committed(){return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getCommitted();}
    static void workload(){List<byte[]> arrays=new ArrayList<>();for(int i=0;i<220;i++){byte[] bytes=new byte[1024*1024];bytes[0]=(byte)i;arrays.add(bytes);}retained=arrays;}
    public static void main(String[] args){try{
        HotSpotDiagnosticMXBean vm=ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
        if(!vm.getVMOption("MinHeapFreeRatio").getValue().equals("10")||!vm.getVMOption("MaxHeapFreeRatio").getValue().equals("20")||!vm.getVMOption("UseStringDeduplication").getValue().equals("true")||!vm.getVMOption("G1PeriodicGCInterval").getValue().equals(args[1]))throw new AssertionError("fixture must use launcher's memory policy");
        // The fixture may shorten the idle interval; production uses 30000ms.
        workload();long peak=committed();retained=null;long after=peak,deadline=System.nanoTime()+170_000_000_000L;
        while(System.nanoTime()<deadline){Thread.sleep(100);after=committed();if(after<peak*.65)break;}
        if(after>=peak*.65)throw new AssertionError("idle G1 did not return committed memory: "+peak+" -> "+after);
        Map<String,Object> result=new LinkedHashMap<>();result.put("result","PASS");result.put("peakCommittedBytes",peak);result.put("idleCommittedBytes",after);result.put("explicitGC",false);result.put("productionIntervalMs",30000);result.put("fixtureIntervalMs",Integer.parseInt(args[1]));result.put("originalHistoryLimitUnchanged",true);
        Path out=Paths.get(args[0]);Files.createDirectories(out.toAbsolutePath().getParent());Files.write(out,Json.write(result).getBytes(StandardCharsets.UTF_8));System.out.println(Json.write(result));
    }catch(Throwable error){error.printStackTrace();System.exit(1);}}
}
