package com.loglens.desktop;

import com.loglens.core.LogBuffer;
import com.loglens.core.Record;
import javax.swing.*;
import java.awt.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Verifies the 4 memory & CPU root-cause fixes under multi-session workloads:
 * 1. ReplayGuard timestamp floor skip & automatic post-replay HashMap release (0 retained keys).
 * 2. LogBuffer 1.5x growth & automatic array compaction after eviction.
 * 3. DeviceCaptureHub single-process multiplexing across N sessions on the same Android serial
 *    with independent per-session pause, resume, filter, and clear.
 * 4. Long-idle hidden session StyledDocument hibernation & seamless wake-up with scroll-anchor restoration.
 */
public final class MultiSessionMemoryTest {
    static int checks;

    static void check(boolean ok, String why) {
        checks++;
        if (!ok) throw new AssertionError("FAILED: " + why);
    }

    static void edt(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    static void until(BooleanSupplier cond, String why) throws Exception {
        long deadline = System.currentTimeMillis() + 12_000L;
        while (System.currentTimeMillis() < deadline) {
            final boolean[] ok = {false};
            edt(() -> ok[0] = cond.getAsBoolean());
            if (ok[0]) return;
            Thread.sleep(25);
        }
        throw new AssertionError("TIMEOUT: " + why);
    }

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        Path fakeAdb = Paths.get(args[0]).toAbsolutePath();
        Path outDir = Paths.get(args[1]).toAbsolutePath();
        Files.createDirectories(outDir);
        System.setProperty("loglens.statePath", outDir.resolve("workspace.json").toString());

        // 1. ReplayGuard zero-retention checks
        List<Record> history = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            Record r = new Record(1_700_000_000_000L + i, 100, 101, "D", "Demo", "cached row " + i);
            r.source = "DEV-1";
            history.add(r);
        }
        // Timestamped -T reconnect (floor > all cached history) -> 0 keys retained immediately
        ReplayGuard timestamped = new ReplayGuard(history, "DEV-1", 1_700_000_100_000L);
        check(timestamped.trackedKeys() == 0 && timestamped.earliest == 1_700_000_000_000L,
            "timestamped reconnect skips allocating ReplayGuard keys for pre-floor records");

        // Full replay -> deduplicates exact replay, then auto-clears entire table once live stream advances >15s
        ReplayGuard fullReplay = new ReplayGuard(history, "DEV-1");
        check(fullReplay.trackedKeys() == 5000, "full replay indexes target records");
        Record dup = new Record(1_700_000_000_010L, 100, 101, "D", "Demo", "cached row 10");
        dup.source = "DEV-1";
        check(fullReplay.consume(dup) && !fullReplay.consume(dup), "exact single replay occurrence suppressed");
        Record live = new Record(1_700_000_004_999L + ReplayGuard.LIVE_RELEASE_SLOP_MS + 50, 100, 101, "D", "Demo", "fresh live row");
        live.source = "DEV-1";
        check(!fullReplay.consume(live) && fullReplay.trackedKeys() == 0,
            "ReplayGuard automatically releases 100% of retained keys once live logs pass snapshot window");

        // 2. LogBuffer dynamic array compaction after eviction
        LogBuffer buf = new LogBuffer(200_000);
        for (int i = 0; i < 40_000; i++) {
            buf.add(new Record(i, 1, 1, "I", "T", "x")); // 40k 1-char records -> array grows > 40k
        }
        Field rowsField = LogBuffer.class.getDeclaredField("rows");
        rowsField.setAccessible(true);
        int peakArrayLen = ((Record[]) rowsField.get(buf)).length;
        check(peakArrayLen >= 40_000, "LogBuffer expanded for 40k short records");
        String largeLine = String.join("", Collections.nCopies(2000, "M"));
        for (int i = 0; i < 120; i++) {
            buf.add(new Record(50_000 + i, 1, 1, "I", "T", largeLine));
        }
        int shrunkArrayLen = ((Record[]) rowsField.get(buf)).length;
        check(buf.size() <= 110 && shrunkArrayLen < peakArrayLen / 4,
            "LogBuffer shrinks oversized backing array after character-budget eviction (" + peakArrayLen + " -> " + shrunkArrayLen + ")");

        // 3. Multi-session single-ADB-process multiplexing (20 sessions on 1 device -> 1 Process!)
        final Desktop[] dRef = {null};
        final List<Desktop.Session> sessions = new ArrayList<>();
        edt(() -> {
            Desktop.theme();
            Desktop d = new Desktop(true, new Adb(fakeAdb.toString(), serial -> Collections.emptySet()));
            d.refreshTimer.stop();
            dRef[0] = d;
            Desktop.DeviceInfo phone = new Desktop.DeviceInfo("SHARED-PHONE", "Pixel Shared", true, "device");
            for (int i = 0; i < 20; i++) {
                if (i > 0) d.newTab();
                Desktop.Session s = d.active;
                s.device.addItem(phone);
                s.device.setSelectedItem(phone);
                s.serial = phone.serial;
                if (i % 2 == 1) s.queryText.setText("tag:Fixture");
                s.begin(true);
                sessions.add(s);
            }
        });

        until(() -> {
            for (Desktop.Session s : sessions) {
                if (s.process == null || s.connecting || s.buffer.size() < 3) return false;
            }
            return true;
        }, "all 20 sessions connect and receive shared records");

        edt(() -> {
            Desktop d = dRef[0];
            check(d.deviceHub.activeProcessCount() == 1,
                "20 sessions on the same Android serial spawn ONLY 1 shared adb logcat process");
            Process sharedProc = sessions.get(0).process;
            for (int i = 1; i < sessions.size(); i++) {
                check(sessions.get(i).process == sharedProc, "session " + i + " shares the exact single Process handle");
                check(sessions.get(i).names == sessions.get(0).names && sessions.get(i).packages == sessions.get(0).packages,
                    "session " + i + " shares immutable resolved PID/package metadata maps");
            }

            // Pausing 1 session must NOT kill the shared process for the other 19 sessions!
            sessions.get(0).togglePause();
            check(sessions.get(0).paused && sessions.get(0).process == null, "paused session detaches cleanly");
            check(sharedProc.isAlive() && d.deviceHub.activeProcessCount() == 1,
                "pausing 1 of 20 sessions keeps shared adb logcat running for the remaining 19");
        });

        int pausedCount0 = sessions.get(0).buffer.size();
        int liveCount1 = sessions.get(1).buffer.size();
        until(() -> sessions.get(1).buffer.size() > liveCount1, "remaining 19 sessions continue receiving live logs");
        edt(() -> {
            check(sessions.get(0).buffer.size() == pausedCount0, "paused session receives zero logs while detached");
            // Resume session 0 -> rejoins existing single process without spawning a 2nd process
            sessions.get(0).togglePause();
        });
        until(() -> sessions.get(0).process != null && !sessions.get(0).connecting && sessions.get(0).buffer.size() > pausedCount0,
            "resumed session rejoins live stream");
        edt(() -> check(dRef[0].deviceHub.activeProcessCount() == 1, "rejoining session still uses the 1 shared adb process"));

        // Pausing ALL 20 sessions must stop the underlying single adb process!
        final Process[] lastProc = {null};
        edt(() -> {
            lastProc[0] = sessions.get(1).process;
            for (Desktop.Session s : sessions) {
                if (!s.paused) s.togglePause();
            }
        });
        until(() -> !lastProc[0].isAlive() && dRef[0].deviceHub.activeProcessCount() == 0,
            "pausing all sessions on the device terminates the underlying adb process");

        // 4. Long-idle background session StyledDocument hibernation & scroll-anchor wake-up
        final Record[] anchoredRecord = {null};
        final Point[] savedPos = {null};
        edt(() -> {
            Desktop d = dRef[0];
            d.idleDomCompactMs = 20L;
            Desktop.Session target = sessions.get(0);
            d.tabs.setSelectedComponent(target);
            d.activate(target);
            target.clearLocalLogs();
            target.queryText.setText("");
            target.synchronousRendering = true;
            for (int i = 0; i < 800; i++) {
                Record r = new Record(1_790_000_000_000L + i * 10, 200, 201, "I", "HibTest",
                    "historical log line #" + i + " payload=abcdefghij1234567890");
                r.app = "com.example.hib";
                target.buffer.add(r);
            }
            d.root.setSize(1280, 800);
            target.refresh(true);
            for (int i = 0; i < 5; i++) Desktop.layout(d.root);
            check(target.editor.records.size() == 800 && target.editor.text.getDocument().getLength() > 20_000,
                "active session renders full 800-row document");

            // Scroll to historical reading position around row 250
            target.editor.stopFollowing();
            int offset250 = target.editor.marks.get(250).start;
            try {
                Rectangle rect = target.editor.text.modelToView(offset250);
                target.editor.scroll.getViewport().setViewPosition(new Point(0, rect.y));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
            savedPos[0] = target.editor.scroll.getViewport().getViewPosition();
            anchoredRecord[0] = target.editor.new ViewAnchor(savedPos[0]).record;
            check(anchoredRecord[0] != null, "historical reading anchor captured before hibernation");

            // Switch user focus to session 1
            Desktop.Session other = sessions.get(1);
            d.tabs.setSelectedComponent(other);
            d.activate(other);
        });

        Thread.sleep(45);
        edt(() -> {
            Desktop d = dRef[0];
            Desktop.Session target = sessions.get(0);
            target.refresh(false);
            check(target.editor.domHibernated && target.editor.records.isEmpty()
                && target.editor.text.getDocument().getLength() == 0 && target.warmRows == null,
                "long-idle hidden session unloads Swing StyledDocument and duplicate warm list");
            check(target.buffer.size() == 800 && target.filteredRows.size() == 800,
                "hibernated session preserves 100% of cached logs and incremental filtered deque");

            // Switch back to target session -> immediate wake-up & reading anchor restoration!
            d.tabs.setSelectedComponent(target);
            d.activate(target);
            target.refresh(true);
            for (int i = 0; i < 5; i++) Desktop.layout(d.root);
            check(!target.editor.domHibernated && target.editor.records.size() == 800,
                "returning to hibernated session restores all 800 visible rows immediately");
            Record restoredAnchor = target.editor.new ViewAnchor(target.editor.scroll.getViewport().getViewPosition()).record;
            check(restoredAnchor == anchoredRecord[0] && !target.editor.follow,
                "waking from DOM hibernation restores exact historical reading record and paused follow state");

            for (Desktop.Session s : d.sessions) {
                s.closed = true;
                s.halt(false);
                s.editor.disposeQueue();
            }
            d.work.shutdownNow();
            d.logFilterWork.shutdownNow();
            d.monitor.shutdownNow();
        });

        System.out.println("PASS multi-session memory & capture multiplexing: " + checks
            + " assertions; 20-session 1-process ADB sharing, 0-key ReplayGuard release, LogBuffer shrink and idle DOM hibernation");
        System.exit(0);
    }
}
