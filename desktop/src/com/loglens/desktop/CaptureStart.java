package com.loglens.desktop;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Converts a host clear/reconnect boundary to the device clock without changing the device. */
final class CaptureStart {
    static long seconds(String value)throws IOException {
        try{return new BigDecimal(value.trim()).multiply(BigDecimal.valueOf(1000)).setScale(0,RoundingMode.DOWN).longValueExact();}
        catch(ArithmeticException|NumberFormatException error){throw new IOException("设备时间格式无效",error);}
    }
    static long android(Adb adb,String serial,long hostSince)throws IOException {
        long before=System.currentTimeMillis();String clock;
        try{clock=adb.exec(3000,"-s",serial,"shell","date","+%s.%N").trim();seconds(clock);}
        catch(IOException unsupported){before=System.currentTimeMillis();clock=adb.exec(3000,"-s",serial,"shell","date","+%s").trim();}
        long after=System.currentTimeMillis();
        // A seconds-only clock cannot distinguish events within that second. Exclude that boundary second.
        long deviceNow=seconds(clock)+(clock.indexOf('.')<0?999:0);
        return deviceNow+hostSince-(before+(after-before)/2);
    }
    static String argument(long millis){return String.format(Locale.ROOT,"%d.%03d",Math.floorDiv(millis,1000),Math.floorMod(millis,1000));}
}
