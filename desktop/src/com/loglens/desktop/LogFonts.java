package com.loglens.desktop;

import java.awt.Font;

/** Physical editor fonts may lack CJK glyphs; logical fonts provide Windows font fallback. */
final class LogFonts {
    static Font readable(Font preferred,String value){
        if(isAscii(value)||preferred.canDisplayUpTo(value)<0)return preferred;
        return new Font(Font.MONOSPACED,preferred.getStyle(),preferred.getSize());
    }
    static boolean isAscii(String value){
        for(int i=0,n=value.length();i<n;i++)if(value.charAt(i)>=0x80)return false;
        return true;
    }
}
