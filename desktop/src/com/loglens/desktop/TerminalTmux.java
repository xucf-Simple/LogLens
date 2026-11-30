package com.loglens.desktop;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

final class TerminalTmux {
    static final class Window {
        final String session, id, label;
        Window(String session, String id, String label) {
            this.session = session;
            this.id = id;
            this.label = label;
        }
        @Override public String toString() { return label; }
    }

    static List<String> base() throws IOException {
        if (Platform.windows()) return Arrays.asList(TerminalShell.executable("WSL").toString(), "--exec", "tmux");
        return Collections.singletonList(TerminalShell.find("tmux").toString());
    }

    static List<Window> windows() throws Exception {
        String rows = run(command("list-windows", "-a", "-F", "#{session_id}\t#{window_id}\t#{session_name}: #{window_name}"));
        List<Window> windows = new ArrayList<>();
        for (String row : rows.split("\\R")) {
            String[] parts = row.split("\t", 3);
            if (parts.length == 3 && validTarget(parts[0], parts[1]) && !parts[2].startsWith("loglens-attach-"))
                windows.add(new Window(parts[0], parts[1], parts[2]));
        }
        return windows;
    }

    static boolean validTarget(String session, String window) {
        return session.matches("\\$[0-9]+") && window.matches("@[0-9]+");
    }

    static String groupName() { return "loglens-attach-" + UUID.randomUUID(); }

    static List<String> attach(String session, String id, String group) throws IOException {
        if (!validTarget(session, id)) throw new IOException("无效的 tmux 窗口");
        return command("has-session", "-t", session, ";",
            "display-message", "-p", "-t", session + ":" + id, "", ";",
            "new-session", "-d", "-E", "-t", session, "-s", group, ";",
            "select-window", "-t", group + ":" + id, ";", "attach-session", "-E", "-t", "=" + group);
    }

    static void release(String group) {
        try { run(command("kill-session", "-t", "=" + group)); }
        catch (Exception ignored) {}
    }

    static List<String> command(String... args) throws IOException {
        List<String> parts = new ArrayList<>(base());
        Collections.addAll(parts, args);
        return parts;
    }

    private static String run(List<String> args) throws Exception {
        Process process = new ProcessBuilder(args).redirectErrorStream(true).start();
        FutureTask<String> read = new FutureTask<>(() -> {
            try (InputStream input = process.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) >= 0) {
                    if (output.size() + count > 128 * 1024) throw new IOException("tmux 输出过长");
                    output.write(buffer, 0, count);
                }
                return output.toString(StandardCharsets.UTF_8.name()).trim();
            }
        });
        Thread reader = new Thread(read, "loglens-tmux-output");
        reader.setDaemon(true);
        reader.start();
        try {
            if (!process.waitFor(6, TimeUnit.SECONDS)) throw new IOException("读取 tmux 会话超时");
            String response = read.get(1, TimeUnit.SECONDS);
            if (process.exitValue() != 0) throw new IOException(response.isEmpty() ? "tmux 不可用" : response);
            return response;
        } finally {
            if (process.isAlive()) process.destroyForcibly();
            read.cancel(true);
        }
    }
}
