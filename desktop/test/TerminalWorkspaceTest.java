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

    private static void supportChecks() {
        List<String> monos = TerminalSupport.availableMonoFonts();
        List<String> cjks = TerminalSupport.availableCjkFonts();
        check(!monos.isEmpty() && !cjks.isEmpty(), "mono and CJK fonts discovered");
        Font asciiBase = new Font("Consolas", Font.PLAIN, 14);
        Map<Integer, Font> cache = new HashMap<>();
        char[] ascii = "adb push".toCharArray();
        Font fAscii = TerminalSupport.resolveDisplayFont(asciiBase, cjks.get(0), Font.PLAIN, 14f, ascii, 0, ascii.length, cache);
        check(fAscii == asciiBase, "ASCII text keeps primary mono font");
        char[] zh = "中文测试包".toCharArray();
        Font fZh = TerminalSupport.resolveDisplayFont(asciiBase, cjks.get(0), Font.PLAIN, 14f, zh, 0, zh.length, cache);
        check(fZh.canDisplay('中') && fZh.canDisplay('测'), "Chinese text falls back to CJK-capable font");
        String quoted = TerminalSupport.formatDroppedFiles(Arrays.asList(new java.io.File("D:\\测试包 1.zip"), new java.io.File("C:\\temp\\demo.apk")));
        check(quoted.contains("\"D:\\测试包 1.zip\"") && quoted.contains("demo.apk"), "dropped files with Chinese/spaces are safely quoted");
        String sampleLine = "See https://developer.android.com/studio, ok.";
        com.jediterm.terminal.model.hyperlinks.LinkResult links = TerminalSupport.urlHyperlinkFilter(u -> {}).apply(sampleLine);
        check(links != null && links.getItems().size() == 1
            && "https://developer.android.com/studio".equals(sampleLine.substring(links.getItems().get(0).getStartOffset(), links.getItems().get(0).getEndOffset())), "URL hyperlink filter trims trailing punctuation");
        check(Integer.valueOf(-100).equals(TerminalSupport.parseJumpTarget("顶部", -100, 0, 124)), "jump top maps to min");
        check(Integer.valueOf(0).equals(TerminalSupport.parseJumpTarget("最后面", -100, 0, 124)), "jump bottom maps to max");
        check(Integer.valueOf(-50).equals(TerminalSupport.parseJumpTarget("50%", -100, 0, 124)), "jump percentage maps cleanly");
        check(Integer.valueOf(-91).equals(TerminalSupport.parseJumpTarget("10", -100, 0, 124)), "jump 1-based line maps cleanly");
        check(TerminalSupport.parseJumpTarget("invalid", -100, 0, 124) == null, "invalid jump target rejected");
    }

    private static void layout(Path folder) throws Exception {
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
            check(find(terminal, JButton.class, "顶部") != null && find(terminal, JButton.class, "底部") != null
                && find(terminal, JButton.class, "跳转…") != null && find(terminal, JButton.class, "查找") != null
                && find(terminal, JButton.class, "清屏") != null && find(terminal, JButton.class, "注入设备") != null, "enhanced terminal toolbar controls present");
            // Feed mixed Chinese/English text into active pane to verify rendering, jumpTop/jumpBottom and live font zoom
            TerminalWorkspace.Pane pane = terminal.active;
            com.jediterm.terminal.Terminal term = pane.widget.getTerminal();
            for (int i = 1; i <= 40; i++) {
                term.writeCharacters("第 " + i + " 行 · PS C:\\> adb push \"D:\\中文测试包_2026.zip\" /sdcard/Download/ShareGo");
                term.carriageReturn(); term.newLine();
            }
            term.writeCharacters("[100%] 传输完成 · 参考 https://developer.android.com/studio");
            pane.recordCommandMarker();
            pane.jumpTop();
            BoundedRangeModel scrollModel = pane.panel.getVerticalScrollModel();
            check(scrollModel.getValue() == scrollModel.getMinimum(), "jumpTop reaches scrollback minimum");
            pane.jumpBottom();
            check(scrollModel.getValue() == Math.max(scrollModel.getMinimum(), scrollModel.getMaximum() - scrollModel.getExtent()), "jumpBottom reaches bottom");
            int origSize = terminal.fontSize;
            terminal.zoomFont(2);
            check(terminal.fontSize == origSize + 2 && pane.settings.getTerminalFontSize() == origSize + 2, "live font zoom hot-applies to open pane");
            terminal.zoomFont(0);
            check(terminal.fontSize == 14 && pane.settings.getTerminalFontSize() == 14, "font zoom reset restores default size");
            owner.root.setSize(1366, 860);
            for (int i = 0; i < 8; i++) Desktop.layout(owner.root);
            try {
                java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1366, 860, java.awt.image.BufferedImage.TYPE_INT_RGB);
                Graphics2D g2 = img.createGraphics();
                owner.root.paint(g2);
                g2.dispose();
                javax.imageio.ImageIO.write(img, "png", folder.resolve("terminal-chinese-preview.png").toFile());
            } catch (Exception ex) { throw new RuntimeException(ex); }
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
                output.setPhrase("中文终端测试_OK");
                tty.write("Write-Output ('中文终端' + '测试_OK')\r");
                check("中文终端测试_OK".equals(hits.poll(8, TimeUnit.SECONDS)), "PowerShell PTY outputs Chinese UTF-8 cleanly");
                statuses.poll(5, TimeUnit.SECONDS);
                directories.poll(5, TimeUnit.SECONDS);
                output.setPhrase("PTY_READY");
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
            supportChecks();
            layout(folder);
            process(folder);
            System.out.println("PASS terminal layout, CJK fallback/UTF-8, font zoom, jump navigation, ANSI-aware triggers, real PTY, working directory, command status, resize and cleanup");
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }
}
