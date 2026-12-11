package com.localsong;

import com.localsong.LocalsongClient.Track;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.BufferUtils;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.stb.STBVorbisInfo;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class Viz {
    private static final Logger LOGGER = LoggerFactory.getLogger("localsong");
    public static final int BANDS = 8;
    public static final int STEP_MS = 50;
    private static final double[] CUT = {80, 200, 450, 900, 1800, 3600, 7200};
    private static final String PACK_SOUNDS = "Localsong/assets/" + LocalsongClient.NS + "/sounds/";

    public static final class Data {
        public final int windows;
        public final byte[] v;

        Data(int windows, byte[] v) {
            this.windows = windows;
            this.v = v;
        }
    }

    private static final Map<String, Data> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> BUSY = ConcurrentHashMap.newKeySet();
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

    private Viz() {
    }

    public static boolean ready(Track t) {
        return t != null && CACHE.containsKey(t.id);
    }

    public static void ensure(Track t) {
        if (t == null || CACHE.containsKey(t.id) || BUSY.contains(t.id) || FAILED.contains(t.id)) {
            return;
        }
        final String id = t.id;
        BUSY.add(id);
        final Path ogg = MinecraftClient.getInstance().getResourcePackDir().resolve(PACK_SOUNDS + id + ".ogg");
        Thread th = new Thread(() -> {
            try {
                Data d = loadOrAnalyze(id, ogg);
                if (d != null) {
                    CACHE.put(id, d);
                } else {
                    FAILED.add(id);
                }
            } catch (Throwable e) {
                LOGGER.warn("Ошибка анализа трека", e);
                FAILED.add(id);
            } finally {
                BUSY.remove(id);
            }
        }, "localsong-viz");
        th.setDaemon(true);
        th.start();
    }

    public static float[] levels(Track t, long ms) {
        float[] out = new float[BANDS];
        Data d = t == null ? null : CACHE.get(t.id);
        if (d == null || d.windows < 2) {
            return out;
        }
        double pos = Math.max(0, ms) / (double) STEP_MS;
        int i = (int) pos;
        if (i >= d.windows - 1) {
            return out;
        }
        float f = (float) (pos - i);
        for (int b = 0; b < BANDS; b++) {
            int a = d.v[i * BANDS + b] & 255;
            int c = d.v[(i + 1) * BANDS + b] & 255;
            out[b] = (a + (c - a) * f) / 255f;
        }
        return out;
    }

    private static Path cacheFile(String id) {
        return FabricLoader.getInstance().getConfigDir().resolve("localsong_viz").resolve(id + ".bin");
    }

    private static Data loadOrAnalyze(String id, Path ogg) throws Exception {
        if (!Files.isRegularFile(ogg)) {
            return null;
        }
        long size = Files.size(ogg);
        Path cf = cacheFile(id);
        if (Files.isRegularFile(cf)) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(cf)))) {
                long s = in.readLong();
                int w = in.readInt();
                if (s == size && w > 1 && w < 1_000_000) {
                    byte[] v = new byte[w * BANDS];
                    in.readFully(v);
                    return new Data(w, v);
                }
            } catch (Exception ignored) {
            }
        }
        Data d = analyze(ogg);
        if (d != null) {
            Files.createDirectories(cf.getParent());
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(cf)))) {
                out.writeLong(size);
                out.writeInt(d.windows);
                out.write(d.v);
            }
        }
        return d;
    }

    private static Data analyze(Path ogg) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer err = stack.mallocInt(1);
            long h = STBVorbis.stb_vorbis_open_filename(ogg.toString(), err, null);
            if (h == 0L) {
                return null;
            }
            try {
                STBVorbisInfo info = STBVorbisInfo.malloc(stack);
                STBVorbis.stb_vorbis_get_info(h, info);
                int ch = Math.max(1, info.channels());
                int rate = Math.max(8000, info.sample_rate());
                FloatBuffer buf = BufferUtils.createFloatBuffer(4096 * ch);
                int win = Math.max(1, rate * STEP_MS / 1000);

                double[] a = new double[CUT.length];
                for (int k = 0; k < a.length; k++) {
                    a[k] = 1.0 - Math.exp(-2.0 * Math.PI * CUT[k] / rate);
                }
                double[] lp = new double[CUT.length];
                double[] en = new double[BANDS];
                int cnt = 0;
                List<float[]> rows = new ArrayList<>();

                while (true) {
                    buf.clear();
                    int n = STBVorbis.stb_vorbis_get_samples_float_interleaved(h, ch, buf);
                    if (n <= 0) {
                        break;
                    }
                    for (int i = 0; i < n; i++) {
                        double m = 0;
                        for (int c = 0; c < ch; c++) {
                            m += buf.get(i * ch + c);
                        }
                        m /= ch;
                        for (int k = 0; k < lp.length; k++) {
                            lp[k] += a[k] * (m - lp[k]);
                        }
                        double prev = 0;
                        for (int b = 0; b < BANDS; b++) {
                            double cur = b < lp.length ? lp[b] : m;
                            double x = cur - prev;
                            en[b] += x * x;
                            prev = cur;
                        }
                        if (++cnt >= win) {
                            float[] row = new float[BANDS];
                            for (int b = 0; b < BANDS; b++) {
                                row[b] = (float) Math.sqrt(en[b] / cnt);
                                en[b] = 0;
                            }
                            rows.add(row);
                            cnt = 0;
                        }
                    }
                }
                if (rows.size() < 2) {
                    return null;
                }
                float[] ref = new float[BANDS];
                for (float[] r : rows) {
                    for (int b = 0; b < BANDS; b++) {
                        ref[b] = Math.max(ref[b], r[b]);
                    }
                }
                byte[] v = new byte[rows.size() * BANDS];
                for (int i = 0; i < rows.size(); i++) {
                    for (int b = 0; b < BANDS; b++) {
                        float r = ref[b] < 1e-6f ? 1f : ref[b] * 0.8f;
                        float x = Math.min(1f, rows.get(i)[b] / r);
                        v[i * BANDS + b] = (byte) Math.round(Math.pow(x, 0.65) * 255);
                    }
                }
                return new Data(rows.size(), v);
            } finally {
                STBVorbis.stb_vorbis_close(h);
            }
        }
    }
                 }
