package com.localsong;

import com.localsong.LocalsongClient.Track;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

public final class Ui {
    public static final String[] PLAY = {"X....", "XX...", "XXX..", "XXXX.", "XXXXX", "XXXX.", "XXX..", "XX...", "X...."};
    public static final String[] STOP = {"XXXXXXX", "XXXXXXX", "XXXXXXX", "XXXXXXX", "XXXXXXX", "XXXXXXX", "XXXXXXX"};
    public static final String[] NEXT = {
            "X.....XX", "XX....XX", "XXX...XX", "XXXX..XX", "XXXXX.XX", "XXXX..XX", "XXX...XX", "XX....XX", "X.....XX"};
    public static final String[] PREV = {
            "XX.....X", "XX....XX", "XX...XXX", "XX..XXXX", "XX.XXXXX", "XX..XXXX", "XX...XXX", "XX....XX", "XX.....X"};
    public static final String[] HEART = {".XX.XX.", "XXXXXXX", "XXXXXXX", ".XXXXX.", "..XXX..", "...X..."};

    private Ui() {
    }

    public static void rounded(DrawContext ctx, int x, int y, int w, int h, int color) {
        ctx.fill(x + 1, y, x + w - 1, y + h, color);
        ctx.fill(x, y + 1, x + w, y + h - 1, color);
    }

    public static void outline(DrawContext c, int x1, int y1, int x2, int y2, int col) {
        c.fill(x1, y1, x2, y1 + 1, col);
        c.fill(x1, y2 - 1, x2, y2, col);
        c.fill(x1, y1, x1 + 1, y2, col);
        c.fill(x2 - 1, y1, x2, y2, col);
    }

    public static int lerp(int a, int b, float t) {
        int aa = mix((a >> 24) & 255, (b >> 24) & 255, t);
        int r = mix((a >> 16) & 255, (b >> 16) & 255, t);
        int g = mix((a >> 8) & 255, (b >> 8) & 255, t);
        int bl = mix(a & 255, b & 255, t);
        return (aa << 24) | (r << 16) | (g << 8) | bl;
    }

    private static int mix(int x, int y, float t) {
        return (int) (x + (y - x) * t);
    }

    public static int hsv(float h, float s, float v) {
        float hh = h - (float) Math.floor(h);
        int i = (int) Math.floor(hh * 6f) % 6;
        float f = hh * 6f - (float) Math.floor(hh * 6f);
        float p = v * (1f - s);
        float q = v * (1f - f * s);
        float t = v * (1f - (1f - f) * s);
        float r;
        float g;
        float b;
        switch (i) {
            case 0:
                r = v;
                g = t;
                b = p;
                break;
            case 1:
                r = q;
                g = v;
                b = p;
                break;
            case 2:
                r = p;
                g = v;
                b = t;
                break;
            case 3:
                r = p;
                g = q;
                b = v;
                break;
            case 4:
                r = t;
                g = p;
                b = v;
                break;
            default:
                r = v;
                g = p;
                b = q;
                break;
        }
        return ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
    }

    /** Цвет настроения трека (RGB без альфы). */
    public static int accent(Track t) {
        if (t == null) {
            return 0xFF7EC8;
        }
        float h = ((t.id.hashCode() >>> 2) % 360) / 360f;
        return hsv(h, 0.5f, 1f);
    }

    public static void cover(DrawContext ctx, Track t, int x, int y, int size) {
        if (t != null && t.cover && t.cw > 0 && t.ch > 0) {
            int side = Math.min(t.cw, t.ch);
            float u = (t.cw - side) / 2f;
            float v = (t.ch - side) / 2f;
            Identifier tex = Identifier.of(LocalsongClient.NS, "textures/gui/cover/" + t.id + ".png");
            ctx.drawTexture(RenderPipelines.GUI_TEXTURED, tex, x, y, u, v, size, size, side, side, t.cw, t.ch);
            return;
        }
        float h = t == null ? 0.85f : ((t.id.hashCode() >>> 2) % 360) / 360f;
        int top = 0xFF000000 | hsv(h, 0.55f, 0.95f);
        int bot = 0xFF000000 | hsv(h + 0.12f, 0.7f, 0.5f);
        for (int i = 0; i < size; i++) {
            ctx.fill(x, y + i, x + size, y + i + 1, lerp(top, bot, i / (float) size));
        }
        TextRenderer font = MinecraftClient.getInstance().textRenderer;
        String s = t == null || t.title.isEmpty() ? "♪" : t.title.substring(0, 1).toUpperCase();
        ctx.drawCenteredTextWithShadow(font, Text.literal(s), x + size / 2, y + size / 2 - 4, 0xFFFFFFFF);
    }

    public static void bars(DrawContext ctx, int x, int y, int w, int h, boolean active) {
        int n = Math.max(1, w / 6);
        double t = System.currentTimeMillis() / 1000.0;
        for (int i = 0; i < n; i++) {
            double v = active
                    ? 0.2 + 0.8 * Math.abs(Math.sin(t * (1.6 + i * 0.37) + i * 1.3) * Math.cos(t * 0.9 + i))
                    : 0.12;
            int bh = Math.max(2, (int) (h * v));
            int bx = x + i * 6;
            int col = lerp(0xFFA77BFF, 0xFFFF7EC8, i / (float) Math.max(1, n - 1));
            ctx.fill(bx, y + h - bh, bx + 4, y + h, col);
        }
    }

    public static void icon(DrawContext ctx, String[] r, int cx, int cy, int s, int color) {
        int ox = cx - r[0].length() * s / 2;
        int oy = cy - r.length * s / 2;
        for (int i = 0; i < r.length; i++) {
            for (int k = 0; k < r[i].length(); k++) {
                if (r[i].charAt(k) == 'X') {
                    ctx.fill(ox + k * s, oy + i * s, ox + (k + 1) * s, oy + (i + 1) * s, color);
                }
            }
        }
    }
        }
