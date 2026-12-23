package com.loglens.desktop;

import com.loglens.core.Json;
import com.loglens.core.Query;
import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Verifies Section II/III UX upgrades: bookmarks, timing delta, quick filters, cURL/HAR, capture JSON, analytics diff/presets, WebSocket & exceptions. */
public final class UxUpgradesTest {
    static int checks;
    static void check(boolean ok, String why) {
        checks++;
        if (!ok) throw new AssertionError(why);
    }

    public static void main(String[] args) {
        try {
            Path out = args.length > 0 ? Paths.get(args[0]).toAbsolutePath() : Files.createTempDirectory("loglens-ux-test");
            Files.createDirectories(out);
            System.setProperty("loglens.statePath", out.resolve("workspace.json").toString());

            // 1. Query is:json
            Query jsonQuery = Query.compile("is:json");
            Record rJson = new Record(1796000000000L, 100, 101, "I", "ShortDramaApi", "{\"result_code\":200,\"data\":{\"ok\":true}}");
            Record rMixed = new Record(1796000000500L, 100, 101, "W", "ShortDramaApi", "resp: {\"id\":1}");
            Record rPlain = new Record(1796000001250L, 100, 101, "E", "CrashTag", "NullPointerException at Foo.bar(Foo.java:10)");
            check(jsonQuery.matchesContent(rJson), "is:json matches pure JSON log");
            check(jsonQuery.matchesContent(rMixed), "is:json matches prefixed JSON log");
            check(!jsonQuery.matchesContent(rPlain), "is:json rejects plain text log");

            // 2. cURL & HAR 1.2 export
            Map<String, Object> flow = WorkspaceState.map(
                "id", "f1",
                "time", 1796000000.0,
                "method", "POST",
                "url", "https://api.example.test/v1/order?token=secret123&page=1",
                "status", 500,
                "elapsedMs", 1450,
                "protocol", "HTTP/1.1",
                "upstreamProtocol", "HTTP/2",
                "requestHeaders", Arrays.asList(
                    Arrays.asList(":method", "POST"),
                    Arrays.asList("Authorization", "Bearer top-secret"),
                    Arrays.asList("Content-Type", "application/json")
                ),
                "responseHeaders", Arrays.asList(
                    Arrays.asList("Content-Type", "application/json; charset=utf-8")
                ),
                "requestBody", "{\"item\":\"hero's sword\"}",
                "responseBody", "{\"code\":500,\"error\":\"db timeout\"}"
            );
            String curl = CurlHarExport.fromFlow(flow);
            check(curl.startsWith("curl -X POST ") && curl.contains("-H 'Content-Type: application/json'") && !curl.contains(":method"),
                "cURL formats method/headers and drops HTTP/2 pseudo-headers");
            check(curl.contains("hero'\\''s sword"), "cURL properly shell-escapes single quotes");
            String draftCurl = CurlHarExport.fromDraft(WorkspaceState.map(
                "method", "POST",
                "url", "https://api.example.test/items",
                "params", Arrays.asList(Arrays.asList("k", "v 1")),
                "headers", Collections.emptyList(),
                "body", "{\n // note\n \"ok\": true\n}",
                "editorJson", true
            ));
            check(draftCurl.contains("k=v+1") && !draftCurl.contains("// note") && draftCurl.contains("Content-Type: application/json"),
                "draft cURL encodes query params, strips JSONC comments and adds JSON content-type");
            String harRaw = CurlHarExport.toHar(Collections.singletonList(flow));
            Map<?, ?> har = (Map<?, ?>) Json.read(harRaw);
            Map<?, ?> log = (Map<?, ?>) har.get("log");
            check("1.2".equals(log.get("version")) && ((List<?>) log.get("entries")).size() == 1, "HAR 1.2 structure valid");
            check(!harRaw.contains("top-secret") && !harRaw.contains("secret123"), "HAR redacts sensitive auth headers and URL tokens");

            // 3. Swing UI checks
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Desktop.theme();
                    Desktop d = new Desktop(true);
                    d.refreshTimer.stop();
                    Desktop.Session s = d.active;
                    rJson.app = "com.example.drama";
                    rMixed.app = "com.example.drama";
                    rPlain.app = "com.example.drama";
                    s.buffer.add(rJson);
                    s.buffer.add(rMixed);
                    s.buffer.add(rPlain);
                    s.refresh();
                    d.root.setSize(1440, 900);
                    LightPreview.layout(d);

                    // CompactFooter latest button not truncated
                    s.editor.stopFollowing();
                    s.updateActions();
                    LightPreview.layout(d);
                    check(s.latest.isVisible() && s.latest.getWidth() >= 82, "返回最新 button wide enough to avoid truncation: " + s.latest.getWidth());

                    // Bookmarks + jump + timing anchor + multi-row selection delta
                    check(s.editor.toggleBookmark(rJson) && s.editor.bookmarkCount() == 1, "bookmark added");
                    check(s.editor.toggleBookmark(rPlain) && s.editor.bookmarkCount() == 2, "second bookmark added");
                    check(s.editor.matchOverview.isVisible(), "overview strip activates for bookmarks");
                    check(s.editor.nextBookmark(1) != null, "jump to bookmark works");
                    s.editor.setTimingAnchor(rJson);
                    s.editor.text.setCaretPosition(s.editor.marks.get(2).body);
                    check(s.editor.timingSummary().contains("+1.250 s"), "timing anchor computes exact delta: " + s.editor.timingSummary());
                    check(s.footer.metricPill.isVisible() && s.footer.metricPill.getText().contains("★ 2") && s.footer.metricPill.getText().contains("+1.250 s"),
                        "footer metric pill displays bookmarks and delta");
                    s.editor.clearBookmarks();
                    s.editor.setTimingAnchor(null);
                    check(s.editor.bookmarkCount() == 0 && !s.footer.metricPill.isVisible(), "clearing bookmarks and anchor hides metric pill");

                    // Collapsible ApplicationBar
                    int expandedH = s.head.getPreferredSize().height;
                    s.head.setApplicationsCollapsed(true);
                    LightPreview.layout(d);
                    check(!s.applications.isVisible() && s.head.appHeight() == 0 && s.head.getPreferredSize().height < expandedH,
                        "collapsing app bar hides it and reclaims vertical height");
                    s.head.setApplicationsCollapsed(false);
                    LightPreview.layout(d);
                    check(s.applications.isVisible() && s.head.appHeight() > 0, "re-expanding app bar restores it");

                    // Quick filter pills
                    s.chrome.quickE.doClick(0);
                    check(s.queryText.getText().contains("level:ERROR"), "quick E pill sets level:ERROR");
                    s.chrome.quickJson.doClick(0);
                    check(s.queryText.getText().contains("is:json"), "quick JSON pill appends is:json");
                    s.chrome.quickE.doClick(0);
                    check(!s.queryText.getText().contains("level:ERROR") && s.queryText.getText().contains("is:json"),
                        "re-clicking E removes level:ERROR while keeping is:json");
                    s.queryText.setText("");

                    // Compact DetailPane metadata
                    s.chrome.details.select(rJson, s.editor.format);
                    String meta = s.chrome.details.metadata.getText();
                    check(meta.contains("时间：") && meta.contains("应用包名：com.example.drama") && meta.split("\n").length <= 6,
                        "compact metadata fits cleanly without bloated blank lines");

                    // NetworkCaptureView JSON editors & quick filters
                    d.workspace.showNetwork("capture");
                    NetworkWorkspace n = d.workspace.network;
                    n.flush.stop();
                    n.lab.eventLive.setSelected(false);
                    n.lab.issueLive.setSelected(false);
                    n.flows.add(flow);
                    n.flows.add(WorkspaceState.map("id", "f2", "time", 1796000001.0, "method", "GET", "url", "https://static.cdn.test/logo.png", "status", 200, "elapsedMs", 40, "responseBody", "binary"));
                    n.flowModel.fireTableDataChanged();
                    n.captureView.refreshDomains();
                    check(n.captureView.domainBox.getItemCount() == 3, "domain dropdown collects distinct hosts");
                    n.captureView.filterErrors.doClick(0);
                    check(n.flowTable.getRowCount() == 1, "4xx/5xx chip filters failed flows");
                    n.captureView.filterSlow.doClick(0);
                    check(n.flowTable.getRowCount() == 1, "slow chip filters >=1000ms flows");
                    n.captureView.filterJson.doClick(0);
                    check(n.flowTable.getRowCount() == 1, "JSON chip filters JSON flows");
                    n.captureView.filterAll.doClick(0);
                    check(n.flowTable.getRowCount() == 2, "all chip restores full list");
                    int flowRow = n.flowTable.convertRowIndexToView(0);
                    n.flowTable.setRowSelectionInterval(flowRow, flowRow);
                    n.selectFlow();
                    check(n.captureView.responseJsonEditor.text.getText().contains("\"error\""), "capture response uses ApiJsonEditor");

                    // AnalyticsView presets, rules collapse, and field diff table
                    d.workspace.showNetwork("analytics");
                    AnalyticsView av = n.lab.analyticsView;
                    n.lab.required.setText("pid\nsource=Mintegral");
                    n.lab.propertyPath.setText("info");
                    n.lab.analyticsPresets.put("激励视频", n.lab.eventConfig());
                    av.refreshPresets();
                    check(av.presetBox.getItemCount() == 2, "analytics preset listed");
                    av.toggleRules.doClick(0);
                    check(!av.configCard.isVisible() && av.toggleRules.getText().equals("展开规则"), "analytics rules panel collapses");
                    av.toggleRules.doClick(0);
                    check(av.configCard.isVisible() && av.toggleRules.getText().equals("收起规则"), "analytics rules panel expands");
                    List<Map<String, Object>> evRows = LabModel.events(
                        Collections.singletonList(WorkspaceState.map("time", 1796000000000L, "source", "AdStats",
                            "body", "onEvent(): AD_M_SHOW, info = {pid=home,source=OtherAds}")),
                        n.lab.eventConfig(), false);
                    av.setResults(evRows);
                    n.lab.eventTable.setRowSelectionInterval(0, 0);
                    check(av.diffModel.getRowCount() == 2 && "通过".equals(av.diffModel.getValueAt(0, 3)) && "值不符".equals(av.diffModel.getValueAt(1, 3)),
                        "analytics field diff table marks pass vs mismatch");
                    check(av.jsonEditor.text.getText().contains("OtherAds"), "analytics JSON viewer shows parsed payload");

                    // WebSocket JSON payload view
                    d.workspace.showNetwork("websocket");
                    n.lab.wsRows.add(WorkspaceState.map("time", 1796000000000L, "direction", "接收", "kind", "文本", "connection", "c1", "bytes", 24, "finished", true, "data", "{\"event\":\"ping\",\"seq\":7}"), 512);
                    n.lab.wsTable.setRowSelectionInterval(0, 0);
                    check(n.lab.wsJsonEditor.text.getText().contains("\"event\": \"ping\""), "WebSocket JSON viewer pretty-prints JSON frame payload");

                    // Cleanup
                    n.close();
                    for (Desktop.Session cur : d.sessions) { cur.footer.dispose(); cur.chrome.dispose(); cur.editor.disposeQueue(); cur.halt(false); }
                    d.messageTimer.stop(); d.work.shutdownNow(); d.logFilterWork.shutdownNow(); d.monitor.shutdownNow();
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            System.out.println("PASS UX upgrades: " + checks + " assertions");
            System.exit(0);
        } catch (Throwable ex) {
            ex.printStackTrace();
            System.exit(1);
        }
    }
}
