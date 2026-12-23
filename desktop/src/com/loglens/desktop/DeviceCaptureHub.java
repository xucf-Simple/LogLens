package com.loglens.desktop;

import com.loglens.core.LogBuffer;
import com.loglens.core.ProtoPump;
import com.loglens.core.Record;
import com.loglens.core.StreamPump;
import javax.swing.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Multiplexes a single {@code adb logcat} transport and a single 3-second {@code ps/package/jdwp}
 * resolver per connected Android serial across all open sessions watching that device.
 * Each session retains completely independent filtering, buffer retention, pause/resume, and local clear.
 */
final class DeviceCaptureHub {
    static final int SHARED_BACKLOG_CHARS = 8 * 1024 * 1024;

    private final Desktop owner;
    private final Map<String, Channel> channels = new ConcurrentHashMap<>();

    DeviceCaptureHub(Desktop owner) {
        this.owner = owner;
    }

    private Channel channel(String serial) {
        return channels.computeIfAbsent(serial, Channel::new);
    }

    int activeProcessCount() {
        int count = 0;
        for (Channel ch : channels.values()) {
            synchronized (ch) {
                if (ch.process != null && ch.process.isAlive()) count++;
            }
        }
        return count;
    }

    void subscribe(
        Desktop.Session session,
        Desktop.DeviceInfo selected,
        long sessionEpoch,
        boolean reset,
        long resumeSince,
        long sinceClear
    ) {
        final String target = selected.serial;
        final List<Record> snapshot = reset ? Collections.emptyList() : session.buffer.snapshot();
        final Channel ch = channel(target);

        boolean needClockProbe = false;
        long probeStreamEpoch = 0;

        synchronized (ch) {
            Sub sub = new Sub(session, sessionEpoch, resumeSince, sinceClear, snapshot);
            ch.subs.put(session, sub);
            ch.label = selected.label;

            if (!ch.connecting && ch.process == null) {
                ch.connecting = true;
                final long streamEpoch = ++ch.streamEpoch;
                ch.recentBacklog.clear();
                owner.work.submit(() -> runStream(ch, streamEpoch, selected));
                return;
            }

            if (ch.connecting) {
                // Stream startup is already in flight and will initialize all pending subscribers atomically.
                return;
            }

            // Stream is already live!
            if (sinceClear != 0 && !ch.clockOffsetKnown) {
                needClockProbe = true;
                probeStreamEpoch = ch.streamEpoch;
            } else {
                long floor = sinceClear == 0 ? Long.MIN_VALUE : (sinceClear + ch.clockOffsetMs);
                activateSubscriberOnLiveChannel(ch, sub, floor);
                return;
            }
        }

        if (needClockProbe) {
            final long expectedStreamEpoch = probeStreamEpoch;
            owner.work.submit(() -> {
                try {
                    long deviceBoundary = CaptureStart.android(owner.adb, target, sinceClear);
                    synchronized (ch) {
                        if (ch.streamEpoch != expectedStreamEpoch || ch.process == null) return;
                        ch.clockOffsetMs = deviceBoundary - sinceClear;
                        ch.clockOffsetKnown = true;
                        Sub sub = ch.subs.get(session);
                        if (sub != null && sub.sessionEpoch == sessionEpoch && !sub.initialized) {
                            activateSubscriberOnLiveChannel(ch, sub, deviceBoundary);
                        }
                    }
                } catch (Exception error) {
                    synchronized (ch) {
                        Sub sub = ch.subs.get(session);
                        if (sub != null && sub.sessionEpoch == sessionEpoch) {
                            ch.subs.remove(session);
                            synchronized (session) {
                                if (session.generation == sessionEpoch) {
                                    session.connecting = false;
                                    session.process = null;
                                }
                            }
                            session.message("采集失败：" + error.getMessage() + " · 设备可用后将重试");
                        }
                    }
                }
            });
        }
    }

    private void activateSubscriberOnLiveChannel(Channel ch, Sub sub, long clearFloor) {
        initSub(ch.serial, sub, clearFloor);
        Desktop.Session s = sub.session;
        synchronized (s) {
            if (s.generation != sub.sessionEpoch || s.closed) {
                ch.subs.remove(s);
                return;
            }
            s.api = ch.api;
            s.names = ch.names;
            s.packages = ch.packages;
            s.jdwp = ch.jdwp;
            s.recordSupported = ch.recordSupported;
            s.protoDisabled = ch.protoDisabled;
            s.process = ch.process;
            s.captureStarted = true;
            s.connecting = false;
        }
        final Map<String, Object> devMap = ch.sourceDevice;
        final String msg = "已连接 · " + ch.label + " · Android " + ch.release + ", API " + ch.api;
        final String ver = "Android " + ch.release + ", API " + ch.api;
        final long sEpoch = sub.sessionEpoch;
        SwingUtilities.invokeLater(() -> {
            if (s.generation == sEpoch && !s.closed) {
                s.sourceDevice = new LinkedHashMap<>(devMap);
                s.message(msg);
                s.deviceRenderer.version(ch.serial, ver);
                s.device.repaint();
            }
        });
        // If joining session requested full history (sinceClear == 0), replay shared recent backlog immediately
        if (sub.hostSinceClear == 0) {
            for (Record cached : ch.recentBacklog.snapshot()) {
                deliverToSub(sub, cached);
            }
        }
    }

    /**
     * Unsubscribes {@code session} from any managed Android device stream.
     * @return {@code true} if managed by this hub (stopping underlying adb process only when last subscriber leaves),
     *         or {@code false} if the session was not subscribed here (e.g., iOS capture).
     */
    boolean unsubscribe(Desktop.Session session) {
        boolean found = false;
        for (Channel ch : channels.values()) {
            Process toStop = null;
            synchronized (ch) {
                Sub removed = ch.subs.remove(session);
                if (removed != null) {
                    found = true;
                    removed.clearMemory();
                    if (ch.subs.isEmpty()) {
                        ch.streamEpoch++;
                        ch.connecting = false;
                        toStop = ch.process;
                        ch.process = null;
                    }
                }
            }
            if (toStop != null) {
                toStop.destroyForcibly();
            }
        }
        return found;
    }

    /** Stops the shared logcat process on {@code serial} prior to {@code adb shell logcat -c} so all wanting sessions resume cleanly afterward. */
    void prepareDeviceClear(String serial) {
        Channel ch = channels.get(serial);
        if (ch == null) return;
        Process toStop;
        List<Sub> displaced;
        synchronized (ch) {
            ch.streamEpoch++;
            ch.connecting = false;
            toStop = ch.process;
            ch.process = null;
            ch.recentBacklog.clear();
            displaced = new ArrayList<>(ch.subs.values());
            ch.subs.clear();
        }
        for (Sub sub : displaced) {
            sub.clearMemory();
            synchronized (sub.session) {
                if (sub.session.generation == sub.sessionEpoch) {
                    sub.session.process = null;
                    sub.session.connecting = false;
                }
            }
        }
        if (toStop != null) {
            toStop.destroyForcibly();
        }
    }

    void pollResolveIfDue(String serial) {
        if (serial == null || serial.isEmpty() || serial.startsWith("ios:")) return;
        Channel ch = channels.get(serial);
        if (ch == null) return;
        final long streamEpoch;
        synchronized (ch) {
            if (ch.process == null || ch.subs.isEmpty() || ch.resolving) return;
            long now = System.currentTimeMillis();
            if (now - ch.lastResolve <= 3000) return;
            ch.resolving = true;
            ch.lastResolve = now;
            streamEpoch = ch.streamEpoch;
        }
        owner.work.submit(() -> {
            try {
                resolveInternal(ch, streamEpoch, true);
            } catch (Exception ignored) {
            } finally {
                synchronized (ch) {
                    ch.resolving = false;
                }
            }
        });
    }

    private void runStream(Channel ch, long streamEpoch, Desktop.DeviceInfo selected) {
        final String target = ch.serial;
        Process p = null;
        try {
            String sdk = owner.adb.exec("-s", target, "shell", "getprop", "ro.build.version.sdk").trim();
            int api = Integer.parseInt(sdk);
            String release = owner.adb.exec("-s", target, "shell", "getprop", "ro.build.version.release").trim();
            String manufacturer = owner.adb.exec("-s", target, "shell", "getprop", "ro.product.manufacturer").trim();

            Map<String, Object> info = new LinkedHashMap<>();
            info.put("serialNumber", target);
            info.put("isOnline", true);
            info.put("release", release);
            info.put("model", selected.label);
            info.put("manufacturer", manufacturer);
            Map<String, Object> apiInfo = new LinkedHashMap<>();
            apiInfo.put("majorVersion", api);
            apiInfo.put("minorVersion", 0);
            info.put("apiLevel", apiInfo);
            info.put("featureLevel", api);
            info.put("type", "HANDHELD");
            Map<String, Object> id = new LinkedHashMap<>();
            id.put("pluginId", "loglens-adb");
            id.put("isTemplate", false);
            id.put("identifier", target);
            info.put("deviceId", id);
            Map<String, Object> serialized = new LinkedHashMap<>();
            serialized.put("physicalDevice", info);

            boolean protoDisabled;
            List<Sub> snapshotSubs;
            synchronized (ch) {
                if (streamEpoch != ch.streamEpoch || ch.subs.isEmpty()) return;
                ch.api = api;
                ch.release = release;
                ch.label = selected.label;
                ch.sourceDevice = Collections.unmodifiableMap(serialized);
                protoDisabled = ch.protoDisabled;
                snapshotSubs = new ArrayList<>(ch.subs.values());
            }

            for (Sub sub : snapshotSubs) {
                final Desktop.Session s = sub.session;
                final long sEpoch = sub.sessionEpoch;
                s.api = api;
                SwingUtilities.invokeLater(() -> {
                    if (s.generation == sEpoch && !s.closed) {
                        s.sourceDevice = new LinkedHashMap<>(serialized);
                        s.message("已连接 · " + selected.label + " · Android " + release + ", API " + api);
                        s.deviceRenderer.version(target, "Android " + release + ", API " + api);
                        s.device.repaint();
                    }
                });
            }

            resolveInternal(ch, streamEpoch, false);

            // Inspect current subscribers' sinceClear requirements
            boolean anyWantsFullHistory = false;
            long minNonZeroHostSince = Long.MAX_VALUE;
            synchronized (ch) {
                if (streamEpoch != ch.streamEpoch || ch.subs.isEmpty()) return;
                for (Sub sub : ch.subs.values()) {
                    if (sub.hostSinceClear == 0) anyWantsFullHistory = true;
                    else minNonZeroHostSince = Math.min(minNonZeroHostSince, sub.hostSinceClear);
                }
            }

            long anchoredDeviceFloor = Long.MIN_VALUE;
            if (minNonZeroHostSince != Long.MAX_VALUE) {
                anchoredDeviceFloor = CaptureStart.android(owner.adb, target, minNonZeroHostSince);
                synchronized (ch) {
                    ch.clockOffsetMs = anchoredDeviceFloor - minNonZeroHostSince;
                    ch.clockOffsetKnown = true;
                }
            }

            boolean proto = api >= 36 && !protoDisabled;
            List<String> args = new ArrayList<>(Arrays.asList("-s", target, proto ? "exec-out" : "shell", "logcat"));
            if (proto) {
                args.add("--proto");
            } else {
                args.addAll(Arrays.asList("-v", "long"));
                if (api >= 24) args.addAll(Arrays.asList("-v", "epoch"));
            }
            if (!anyWantsFullHistory && anchoredDeviceFloor != Long.MIN_VALUE) {
                args.addAll(Arrays.asList("-T", CaptureStart.argument(anchoredDeviceFloor)));
            }

            synchronized (ch) {
                if (streamEpoch != ch.streamEpoch || ch.subs.isEmpty()) return;
                p = owner.adb.start(args.toArray(new String[0]));
                ch.process = p;
                ch.connecting = false;
                ch.lastResolve = System.currentTimeMillis();

                Iterator<Map.Entry<Desktop.Session, Sub>> it = ch.subs.entrySet().iterator();
                while (it.hasNext()) {
                    Sub sub = it.next().getValue();
                    Desktop.Session s = sub.session;
                    synchronized (s) {
                        if (s.generation != sub.sessionEpoch || s.closed) {
                            sub.clearMemory();
                            it.remove();
                            continue;
                        }
                        long subFloor = sub.hostSinceClear == 0
                            ? Long.MIN_VALUE
                            : (sub.hostSinceClear == minNonZeroHostSince ? anchoredDeviceFloor : sub.hostSinceClear + ch.clockOffsetMs);
                        initSub(target, sub, subFloor);
                        s.api = ch.api;
                        s.names = ch.names;
                        s.packages = ch.packages;
                        s.jdwp = ch.jdwp;
                        s.recordSupported = ch.recordSupported;
                        s.process = p;
                        s.captureStarted = true;
                        s.connecting = false;
                    }
                }
                if (ch.subs.isEmpty()) {
                    ch.process = null;
                    p.destroyForcibly();
                    return;
                }
            }

            java.util.function.Consumer<Record> receive = r -> {
                Map<Integer, String[]> currentNames = ch.names;
                String[] map = currentNames.get(r.pid);
                if (map != null) {
                    if (r.process.startsWith("pid-")) r.process = map[0];
                    r.app = map[1].isEmpty() ? r.process : map[1];
                }
                if (r.app.isEmpty()) r.app = r.process;
                r.source = target;

                List<Sub> targets;
                synchronized (ch) {
                    if (streamEpoch != ch.streamEpoch || ch.subs.isEmpty()) return;
                    ch.recentBacklog.add(r);
                    targets = new ArrayList<>(ch.subs.values());
                }
                for (Sub sub : targets) {
                    deliverToSub(sub, r);
                }
            };

            if (proto) {
                try {
                    ProtoPump.read(p.getInputStream(), receive);
                } catch (IOException error) {
                    synchronized (ch) {
                        if (streamEpoch == ch.streamEpoch) {
                            ch.protoDisabled = true;
                            for (Sub sub : ch.subs.values()) sub.session.protoDisabled = true;
                        }
                    }
                    throw error;
                }
            } else {
                StreamPump.read(p.getInputStream(), receive);
            }

            List<Sub> endedSubs = null;
            int exitCode = 0;
            synchronized (ch) {
                if (streamEpoch == ch.streamEpoch) {
                    endedSubs = new ArrayList<>(ch.subs.values());
                }
            }
            if (endedSubs != null) {
                exitCode = p.waitFor();
                for (Sub sub : endedSubs) {
                    if (sub.session.generation == sub.sessionEpoch) {
                        sub.session.message("日志连接已断开（" + exitCode + "），等待重新连接");
                    }
                }
            }
        } catch (Exception e) {
            List<Sub> failedSubs = null;
            synchronized (ch) {
                if (streamEpoch == ch.streamEpoch) {
                    failedSubs = new ArrayList<>(ch.subs.values());
                }
            }
            if (failedSubs != null) {
                for (Sub sub : failedSubs) {
                    if (sub.session.generation == sub.sessionEpoch) {
                        sub.session.message("采集失败：" + e.getMessage() + " · 设备可用后将重试");
                    }
                }
            }
        } finally {
            if (p != null) p.destroyForcibly();
            synchronized (ch) {
                if (streamEpoch == ch.streamEpoch) {
                    ch.process = null;
                    ch.connecting = false;
                    for (Sub sub : ch.subs.values()) {
                        sub.clearMemory();
                        synchronized (sub.session) {
                            if (sub.session.generation == sub.sessionEpoch) {
                                sub.session.process = null;
                                sub.session.connecting = false;
                            }
                        }
                    }
                    ch.subs.clear();
                }
            }
        }
    }

    private static void initSub(String target, Sub sub, long clearFloor) {
        List<Record> snap = sub.preSnapshot;
        sub.preSnapshot = null;
        sub.clearFloor = clearFloor;
        ReplayGuard guard = new ReplayGuard(snap == null ? Collections.emptyList() : snap, target, clearFloor);
        sub.replayFloor = guard.earliest;
        sub.replayGuard = guard;
        sub.initialized = true;
    }

    private static void deliverToSub(Sub sub, Record r) {
        if (!sub.initialized) return;
        if (sub.hostResumeSince != 0 && r.system && "LogLens".equals(r.tag) && r.message.startsWith("--------- ")) return;
        if (r.time < sub.clearFloor || (sub.hostResumeSince == 0 && !r.system && r.time < sub.replayFloor)) return;
        ReplayGuard guard = sub.replayGuard;
        if (guard != null && guard.consume(r)) return;
        sub.session.appendCaptured(r, sub.sessionEpoch);
    }

    private void resolveInternal(Channel ch, long streamEpoch, boolean emitEvents) throws IOException {
        final String target = ch.serial;
        String ps = owner.adb.exec("-s", target, "shell", "ps", "-A", "-o", "PID,NAME");
        Set<String> known = new HashSet<>();
        for (String line : owner.adb.exec("-s", target, "shell", "cmd", "package", "list", "packages").split("\\r?\\n")) {
            if (line.startsWith("package:")) known.add(line.substring(8).trim());
        }
        Map<Integer, String[]> next = new HashMap<>();
        for (String line : ps.split("\\r?\\n")) {
            String[] fields = line.trim().split("\\s+");
            if (fields.length < 2) continue;
            try {
                int pid = Integer.parseInt(fields[0]);
                String name = fields[fields.length - 1], base = name.split(":")[0];
                next.put(pid, new String[]{name, known.contains(base) ? base : ""});
            } catch (NumberFormatException ignored) {}
        }
        Set<Integer> tracked = Collections.emptySet();
        try { tracked = Collections.unmodifiableSet(new HashSet<>(owner.adb.jdwp(target))); } catch (Exception ignored) {}

        boolean recSupported = ch.recordSupported;
        if (!recSupported && ch.api >= 19) {
            try {
                recSupported = owner.adb.exec("-s", target, "shell", "ls", "/system/bin/screenrecord")
                    .trim().equals("/system/bin/screenrecord");
            } catch (Exception ignored) {}
        }

        Map<Integer, String[]> sharedNames = Collections.unmodifiableMap(next);
        Set<String> sharedPackages = Collections.unmodifiableSet(known);

        List<Record> eventsToEmit = null;
        List<Sub> activeSubs;
        synchronized (ch) {
            if (streamEpoch != ch.streamEpoch) return;
            if (emitEvents && !ch.names.isEmpty()) {
                eventsToEmit = new ArrayList<>();
                long now = System.currentTimeMillis();
                for (Map.Entry<Integer, String[]> old : ch.names.entrySet()) {
                    if (!sharedNames.containsKey(old.getKey()) && !old.getValue()[1].isEmpty()) {
                        eventsToEmit.add(buildProcessMarker(now, "进程已结束", old.getKey(), old.getValue(), target));
                    }
                }
                for (Map.Entry<Integer, String[]> fresh : sharedNames.entrySet()) {
                    if (!ch.names.containsKey(fresh.getKey()) && !fresh.getValue()[1].isEmpty()) {
                        eventsToEmit.add(buildProcessMarker(now, "进程已启动", fresh.getKey(), fresh.getValue(), target));
                    }
                }
            }
            ch.names = sharedNames;
            ch.packages = sharedPackages;
            ch.jdwp = tracked;
            ch.recordSupported = recSupported;
            activeSubs = new ArrayList<>(ch.subs.values());
        }

        for (Sub sub : activeSubs) {
            Desktop.Session s = sub.session;
            if (s.generation == sub.sessionEpoch && !s.closed) {
                s.names = sharedNames;
                s.packages = sharedPackages;
                s.jdwp = tracked;
                s.recordSupported = recSupported;
                if (eventsToEmit != null) {
                    for (Record ev : eventsToEmit) {
                        s.appendCaptured(ev, sub.sessionEpoch);
                    }
                }
            }
        }
    }

    private static Record buildProcessMarker(long now, String kind, int pid, String[] name, String source) {
        Record r = new Record(now, pid, pid, "I", "Logcat",
            "---------------------------- " + kind + "（" + pid + "） 所属应用：" + name[1] + " ----------------------------");
        r.system = true;
        r.app = name[1];
        r.process = name[0];
        r.source = source;
        return r;
    }

    private static final class Channel {
        final String serial;
        final Map<Desktop.Session, Sub> subs = new LinkedHashMap<>();
        final LogBuffer recentBacklog = new LogBuffer(SHARED_BACKLOG_CHARS);
        long streamEpoch;
        boolean connecting;
        Process process;
        boolean protoDisabled;
        int api;
        String release = "";
        String label = "";
        Map<String, Object> sourceDevice = Collections.emptyMap();
        volatile Map<Integer, String[]> names = Collections.emptyMap();
        volatile Set<String> packages = Collections.emptySet();
        volatile Set<Integer> jdwp = Collections.emptySet();
        volatile boolean recordSupported;
        volatile long clockOffsetMs;
        volatile boolean clockOffsetKnown;
        long lastResolve;
        boolean resolving;

        Channel(String serial) {
            this.serial = serial;
        }
    }

    private static final class Sub {
        final Desktop.Session session;
        final long sessionEpoch;
        final long hostResumeSince;
        final long hostSinceClear;
        List<Record> preSnapshot;
        volatile long clearFloor = Long.MIN_VALUE;
        volatile long replayFloor = Long.MIN_VALUE;
        volatile ReplayGuard replayGuard;
        volatile boolean initialized;

        Sub(Desktop.Session session, long sessionEpoch, long hostResumeSince, long hostSinceClear, List<Record> preSnapshot) {
            this.session = session;
            this.sessionEpoch = sessionEpoch;
            this.hostResumeSince = hostResumeSince;
            this.hostSinceClear = hostSinceClear;
            this.preSnapshot = preSnapshot;
        }

        void clearMemory() {
            preSnapshot = null;
            ReplayGuard g = replayGuard;
            if (g != null) g.clear();
            replayGuard = null;
        }
    }
}
