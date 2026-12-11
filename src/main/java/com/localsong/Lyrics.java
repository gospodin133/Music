package com.localsong;

import com.localsong.LocalsongClient.Track;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Lyrics {
    public static final class Line {
        public final long t;
        public final String text;

        Line(long t, String text) {
            this.t = t;
            this.text = text;
        }
    }

    private static final Pattern STAMP = Pattern.compile("^\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
    private static final Pattern OFFSET = Pattern.compile("^\\[offset:\\s*([+-]?\\d+)]", Pattern.CASE_INSENSITIVE);
    private static final Map<String, List<Line>> CACHE = new HashMap<>();
    private static final Map<String, Long> STAMPS = new HashMap<>();

    private Lyrics() {
    }

    public static List<Line> forTrack(Track t) {
        if (t == null) {
            return null;
        }
        try {
            Path p = LocalsongClient.musicDir().resolve(t.title + ".lrc");
            if (!Files.isRegularFile(p)) {
                p = LocalsongClient.musicDir().resolve(t.title + ".LRC");
            }
            if (!Files.isRegularFile(p)) {
                CACHE.remove(t.id);
                return null;
            }
            long stamp = Files.getLastModifiedTime(p).toMillis();
            Long old = STAMPS.get(t.id);
            if (old != null && old == stamp && CACHE.containsKey(t.id)) {
                return CACHE.get(t.id);
            }
            List<Line> lines = parse(Files.readString(p, StandardCharsets.UTF_8));
            CACHE.put(t.id, lines);
            STAMPS.put(t.id, stamp);
            return lines;
        } catch (Exception e) {
            return null;
        }
    }

    public static int indexAt(List<Line> lines, long ms) {
        int idx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).t <= ms) {
                idx = i;
            } else {
                break;
            }
        }
        return idx;
    }

    private static List<Line> parse(String text) {
        List<Line> out = new ArrayList<>();
        long offset = 0;
        for (String raw : text.split("\\r?\\n")) {
            String s = raw.replace("\uFEFF", "").trim();
            if (s.isEmpty()) {
                continue;
            }
            Matcher om = OFFSET.matcher(s);
            if (om.find()) {
                offset = Long.parseLong(om.group(1));
                continue;
            }
            List<Long> times = new ArrayList<>();
            while (true) {
                Matcher m = STAMP.matcher(s);
                if (!m.find()) {
                    break;
                }
                long ms = Long.parseLong(m.group(1)) * 60000L + Long.parseLong(m.group(2)) * 1000L;
                String frac = m.group(3);
                if (frac != null) {
                    int f = Integer.parseInt(frac);
                    ms += frac.length() == 1 ? f * 100L : (frac.length() == 2 ? f * 10L : f);
                }
                times.add(ms);
                s = s.substring(m.end());
            }
            if (times.isEmpty()) {
                continue;
            }
            String line = s.replaceAll("<\\d+:\\d+(?:[.:]\\d+)?>", "").trim();
            for (long t : times) {
                out.add(new Line(t + offset, line));
            }
        }
        out.sort(Comparator.comparingLong(l -> l.t));
        return out;
    }
    }
