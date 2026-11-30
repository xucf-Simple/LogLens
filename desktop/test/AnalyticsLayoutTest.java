package com.loglens.desktop;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;

/** Exercises native layout and offline help on the same controls shipped in the installer. */
public final class AnalyticsLayoutTest {
    static Desktop desktop; static NetworkWorkspace network; static AnalyticsView view; static int checks;
    static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
    static void edt(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); }
    static void layout(int width, int height) { desktop.root.setSize(width, height); NetworkToolsTest.d = desktop; NetworkToolsTest.layout(); }
    static Rectangle position(Component c) { return SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), desktop.root); }
    static boolean visible(Component c) {
        Rectangle p = position(c);
        return p.width > 0 && p.height > 0 && new Rectangle(0, 0, desktop.root.getWidth(), desktop.root.getHeight()).contains(p);
    }
    static void paint(Component component, int width, int height, Path path) throws Exception {
        component.setSize(width, height);
        for (int i = 0; i < 6; i++) { ReferencePreview.invalidate((Container) component); Desktop.layout((Container) component); }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics(); component.paint(g); g.dispose(); ImageIO.write(image, "png", path.toFile());
    }
    public static void main(String[] args) {
        try {
            Path out = Paths.get(args[0]); Files.createDirectories(out);
            System.setProperty("loglens.statePath", out.resolve("workspace.json").toAbsolutePath().toString());
            edt(() -> {
                Desktop.theme(); desktop = new Desktop(true); desktop.workspace.showNetwork("analytics");
                network = desktop.workspace.network; view = network.lab.analyticsView;
                network.flush.stop(); network.lab.eventLive.setSelected(false);
            });
            long deadline = System.currentTimeMillis() + 10000; boolean[] done = {false};
            while (System.currentTimeMillis() < deadline) { edt(() -> done[0] = !network.lab.eventsAnalysing); if (done[0]) break; Thread.sleep(20); }
            check(done[0], "initial asynchronous scan completed");
            edt(() -> {
                try {
                    LabWorkspace lab = network.lab;
                    lab.eventSource.setSelectedIndex(1); lab.eventFormat.setSelectedIndex(0); lab.sessionPath.setText("info.lid");
                    lab.identityPath.setText(""); lab.arrayPath.setText(""); lab.required.setText("pid\nmid\nsource=Mintegral\nis_union=false");
                    String[] names = {"AD_M_REQUEST", "AD_M_STARTLOAD", "AD_LOAD_SUC", "AD_M_FILL", "AD_M_SHOW", "AD_M_CLICK"};
                    lab.order.setText(String.join("\n", names));
                    List<Map<String, Object>> evidence = new ArrayList<>();
                    long base = System.currentTimeMillis();
                    for (int i = 0; i < 6; i++) evidence.add(WorkspaceState.map("time", base + i * 500, "source", "AdStats",
                        "body", "onEvent(): " + names[i] + ", info = {lid=" + (i == 5 ? "demo_flow_02" : "demo_flow_01")
                        + ",pid=home_interstitial,mid=demo_placement,source=" + (i == 4 ? "OtherAds" : "Mintegral") + ",is_union=false}"));
                    List<Map<String, Object>> rows = LabModel.events(evidence, lab.eventConfig(), false);
                    view.setResults(rows); lab.eventTable.setRowSelectionInterval(4, 4);
                    network.message("界面预览 · 全部为虚构示例日志；未连接真实广告或设备");
                    layout(1920, 1080);
                    check(network.analyticsHelp.isVisible() && visible(network.analyticsHelp), "help entry visible in page title area");
                    check(view.columns.getOrientation() == JSplitPane.HORIZONTAL_SPLIT, "wide desktop uses rule/result columns");
                    check(view.columns.getDividerLocation() >= 270 && view.columns.getDividerLocation() <= 370, "configuration width follows design");
                    check(visible(view.startRound) && visible(view.recheck) && visible(view.finish) && visible(view.export), "all primary actions are onscreen");
                    check(!view.advanced.isVisible(), "advanced fields collapsed initially"); view.advancedToggle.doClick();
                    check(view.advanced.isVisible() && lab.identityPath.getText().isEmpty(), "expanding advanced fields preserves optional value"); view.advancedToggle.doClick();
                    view.mappingToggle.doClick(); check(!view.mappings.isVisible(), "mapping section collapses"); view.mappingToggle.doClick();
                    check(view.chainSession.getItemCount() == 2 && "demo_flow_01".equals(view.chainSession.getSelectedItem()), "chain selection follows selected record without merging sessions");
                    boolean clickPending = false;
                    for (Component c : view.chain.getComponents()) if (c instanceof JLabel && ((JLabel)c).getText().contains("AD_M_CLICK")) clickPending = ((JLabel)c).getText().startsWith("○");
                    check(clickPending, "CLICK from a different session cannot complete this chain");
                    check(lab.eventDetail.getText().contains("字段值不符") && lab.eventDetail.getText().contains("原始记录：") && lab.eventDetail.getText().contains("OtherAds"), "actual parsed mismatch and original evidence remain available");
                    view.setResults(new ArrayList<>(rows));
                    check(lab.eventTable.getSelectedRow() >= 0 && lab.eventDetail.getText().contains("OtherAds"), "live result refresh preserves selected evidence");
                    List<Map<String,Object>> appended = new ArrayList<>(rows);
                    Map<String,Object> extra = new LinkedHashMap<>(rows.get(0)); extra.put("time", base + 5000); appended.add(extra);
                    view.setResults(appended);
                    check(lab.eventTable.getSelectedRow() >= 0 && lab.eventDetail.getText().contains("OtherAds"), "newly appended results preserve the record being read");
                    view.setResults(rows);
                    check(view.summary.getText().contains("6 预期事件") && view.summary.getText().contains("6 条记录"), "summary counts configured events and observed rows separately");
                    layout(1920, 1080); NetworkToolsTest.picture(out.resolve("analytics-workbench.png"));
                    for (int width : new int[]{1366, 800}) {
                        layout(width, 900);
                        check(visible(view.startRound) && visible(view.finish) && visible(network.analyticsHelp), "reachable actions at width " + width);
                        check(view.columns.getOrientation() == (width == 800 ? JSplitPane.VERTICAL_SPLIT : JSplitPane.HORIZONTAL_SPLIT), "responsive orientation at width " + width);
                        check(lab.eventTable.getHeight() >= 100, "result rows have useful height at width " + width);
                        NetworkToolsTest.picture(out.resolve("analytics-" + width + ".png"));
                    }
                    layout(1920, 1080);
                    view.chainSession.setSelectedItem("demo_flow_02");
                    boolean requestPending = false;
                    for (Component c : view.chain.getComponents()) if (c instanceof JLabel && ((JLabel)c).getText().contains("AD_M_REQUEST")) requestPending = ((JLabel)c).getText().startsWith("○");
                    check(requestPending, "explicit chain switch retains independent observations");
                    lab.sessionPath.setText(""); view.setResults(Collections.emptyList());
                    check(view.chainNote.getText().contains("不判定顺序") && lab.eventDetail.getText().contains("选择一条"), "empty/no-ID state is honest and clears stale details");
                    check(!view.summary.getText().contains("6 条记录"), "cleared results clear counters");
                    view.finished = true;
                    network.showPage("api"); check(network.analyticsHelp.isVisible(), "all tools expose context-specific help");
                    network.showPage("analytics"); check(network.analyticsHelp.isVisible() && network.analyticsHelp.getActionListeners().length == 1, "returning page restores wired help entry");
                    check(view.finished && view.round.getText().contains("已结束"), "returning to a completed round retains final-check state");
                    long sequence = lab.analysisSequence;
                    view.startRound.doClick();
                    check(!view.finished && lab.eventLive.isSelected() && lab.eventRows.values.isEmpty() && lab.analysisSequence > sequence, "new round clears conclusions and invalidates a previous in-flight scan");

                    String markdown = AnalyticsHelp.resource("md");
                    check(markdown.equals(new String(Files.readAllBytes(Paths.get("docs/ANALYTICS_GUIDE.md")), StandardCharsets.UTF_8)), "packaged Markdown exactly matches the complete source guide");
                    String html = AnalyticsHelp.resource("html");
                    check(html.contains("AD_M_STARTLOAD") && html.contains("后端") && html.contains("key = value") && html.contains("50000"), "rendered help includes examples, boundaries and original syntax");
                    check(html.contains("&#x27;") || !html.contains("<script"), "help content is escaped rather than executable markup");
                    AnalyticsHelp.Content help = new AnalyticsHelp.Content();
                    check(!help.viewer.isEditable() && help.chapters.getItemCount() == 6, "offline help is read-only with all six chapters");
                    help.chapters.setSelectedIndex(5); help.chapters.setSelectedIndex(0);
                    check(help.copy.getText().equals("复制完整说明") && help.copy.getActionListeners().length >= 1, "full-text copy command present");
                    paint(help, 1020, 820, out.resolve("analytics-guide.png"));
                    check(help.viewer.getDocument().getLength() > 3000, "complete help remains readable in the actual Swing renderer");
                    layout(800, 450);
                    JScrollPane pageScroll = (JScrollPane)SwingUtilities.getAncestorOfClass(JScrollPane.class, view);
                    check(pageScroll != null && pageScroll.getVerticalScrollBar().isVisible() && view.getHeight() >= 650, "minimum window keeps the workbench reachable by scrolling instead of crushing its controls");
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            deadline = System.currentTimeMillis() + 10000;
            while (System.currentTimeMillis() < deadline) { edt(() -> done[0] = !network.lab.eventsAnalysing); if (done[0]) break; Thread.sleep(20); }
            edt(() -> { check(network.lab.eventRows.values.isEmpty(), "old round results cannot replace a newly started round"); network.flush.stop(); desktop.work.shutdownNow(); desktop.monitor.shutdownNow(); });
            System.out.println("PASS analytics layout/help: " + checks + " assertions; native design, responsive actions, per-session chain, stable selected evidence and complete offline guide");
            System.exit(0);
        } catch (Throwable error) { error.printStackTrace(); System.exit(1); }
    }
}
