package com.loglens.desktop;

import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Verifies the bottom resizable detail overlay and embedded JSON tool parity. */
public final class DetailOverlayJsonTest {
    static int checks;
    static void check(boolean ok, String why) {
        checks++;
        if (!ok) throw new AssertionError(why);
    }

    public static void main(String[] args) {
        try {
            Path out = Paths.get(args[0]).toAbsolutePath();
            Files.createDirectories(out);
            System.setProperty("loglens.statePath", out.resolve("workspace.json").toString());

            // 1. Extractor unit checks
            String pureJson = "{\"result_code\":200,\"configuredWithdrawMode\":\"REAL\",\"status\":\"PROCESSING\",\"amount\":10,\"currency\":\"IDR\",\"short_drama_tasks\":[{\"task_code\":\"digit_card_round5\",\"enabled\":true,\"daily_max_count\":6},{\"task_code\":\"tomorrow_reward\",\"enabled\":true,\"available_play_codes\":[\"activity_card_match\",\"activity_lucky_slots\"]}]}";
            LogJsonExtractor.Result r1 = LogJsonExtractor.extract(pureJson);
            check(r1.hasJson() && r1.segments.size() == 1 && r1.segments.get(0).prefix.isEmpty(), "pure JSON extracted cleanly");

            String mixedNested = "HTTP 200 POST /v2/reward/claim elapsed=142ms body={\"code\":0,\"reward\":{\"id\":\"coin_2588\",\"bonus\":true},\"extra_payload\":\"{\\\"source\\\":\\\"Mintegral\\\",\\\"ecpm\\\":1.3013,\\\"is_union\\\":false}\"}";
            LogJsonExtractor.Result r2 = LogJsonExtractor.extract(mixedNested);
            check(r2.hasJson() && r2.segments.size() == 1 && r2.segments.get(0).prefix.contains("POST /v2/reward/claim"), "prefixed embedded JSON extracted with context");
            JsonStructure nestedStructure = new JsonStructure(r2.segments.get(0).raw);
            List<JsonStructure.Node> nestedNodes = LogJsonExtractor.nestedJsonNodes(nestedStructure, 10);
            check(nestedNodes.size() == 1 && "extra_payload".equals(nestedNodes.get(0).key), "stringified nested JSON field detected");

            String multiJson = "onEvent(): AD_M_SHOW\nrequest={\"slot\":\"reward_01\",\"timeoutMs\":5000}\nresponse={\"filled\":true,\"ecpm\":1.3013}";
            LogJsonExtractor.Result r3 = LogJsonExtractor.extract(multiJson);
            check(r3.hasJson() && r3.segments.size() == 2, "multiple JSON segments extracted from one log");

            String plainStack = "FATAL EXCEPTION: main\njava.lang.IllegalStateException: dialog dismissed\n\tat com.example.App.run(App.kt:42)";
            LogJsonExtractor.Result r4 = LogJsonExtractor.extract(plainStack);
            check(!r4.hasJson() && !r4.isMalformed(), "plain stacktrace has no false JSON positive");

            LogJsonExtractor.Result r4b = LogJsonExtractor.extract("14:40:53.021[100] doReceive : - java.net.SocketException: Connection reset\n    at java.net.SocketInputStream.read(SocketInputStream.java:191)");
            check(!r4b.hasJson() && !r4b.isMalformed(), "embedded bracketed number [100] in stacktrace stays raw log");

            LogJsonExtractor.Result r4c = LogJsonExtractor.extract("[MainThread] Socket disconnected, flags=[0, 1], extras={}");
            check(!r4c.hasJson() && !r4c.isMalformed(), "bracketed prefix tag, numeric array and empty braces stay raw log");

            LogJsonExtractor.Result r4d = LogJsonExtractor.extract("{source=Mintegral, ecpm=1.3013, is_union=false}");
            check(!r4d.hasJson() && !r4d.isMalformed(), "Java Map.toString() does not trigger malformed JSON");

            String malformedJson = "{\"result_code\":200,\"status\":\"PROCESSING\",\"name\":\"unclosed";
            LogJsonExtractor.Result r5 = LogJsonExtractor.extract(malformedJson);
            check(!r5.hasJson() && r5.isMalformed() && r5.malformedError != null, "malformed JSON reports diagnostic error");

            String wrappedStringJson = "\"{\\\"wrapped\\\":true,\\\"count\\\":3}\"";
            LogJsonExtractor.Result r6 = LogJsonExtractor.extract(wrappedStringJson);
            check(r6.hasJson() && r6.segments.get(0).raw.contains("\"wrapped\":true"), "JSON-string-wrapped JSON unwrapped");

            // 2. Real Swing bottom overlay + JSON tool interaction + rendered previews
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Desktop.theme();
                    Desktop d = new Desktop(true);
                    d.refreshTimer.stop();
                    Desktop.Session s = d.active;
                    d.tabs.setTitleAt(0, "ShortDramaApi");
                    s.queryText.setText("tag:MD.ShortDramaApi tag:AdStats tag:AndroidRuntime");

                    Record rowPure = new Record(1796383527247L, 18422, 18496, "I", "MD.ShortDramaApi", pureJson);
                    rowPure.app = "com.reels.cash.monidrama";
                    Record rowMixed = new Record(1796383529018L, 18422, 18510, "D", "MD.ShortDramaApi", mixedNested);
                    rowMixed.app = "com.reels.cash.monidrama";
                    Record rowMulti = new Record(1796383531504L, 18422, 18521, "I", "AdStats", multiJson);
                    rowMulti.app = "com.reels.cash.monidrama";
                    Record rowPlain = new Record(1796383534112L, 18422, 18422, "E", "AndroidRuntime", plainStack);
                    rowPlain.app = "com.reels.cash.monidrama";
                    Record rowBroken = new Record(1796383536890L, 18422, 18530, "W", "MD.ShortDramaApi", malformedJson);
                    rowBroken.app = "com.reels.cash.monidrama";

                    for (Record r : Arrays.asList(rowPure, rowMixed, rowMulti, rowPlain, rowBroken)) s.buffer.add(r);
                    s.refresh();
                    d.root.setSize(1600, 940);
                    LightPreview.layout(d);

                    // Select pure JSON log -> bottom overlay opens automatically in JSON view
                    int editorFullWidth = s.editor.getWidth();
                    int editorFullHeight = s.editor.getHeight();
                    s.editor.text.setCaretPosition(s.editor.marks.get(0).body + 4);
                    s.editor.onDetails.run();
                    LightPreview.layout(d);

                    DetailPane pane = s.chrome.details;
                    check(pane.isVisible(), "bottom detail overlay opens on log selection");
                    check(pane.getWidth() == editorFullWidth, "overlay spans full session width");
                    check(pane.getY() + pane.getHeight() == s.chrome.getHeight(), "overlay is anchored to session bottom");
                    check(s.editor.getWidth() == editorFullWidth && s.editor.getHeight() == editorFullHeight, "log editor keeps full width and height with zero reflow");
                    check("json".equals(pane.viewMode()), "pure JSON log defaults to JSON view");
                    check(pane.jsonEditor.text.getText().contains("\n  \"result_code\": 200"), "JSON view pretty-prints the log JSON");
                    check(pane.body.getText().equals(pureJson), "raw body remains completely untouched");
                    check(pane.resizeHandle.getCursor().getType() == Cursor.N_RESIZE_CURSOR, "top handle uses vertical resize cursor");

                    // Resize height via setDetailHeight & clamp bounds
                    s.chrome.setDetailHeight(430, false);
                    LightPreview.layout(d);
                    check(pane.getHeight() == 430, "overlay height updates to 430px");
                    s.chrome.setDetailHeight(9999, false);
                    LightPreview.layout(d);
                    check(pane.getHeight() <= s.chrome.getHeight() - 64, "overlay height clamps below top leave-room limit");
                    s.chrome.setDetailHeight(10, false);
                    LightPreview.layout(d);
                    check(pane.getHeight() >= 110, "overlay height clamps above minimum limit");
                    s.chrome.setDetailHeight(390, false);
                    LightPreview.layout(d);

                    // Expand / restore toggle
                    s.chrome.toggleDetailExpand();
                    LightPreview.layout(d);
                    check(s.chrome.detailExpanded && pane.getHeight() > 450, "expand button enlarges overlay");
                    s.chrome.toggleDetailExpand();
                    LightPreview.layout(d);
                    check(!s.chrome.detailExpanded && pane.getHeight() == 390, "restore button returns previous overlay height");

                    // Persist & restore detailHeight in workspace.json
                    WorkspaceState.save(d);
                    Desktop restored = new Desktop(true);
                    restored.refreshTimer.stop();
                    restored.sessions.clear();
                    restored.tabs.removeAll();
                    check(WorkspaceState.load(restored) && restored.active.chrome.detailHeight == 390, "custom overlay height persists across restart");
                    NavigationProjectsTest.stop(restored);

                    // JSON tool parity: Find, Fold, Tree, Table, Copy JSON
                    pane.jsonEditor.showFind();
                    pane.jsonEditor.findText.setText("digit_card_round5");
                    check(pane.jsonEditor.findHits.size() == 1, "inline JSON find locates match");
                    pane.jsonEditor.hideFind();

                    pane.jsonEditor.features.ensure();
                    check(pane.jsonEditor.features.model != null, "JSON structure parsed");
                    List<JsonStructure.Node> hits = pane.jsonEditor.features.model.query("$.short_drama_tasks[*].task_code");
                    check(hits.size() == 2, "JSONPath queries nested array fields");

                    LightPreview.layout(d);
                    LightPreview.paint(d.root, out.resolve("overlay-json-text.png").toFile(), null);

                    pane.viewTree.doClick();
                    LightPreview.layout(d);
                    check("tree".equals(pane.jsonEditor.features.mode), "tree view switches cleanly");
                    LightPreview.paint(d.root, out.resolve("overlay-json-tree.png").toFile(), null);

                    pane.viewTable.doClick();
                    LightPreview.layout(d);
                    check("table".equals(pane.jsonEditor.features.mode) && pane.jsonEditor.features.rows.getRowCount() > 0, "table view populates rows");

                    pane.viewText.doClick();
                    pane.foldAllBtn.doClick();
                    check(!pane.jsonEditor.features.collapsed.isEmpty(), "fold all collapses nested JSON blocks");
                    pane.expandAllBtn.doClick();
                    check(pane.jsonEditor.features.collapsed.isEmpty(), "expand all restores blocks");

                    final String[] copied = {null};
                    pane.copyText = val -> copied[0] = val;
                    pane.copyJson.doClick();
                    check(copied[0] != null && copied[0].contains("\"result_code\": 200") && pane.isVisible(), "copy JSON copies formatted JSON without unexpectedly losing view");

                    // Mixed log with nested stringified JSON
                    s.editor.text.setCaretPosition(s.editor.marks.get(1).body + 4);
                    LightPreview.layout(d);
                    check("json".equals(pane.viewMode()) && pane.extractContextBar.isVisible() && pane.nestedJsonBtn.isVisible(),
                        "mixed log shows prefix context bar and nested JSON button");

                    // Multi-segment JSON log
                    s.editor.text.setCaretPosition(s.editor.marks.get(2).body + 4);
                    LightPreview.layout(d);
                    check(pane.segmentBox.isVisible() && pane.segmentBox.getItemCount() == 2, "multi-segment JSON shows selector with 2 items");
                    pane.segmentBox.setSelectedIndex(1);
                    check(pane.jsonEditor.text.getText().contains("\"filled\": true"), "switching JSON segment updates editor");

                    // Plain stacktrace log -> defaults to raw view
                    s.editor.text.setCaretPosition(s.editor.marks.get(3).body + 4);
                    LightPreview.layout(d);
                    check("raw".equals(pane.viewMode()) && pane.body.getText().equals(plainStack), "plain stacktrace defaults to raw view");

                    // Malformed JSON log -> shows diagnostic banner
                    s.editor.text.setCaretPosition(s.editor.marks.get(4).body + 4);
                    LightPreview.layout(d);
                    check("json".equals(pane.viewMode()) && pane.malformedBar.isVisible(), "malformed JSON shows diagnostic error banner");

                    // Open extracted JSON in standalone JSON Editor tool
                    s.editor.text.setCaretPosition(s.editor.marks.get(0).body + 4);
                    LightPreview.layout(d);
                    pane.openInJsonTool.doClick();
                    check(d.workspace.network != null && d.workspace.network.isVisible() && "jsoneditor".equals(d.workspace.network.page),
                        "open in JSON editor navigates to jsoneditor");
                    check(d.workspace.network.jsonEditor.current().source.getText().contains("\"result_code\": 200"),
                        "JSON editor tab receives extracted JSON");

                    // Narrow window layout preview
                    d.workspace.showLogs();
                    d.root.setSize(820, 760);
                    LightPreview.layout(d);
                    check(pane.isVisible() && !pane.metaColumn.isVisible(), "narrow window keeps bottom JSON overlay visible and auto-collapses left metadata column");
                    LightPreview.paint(d.root, out.resolve("overlay-narrow.png").toFile(), null);

                    NavigationProjectsTest.stop(d);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            Files.write(out.resolve("validation.json"), ("{\"result\":\"PASS\",\"assertions\":" + checks + "}").getBytes(StandardCharsets.UTF_8));
            System.out.println("PASS bottom detail overlay & JSON tool: " + checks + " assertions");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
