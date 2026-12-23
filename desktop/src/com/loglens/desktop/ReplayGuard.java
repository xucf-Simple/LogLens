package com.loglens.desktop;

import com.loglens.core.Record;
import java.util.*;

/**
 * Exact replay multiplicity without retaining old Record instances or HashMap tables
 * once live logcat streaming catches up past the pre-reconnect history window.
 */
final class ReplayGuard {
    static final long LIVE_RELEASE_SLOP_MS = 15_000L;
    private Map<Key, Integer> counts;
    final long earliest;
    final long latest;
    final String source;

    static final class Key {
        final long time;
        final int nanoPart, pid, tid, hash;
        final String level, tag, message;

        Key(Record row) {
            this.time = row.time;
            this.nanoPart = row.nanoPart;
            this.pid = row.pid;
            this.tid = row.tid;
            this.level = row.level;
            this.tag = row.tag;
            this.message = row.message;
            int h = (int) (time ^ (time >>> 32));
            h = 31 * h + nanoPart;
            h = 31 * h + pid;
            h = 31 * h + tid;
            h = 31 * h + level.hashCode();
            h = 31 * h + tag.hashCode();
            this.hash = 31 * h + message.hashCode();
        }

        @Override public int hashCode() { return hash; }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key b = (Key) other;
            return time == b.time && nanoPart == b.nanoPart && pid == b.pid && tid == b.tid
                && level.equals(b.level) && tag.equals(b.tag) && message.equals(b.message);
        }
    }

    ReplayGuard(List<Record> snapshot) {
        this(snapshot, null, Long.MIN_VALUE);
    }

    ReplayGuard(List<Record> snapshot, String source) {
        this(snapshot, source, Long.MIN_VALUE);
    }

    ReplayGuard(List<Record> snapshot, String source, long minTimestamp) {
        this.source = source;
        long first = Long.MAX_VALUE;
        long last = Long.MIN_VALUE;
        Map<Key, Integer> map = null;
        for (Record row : snapshot) {
            if (source != null && !source.equals(row.source)) continue;
            if (!row.system) {
                first = Math.min(first, row.time);
                last = Math.max(last, row.time);
            }
            if (row.time < minTimestamp) continue;
            if (map == null) map = new HashMap<>();
            Key key = new Key(row);
            map.put(key, map.getOrDefault(key, 0) + 1);
        }
        this.counts = (map == null || map.isEmpty()) ? Collections.emptyMap() : map;
        this.earliest = first == Long.MAX_VALUE ? Long.MIN_VALUE : first;
        this.latest = last;
    }

    synchronized boolean consume(Record row) {
        if (counts.isEmpty()) return false;
        if (source != null && !source.equals(row.source)) return false;
        if (!row.system && latest != Long.MIN_VALUE && row.time > latest + LIVE_RELEASE_SLOP_MS) {
            counts = Collections.emptyMap();
            return false;
        }
        Key key = new Key(row);
        Integer count = counts.get(key);
        if (count == null) return false;
        if (count == 1) {
            counts.remove(key);
            if (counts.isEmpty()) counts = Collections.emptyMap();
        } else {
            counts.put(key, count - 1);
        }
        return true;
    }

    synchronized int trackedKeys() {
        return counts.size();
    }

    synchronized void clear() {
        counts = Collections.emptyMap();
    }
}
