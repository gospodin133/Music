package com.localsong;

import com.localsong.LocalsongClient.Track;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

public final class LocalsongHud {
    private LocalsongHud() {
    }

    public static void render(DrawContext ctx) {
        MinecraftClient c = MinecraftClient.getInstance();
        Track t = LocalsongClient.current;
        if (t == null || !LocalsongClient.playing || c.options.hudHidden || c.player == null) {
            return;
        }
        long age = System.currentTimeMillis() - LocalsongClient.toastStart;
        boolean toast = age < 5000;
        if (!toast && !LocalsongClient.mini) {
            return;
        }

        TextRenderer font = c.textRenderer;
        int w = ctx.getScaledWindowWidth();
        int h = ctx.getScaledWindowHeight();
        int cw = 172;
        int ch = 44;
        int acc = Ui.accent(t);

        float e;
        if (age < 400) {
            float s = age / 400f;
            e = 1f - (1f - s) * (1f - s) * (1f - s);
        } else if (!LocalsongClient.mini && age > 4600) {
            e = Math.max(0f, (5000 - age) / 400f);
        } else {
            e = 1f;
        }
        int x = w - cw - 6 + (int) ((1f - e) * (cw + 10));
        int y = h - ch - 58;

        Ui.rounded(ctx, x, y, cw, ch, 0xFF000000 | acc);
        Ui.rounded(ctx, x + 1, y + 1, cw - 2, ch - 2, 0xF0160B2A);
        Ui.cover(ctx, t, x + 4, y + 4, 36);

        ctx.drawTextWithShadow(font, font.trimToWidth(t.title, cw - 78), x + 46, y + 6, 0xFFFFFFFF);
        long el = LocalsongClient.elapsed * 50;
        String time = LocalsongClient.formatMs(el) + (t.ms > 0 ? " / " + LocalsongClient.formatMs(t.ms) : "");
        ctx.drawTextWithShadow(font, time, x + 46, y + 18, 0xFFC9A8FF);
        Ui.bars(ctx, x + cw - 28, y + 8, 24, 16, true);

        float ratio = t.ms > 0 ? Math.min(1f, el / (float) t.ms) : 0f;
        int bx = x + 46;
        int bw = cw - 52;
        ctx.fill(bx, y + 33, bx + bw, y + 37, 0xFF2A1F45);
        int fw = (int) (bw * ratio);
        for (int i = 0; i < fw; i++) {
            ctx.fill(bx + i, y + 33, bx + i + 1, y + 37,
                    Ui.lerp(0xFF000000 | acc, 0xFFFF7EC8, i / (float) bw));
        }
    }
}
