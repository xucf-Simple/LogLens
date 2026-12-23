package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/**
 * End-to-end regression test for XmindWorkspace, XmindBridge (26 features),
 * Checklist & Notes synergies, ExternalOpen .xmind routing, and Light/Dark theming.
 */
public final class XmindWorkspaceTest {
    private static int checks;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    private static void edt(Runnable r) throws Exception {
        final Throwable[] err = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try { r.run(); } catch (Throwable t) { err[0] = t; }
        });
        if (err[0] != null) throw new RuntimeException(err[0]);
    }

    private static void layoutTree(Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) {
            if (child instanceof Container) layoutTree((Container) child);
        }
    }

    private static void render(Desktop d, Path out) throws IOException {
        if (out == null) return;
        Files.createDirectories(out.getParent());
        d.root.setSize(1440, 900);
        for (int i = 0; i < 4; i++) {
            d.root.validate();
            layoutTree(d.root);
        }
        BufferedImage img = new BufferedImage(1440, 900, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        d.root.paint(g);
        g.dispose();
        ImageIO.write(img, "png", out.toFile());
    }

    private static Path createSampleXmind(Path dst) throws IOException {
        String contentJson = "[{"
            + "\"id\":\"s1\",\"class\":\"sheet\",\"title\":\"画布 1\","
            + "\"rootTopic\":{\"id\":\"r1\",\"title\":\"ShareGo 商业化测试\",\"children\":{\"attached\":["
            + "{\"id\":\"m1\",\"title\":\"1. TopOn 广告配置\",\"children\":{\"attached\":["
            + "{\"id\":\"c1\",\"title\":\"初始化成功\",\"markers\":[{\"markerId\":\"priority-1\"},{\"markerId\":\"task-done\"}],"
            + "\"notes\":{\"plain\":{\"content\":\"检查 ToponSdk 日志\"}},\"href\":\"https://alidocs.dingtalk.com/doc/test\"},"
            + "{\"id\":\"c2\",\"title\":\"插屏展示异常兜底\",\"markers\":[{\"markerId\":\"priority-2\"},{\"markerId\":\"symbol-exclam\"},{\"markerId\":\"symbol-wrong\"}]}"
            + "]}}"
            + "]}}}]";
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(dst))) {
            zos.putNextEntry(new ZipEntry("content.json"));
            zos.write(contentJson.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return dst;
    }

    public static void main(String[] args) {
        try {
            if (args.length >= 1 && args[0] != null && !args[0].isEmpty()) {
                System.setProperty("loglens.networkPython", args[0]);
            }
            Path previewDir = args.length >= 2 ? Paths.get(args[1]) : Files.createTempDirectory("loglens-xmind-test");
            Files.createDirectories(previewDir);
            Path statePath = previewDir.resolve("workspace.json");
            System.setProperty("loglens.statePath", statePath.toString());

            // 1. Verify Python XmindBridge ping + inspect + synergies
            Map<String, Object> pong = XmindBridge.ping();
            check("loglens-xmind".equals(pong.get("engine")), "ping engine mismatch: " + pong);
            check(((Number) pong.get("featuresCount")).intValue() == 26, "expected 26 features, got " + pong.get("featuresCount"));

            Path sample = createSampleXmind(previewDir.resolve("sample.xmind"));
            Path previewHtml = previewDir.resolve("sample_preview.html");
            Map<String, Object> info = XmindBridge.inspect(sample, previewHtml, false);
            check(((Number) info.get("leafCount")).intValue() == 2, "expected 2 leaves");
            check(((Number) info.get("exclamCount")).intValue() == 1, "expected 1 exclam");
            check(((Number) info.get("failedCount")).intValue() == 1, "expected 1 failed");
            check(Files.isRegularFile(previewHtml), "preview HTML must be created");

            Map<String, Object> clExport = XmindBridge.exportChecklist(sample, Collections.emptyList(), false);
            check(((Number) clExport.get("count")).intValue() == 2, "expected 2 checklist items");
            Map<String, Object> notesExport = XmindBridge.exportNotes(sample);
            check(Objects.toString(notesExport.get("markdown"), "").contains("ShareGo 商业化测试"), "notes markdown missing title");

            // 2. Mount Desktop & XmindWorkspace UI, verify 26 cards, filter, synergies, ExternalOpen, Dark theme
            final Desktop[] holder = new Desktop[1];
            edt(() -> {
                Desktop.theme();
                Desktop d = new Desktop(true);
                d.refreshTimer.stop();
                AppTheme.apply(d, AppTheme.defaultTheme(), false, false);
                holder[0] = d;
                d.root.setSize(1440, 900);
                d.root.doLayout();

                d.workspace.showNetwork("xmind");
                check("xmind".equals(d.workspace.network.page), "page must be xmind");
                XmindWorkspace xw = d.workspace.network.xmindPage;
                check(xw != null, "xmindPage must be mounted");
                check(xw.toolCardsById.size() == 26, "expected 26 tool cards, got " + xw.toolCardsById.size());

                // Filter tools
                xw.switchView("tools");
                xw.toolFilterField.setText("禅道");
                check(xw.toolCardsById.size() == 1 && xw.toolCardsById.containsKey("to_zentao"), "filter for 禅道 must show to_zentao");
                xw.toolFilterField.setText("");
                check(xw.toolCardsById.size() == 26, "clearing filter must restore 26 tools");

                try { render(d, previewDir.resolve("xmind-tools-light.png")); } catch (IOException ex) { throw new RuntimeException(ex); }

                // Test Checklist & Notes synergies directly on EDT
                int beforeLists = d.workspace.network.ensureChecklistPage().checklists.size();
                xw.applyChecklistImport(clExport);
                check(d.workspace.network.checklistPage.checklists.size() == beforeLists + 1, "checklist must gain imported list");
                check("checklist".equals(d.workspace.network.page), "must switch to checklist after import");

                int beforeNotes = d.workspace.network.ensureNotesPage().notes.size();
                xw.applyNotesImport(notesExport);
                check(d.workspace.network.notesPage.notes.size() == beforeNotes + 1, "notes must gain imported note");
                check("notes".equals(d.workspace.network.page), "must switch to notes after import");

                // Test ExternalOpen routing for .xmind and loglens://xmind
                String r1 = ExternalOpen.handle(d, sample.toString());
                check("xmind".equals(r1) && "xmind".equals(d.workspace.network.page), "ExternalOpen must route .xmind to xmind page");
                String r2 = ExternalOpen.handle(d, "loglens://xmind");
                check("xmind".equals(r2), "loglens://xmind protocol must succeed");

                // Test Fullscreen toggle hides rail & sidebar cleanly and restores them on exit
                xw.switchView("preview");
                xw.setFullscreen(true);
                d.root.doLayout();
                check(xw.fullscreen && !d.workspace.rail.isVisible() && !d.workspace.sidebar.isVisible() && xw.fullscreenExitBar.isVisible(),
                    "fullscreen must hide rail/sidebar and show exit bar");
                xw.setFullscreen(false);
                d.root.doLayout();
                check(!xw.fullscreen && d.workspace.rail.isVisible() && !xw.fullscreenExitBar.isVisible(),
                    "exiting fullscreen must restore rail/sidebar");

                // Test Dark Theme rendering
                AppTheme.apply(d, AppTheme.byId("dracula"), false, false);
                xw.switchView("stats");
                try { render(d, previewDir.resolve("xmind-stats-dark.png")); } catch (IOException ex) { throw new RuntimeException(ex); }

                // Verify StoragePaths.xmindDir & ToolHelp
                check(StoragePaths.xmindDir() != null, "StoragePaths.xmindDir must be non-null");
                check(ToolHelp.meta("xmind") != null, "ToolHelp must contain xmind manual");

                d.workspace.network.close();
                d.work.shutdownNow();
            });

            System.out.println("PASS XmindWorkspaceTest (" + checks + " assertions, 26 features + synergies + external open + Light/Dark)");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
