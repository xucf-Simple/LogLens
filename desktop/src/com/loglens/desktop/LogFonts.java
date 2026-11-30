package com.loglens.desktop;

import java.awt.Font;

/** Physical editor fonts may lack CJK glyphs; logical fonts provide Windows font fallback. */
final class LogFonts {
    static Font readable(Font preferred,String value){
        return preferred.canDisplayUpTo(value)<0?preferred:new Font(Font.MONOSPACED,preferred.getStyle(),preferred.getSize());
    }
}
