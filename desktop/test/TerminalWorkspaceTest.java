package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

public final class TerminalWorkspaceTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void output() {
        List<String> directories = new ArrayList<>(), triggers = new ArrayList<>();
        List<Integer> statuses = new ArrayList<>();
        TerminalOutput output = new TerminalOutput(directories::add, statuses::add, triggers::add);
        output.setPhrase("READY");
        for (String fragment : new String[]{"\033]133;P;cwd;C:/a;", "b\007\033]133;D;1\033", "\\\033[0mRE", "ADY\r\n"}) {
            output.accept(fragment.toCharArray(), 0, fragment.length());
        }
        check(directories.equals(Collections.singletonList("C:/a;b")), "directory survives chunked OSC and semicolons");
        check(statuses.equals(Collections.singletonList(1)), "ST-terminated status survives chunked OSC");
        check(triggers.equals(Collections.singletonList("READY")), "trigger ignores ANSI and fires once per line");
    }

    private static Component find(Container parent, Class<?> type, String title) {
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child) && (title == null || child instanceof JButton && title.equals(((JButton)child).getText())))
                return child;
            if (child instanceof Container) {
                Component nested = find((Container)child, type, title);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private static void layout() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Desktop.theme();
            Desktop owner = new Desktop(true);
            owner.refreshTimer.stop();
            owner.workspace.showNetwork("terminal");
            TerminalWorkspace terminal = owner.workspace.network.terminal;
            JTabbedPane tabs = (JTabbedPane)find(terminal, JTabbedPane.class, null);
            check(tabs != null && "terminal".equals(owner.workspace.network.selectedTool()), "terminal reachable from workspace");
            ((JButton)find(terminal, JButton.class, "新建标签")).doClick(0);
            if (TerminalShell.available().isEmpty()) return;
            check(tabs.getTabCount() == 1, "new terminal tab");
            ((JButton)find(terminal, JButton.class, "左右分屏")).doClick(0);
            check(tabs.getSelectedComponent() instanceof JSplitPane, "real split UI");
            tabs.setTitleAt(0, "Recovered terminal");
            Map<?,?> state = (Map<?,?>)com.loglens.core.Json.read(com.loglens.core.Json.write(terminal.layoutState()));
            TerminalWorkspace restored = new TerminalWorkspace(owner);
            restored.restoreState(state);
            JTabbedPane restoredTabs = (JTabbedPane)find(restored, JTabbedPane.class, null);
            check(restoredTabs.getSelectedComponent() instanceof JSplitPane
                && "Recovered terminal".equals(restoredTabs.getTitleAt(0)), "split layout and custom tab title survive serialization");
            restored.close();
            ((JButton)find(terminal, JButton.class, "关闭分屏")).doClick(0);
            check(!(tabs.getSelectedComponent() instanceof JSplitPane), "closing collapses split");
            owner.workspace.showLogs();
            owner.workspace.showNetwork("terminal");
            check(owner.workspace.network.terminal == terminal && tabs.getTabCount() == 1, "switching tools keeps tabs");
            owner.workspace.closeNetwork();
            owner.work.shutdownNow();
            owner.monitor.shutdownNow();
        });
    }

    private static void process(Path folder) throws Exception {
        String shell = Platform.windows() ? "Windows PowerShell" : "bash";
        BlockingQueue<String> directories = new LinkedBlockingQueue<>();
        BlockingQueue<Integer> statuses = new LinkedBlockingQueue<>();
        BlockingQueue<String> hits = new LinkedBlockingQueue<>();
        TerminalOutput output = new TerminalOutput(directories::add, statuses::add, hits::add);
        output.setPhrase("PTY_READY");
        TerminalShell tty = TerminalShell.start(shell, folder, true, Collections.emptyList(), output);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<?> read = worker.submit(() -> {
                char[] buffer = new char[2048];
                try {
                    while (tty.read(buffer, 0, buffer.length) >= 0) {}
                } catch (Exception e) { throw new CompletionException(e); }
            });
            String directory = directories.poll(12, TimeUnit.SECONDS);
            check(directory != null && Files.isSameFile(Paths.get(directory), folder), "real shell emits launch directory");
            check(statuses.poll(5, TimeUnit.SECONDS) != null, "real shell emits prompt status");
            tty.resize(new com.jediterm.core.util.TermSize(100, 30));
            check(((com.pty4j.PtyProcess)tty.getProcess()).getWinSize().getColumns() == 100, "real PTY resizes");
            tty.write(Platform.windows() ? "Write-Output ('PTY_' + 'READY')\r" : "printf 'PTY_%s\\n' READY\r");
            check("PTY_READY".equals(hits.poll(8, TimeUnit.SECONDS)), "trigger runs on real shell output");
            check(Integer.valueOf(0).equals(statuses.poll(8, TimeUnit.SECONDS)), "real shell reports success");
            directories.poll(5, TimeUnit.SECONDS);
            tty.write(Platform.windows() ? "Write-Error 'LogLens fixture'\r" : "false\r");
            check(Integer.valueOf(1).equals(statuses.poll(8, TimeUnit.SECONDS)), "real shell reports failure");
            if (Platform.windows()) {
                tty.write("Start-Sleep -Seconds 120\r");
                Thread.sleep(450);
                tty.write(new byte[]{3});
                Thread.sleep(300);
                tty.write("Write-Output ('PTY_' + 'READY')\r");
                check("PTY_READY".equals(hits.poll(8, TimeUnit.SECONDS)),"Ctrl+C interrupts the foreground command");
            }
            tty.write("exit 0\r");
            check(tty.getProcess().waitFor(8, TimeUnit.SECONDS) && tty.waitFor() == 0, "shell exits cleanly");
            read.get(8, TimeUnit.SECONDS);
        } finally {
            tty.close();
            worker.shutdownNow();
        }
    }

    public static void main(String[] args) {
        try {
            Path folder = Paths.get(args[0]).toAbsolutePath();
            Files.createDirectories(folder);
            System.setProperty("loglens.statePath", folder.resolve("workspace.json").toString());
            output();
            layout();
            process(folder);
            System.out.println("PASS terminal layout, ANSI-aware triggers, real PTY, working directory, command status, resize and cleanup");
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }
}
