package com.loglens.desktop;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

final class TerminalOutput {
    private static final int LIMIT = 4096;
    private final Consumer<String> directory, matched;
    private final IntConsumer exit;
    private final StringBuilder line = new StringBuilder(), osc = new StringBuilder();
    private volatile String phrase = "";
    private int state;

    TerminalOutput(Consumer<String> directory, IntConsumer exit, Consumer<String> matched) {
        this.directory = directory;
        this.exit = exit;
        this.matched = matched;
    }

    void setPhrase(String value) { phrase = value; }

    void accept(char[] text, int offset, int length) {
        for (int i = offset; i < offset + length; i++) {
            char c = text[i];
            switch (state) {
                case 1:
                    if (c == ']') { osc.setLength(0); state = 3; }
                    else state = c == '[' ? 2 : 0;
                    break;
                case 2:
                    if (c >= '@' && c <= '~') state = 0;
                    break;
                case 3:
                    if (c == 7) finishOsc();
                    else if (c == 27) state = 4;
                    else if (osc.length() < LIMIT) osc.append(c);
                    break;
                case 4:
                    if (c == 92) finishOsc();
                    else state = 3;
                    break;
                default:
                    if (c == 27) state = 1;
                    else if (c == '\n' || c == '\r') {
                        String trigger = phrase;
                        if (!trigger.isEmpty() && line.indexOf(trigger) >= 0) matched.accept(trigger);
                        line.setLength(0);
                    } else if (c >= ' ' || c == '\t') {
                        if (line.length() == LIMIT) line.delete(0, LIMIT / 2);
                        line.append(c);
                    }
            }
        }
    }

    private void finishOsc() {
        String value = osc.toString();
        if (value.startsWith("133;P;cwd;")) directory.accept(value.substring("133;P;cwd;".length()));
        else if (value.startsWith("133;D;")) {
            try { exit.accept(Integer.parseInt(value.substring("133;D;".length()))); }
            catch (NumberFormatException ignored) {}
        }
        state = 0;
    }
}
