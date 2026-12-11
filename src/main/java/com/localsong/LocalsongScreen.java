package com.localsong;

import com.localsong.LocalsongClient.Playlist;
import com.localsong.LocalsongClient.Track;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public class LocalsongScreen extends Screen {
    private static final int NOW = 0;
    private static final int TRACKS = 1;
    private static final int LISTS = 2;

    private static final int K_PILL = 0;
    private static final int K_PREV = 1;
    private static final int K_NEXT = 2;
    private static final int K_PLAY = 3;
    private static final int K_HEART = 4;
    private static final int K_PLUS = 5;
    private static final int K_MINUS = 6;
    private static final int K_NAV = 7;
    private static final int K_HIDDEN = 8;

    private static int page = NOW;
    private static String query = "";
    private static boolean favOnly = false;

    private static final class Btn {
        final ButtonWidget b;
        final int kind;
        Supplier<String> label = () -> "";
        BooleanSupplier on = () -> false;

        Btn(ButtonWidget b, int kind) {
            this.b = b;
            this.kind = kind;
        }
    }

    private final List<Btn> btns = new ArrayList<>();
    private int sb;
    private int x0;
    private int x1;
    private int y0;
    private int y1;
    private int cols;
    private int cardW;
    private int cardH;
    private int cap;
    private int tPage;
    private int lPage;
    private int iPage;
    private int lw;
    private int irows;
    private int prows;
    private List<Track> filtered = new ArrayList<>();
    private Btn[] cCard = new Btn[0];
    private Btn[] cHeart = new Btn[0];
    private Btn[] cPlus = new Btn[0];
    private Btn[] pRow = new Btn[0];
    private Btn[] iRow = new Btn[0];
    private Btn[] iMinus = new Btn[0];
    private Btn tPrev;
    private Btn tNext;
    private Btn lPrev;
    private Btn lNext;
    private Btn iPrevB;
    private Btn iNextB;
    private TextFieldWidget search;
    private TextFieldWidget nameField;
    private String nameDraft = "";
    private final float[] bars = new float[64];
    private final float[] peaks = new float[64];
    private float pulse;
    private float lyricPos = -1f;
    private long pageT = System.currentTimeMillis();

    public LocalsongScreen() {
        super(Text.literal("Localsong"));
    }

    private Btn add(int x, int y, int w, int h, int kind, Supplier<String> label, BooleanSupplier on, Runnable action) {
        ButtonWidget b = ButtonWidget.builder(Text.literal(""), btn -> action.run())
                .dimensions(x, y, w, h).build();
        b.setAlpha(0f);
        this.addDrawableChild(b);
        Btn o = new Btn(b, kind);
        if (label != null) {
            o.label = label;
        }
        if (on != null) {
            o.on = on;
        }
        btns.add(o);
        return o;
    }

    private void go(int p) {
        page = p;
        tPage = 0;
        lPage = 0;
        iPage = 0;
        pageT = System.currentTimeMillis();
        lyricPos = -1f;
        this.clearAndInit();
    }

    private static List<String> idsOf(List<Track> list) {
        List<String> out = new ArrayList<>();
        for (Track t : list) {
            out.add(t.id);
        }
        return out;
    }

    private Track trackAt(int i) {
        int idx = tPage * cap + i;
        return idx >= 0 && idx < filtered.size() ? filtered.get(idx) : null;
    }

    private List<Track> listTracks() {
        List<Track> out = new ArrayList<>();
        int s = LocalsongClient.selPl;
        if (s >= 0 && s < LocalsongClient.PLAYLISTS.size()) {
            for (String id : LocalsongClient.PLAYLISTS.get(s).ids) {
                Track t = LocalsongClient.byId(id);
                if (t != null) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    // ---------- сборка кнопок ----------

    @Override
    protected void init() {
        btns.clear();
        sb = this.width >= 330 ? 72 : 56;
        x0 = sb + 8;
        x1 = this.width - 8;
        y0 = 34;
        y1 = this.height - 52;
        int by = this.height - 38;
        int mid = (sb + this.width) / 2;

        final String[] names = {"Сейчас", "Треки", "Плейлисты"};
        for (int i = 0; i < 3; i++) {
            final int p = i;
            add(0, 28 + i * 24, sb, 22, K_NAV, () -> names[p], () -> page == p, () -> go(p));
        }
        add(6, by - 24, sb - 12, 18, K_PILL, () -> "Закрыть", null, this::close);

        add(mid - 62, by + 5, 24, 24, K_PREV, null, null, () -> LocalsongClient.prev(this.client));
        add(mid - 31, by + 2, 32, 30, K_PLAY, null, () -> LocalsongClient.playing,
                () -> LocalsongClient.toggle(this.client));
        add(mid + 6, by + 5, 24, 24, K_NEXT, null, null, () -> LocalsongClient.next(this.client));
        add(mid + 38, by + 8, 40, 18, K_PILL, () -> "Микс", () -> LocalsongClient.shuffle,
                LocalsongClient::toggleShuffle);
        add(mid + 82, by + 8, 44, 18, K_PILL,
                () -> "Пов" + (LocalsongClient.repeat == 0 ? "" : (LocalsongClient.repeat == 1 ? "*" : "1")),
                () -> LocalsongClient.repeat != 0, LocalsongClient::cycleRepeat);
        add(mid - 92, by + 11, 14, 14, K_HEART, null,
                () -> LocalsongClient.current != null && LocalsongClient.isFav(LocalsongClient.current.id),
                () -> {
                    if (LocalsongClient.current != null) {
                        LocalsongClient.toggleFav(LocalsongClient.current.id);
                    }
                });

        if (page == TRACKS) {
            initTracks();
        } else if (page == LISTS) {
            initLists();
        }
    }

    private void initTracks() {
        cols = Math.max(1, (x1 - x0 + 6) / 130);
        cardW = (x1 - x0 - (cols - 1) * 6) / cols;
        cardH = 40;
        int rows = Math.max(1, (y1 - 18 - y0) / (cardH + 6));
        cap = cols * rows;
        cCard = new Btn[cap];
        cHeart = new Btn[cap];
        cPlus = new Btn[cap];
        for (int i = 0; i < cap; i++) {
            final int n = i;
            int x = x0 + (i % cols) * (cardW + 6);
            int y = y0 + (i / cols) * (cardH + 6);
            cHeart[i] = add(x + cardW - 32, y + cardH - 17, 14, 14, K_HEART, null, () -> {
                Track t = trackAt(n);
                return t != null && LocalsongClient.isFav(t.id);
            }, () -> {
                Track t = trackAt(n);
                if (t != null) {
                    LocalsongClient.toggleFav(t.id);
                }
            });
            cPlus[i] = add(x + cardW - 16, y + cardH - 17, 14, 14, K_PLUS, null, null, () -> {
                Track t = trackAt(n);
                if (t == null) {
                    return;
                }
                if (LocalsongClient.PLAYLISTS.isEmpty()) {
                    LocalsongClient.status = "Сначала создай плейлист во вкладке «Плейлисты»";
                } else if (LocalsongClient.addToPlaylist(LocalsongClient.selPl, t.id)) {
                    LocalsongClient.status = "Добавлено в «" + LocalsongClient.selName() + "»";
                } else {
                    LocalsongClient.status = "Уже в «" + LocalsongClient.selName() + "»";
                }
            });
            cCard[i] = add(x, y, cardW, cardH, K_HIDDEN, null, null, () -> {
                Track t = trackAt(n);
                if (t != null) {
                    LocalsongClient.play(t, idsOf(filtered), favOnly ? "Любимое" : "Треки");
                }
            });
        }

        int sw = Math.max(40, x1 - x0 - 52 - 124);
        search = new TextFieldWidget(this.textRenderer, x0 + 52, 8, sw, 18, Text.literal("Поиск"));
        search.setMaxLength(30);
        search.setPlaceholder(Text.literal("Поиск трека..."));
        search.setText(query);
        search.setChangedListener(s -> {
            query = s;
            tPage = 0;
            refresh();
        });
        this.addDrawableChild(search);

        add(x1 - 120, 8, 56, 18, K_PILL, () -> "Любимое", () -> favOnly, () -> {
            favOnly = !favOnly;
            tPage = 0;
            refresh();
        });
        add(x1 - 60, 8, 60, 18, K_PILL, () -> "Обновить", () -> LocalsongClient.busy,
                () -> LocalsongClient.rebuild(this.client));
        tPrev = add(x0, y1 - 14, 26, 14, K_PILL, () -> "<", null, () -> {
            tPage--;
            refresh();
        });
        tNext = add(x1 - 26, y1 - 14, 26, 14, K_PILL, () -> ">", null, () -> {
            tPage++;
            refresh();
        });
        refresh();
    }

    private void initLists() {
        lw = Math.min(118, (x1 - x0) / 3);
        prows = Math.max(1, (y1 - 18 - y0) / 22);
        irows = Math.max(1, (y1 - 18 - y0 - 14) / 22);
        int nfw = Math.min(140, x1 - x0 - 64);

        nameField = new TextFieldWidget(this.textRenderer, x0, 8, nfw, 18, Text.literal("Название"));
        nameField.setMaxLength(20);
        nameField.setPlaceholder(Text.literal("Новый плейлист"));
        nameField.setText(nameDraft);
        nameField.setChangedListener(s -> nameDraft = s);
        this.addDrawableChild(nameField);
        add(x0 + nfw + 4, 8, 58, 18, K_PILL, () -> "Создать", null, () -> {
            LocalsongClient.createPlaylist(nameDraft);
            nameDraft = "";
            this.clearAndInit();
        });

        pRow = new Btn[prows];
        for (int i = 0; i < prows; i++) {
            final int n = i;
            pRow[i] = add(x0, y0 + i * 22, lw, 20, K_HIDDEN, null, null, () -> {
                int idx = lPage * prows + n;
                if (idx < LocalsongClient.PLAYLISTS.size()) {
                    LocalsongClient.selPl = idx;
                    iPage = 0;
                    refresh();
                }
            });
        }

        int rx = x0 + lw + 8;
        iRow = new Btn[irows];
        iMinus = new Btn[irows];
        for (int i = 0; i < irows; i++) {
            final int n = i;
            int y = y0 + 14 + i * 22;
            iMinus[i] = add(x1 - 20, y, 18, 18, K_MINUS, null, null, () -> {
                List<Track> lt = listTracks();
                int idx = iPage * irows + n;
                if (idx < lt.size()) {
                    LocalsongClient.removeFromPlaylist(LocalsongClient.selPl, lt.get(idx).id);
                    refresh();
                }
            });
            iRow[i] = add(rx, y, x1 - rx - 24, 20, K_HIDDEN, null, null, () -> {
                List<Track> lt = listTracks();
                int idx = iPage * irows + n;
                int s = LocalsongClient.selPl;
                if (idx < lt.size() && s >= 0 && s < LocalsongClient.PLAYLISTS.size()) {
                    LocalsongClient.play(lt.get(idx), idsOf(lt), LocalsongClient.PLAYLISTS.get(s).name);
                }
            });
        }

        lPrev = add(x0, y1 - 14, 26, 14, K_PILL, () -> "<", null, () -> {
            lPage--;
            refresh();
        });
        lNext = add(x0 + 30, y1 - 14, 26, 14, K_PILL, () -> ">", null, () -> {
            lPage++;
            refresh();
        });
        iPrevB = add(x1 - 58, y1 - 14, 26, 14, K_PILL, () -> "<", null, () -> {
            iPage--;
            refresh();
        });
        iNextB = add(x1 - 28, y1 - 14, 26, 14, K_PILL, () -> ">", null, () -> {
            iPage++;
            refresh();
        });
        add(rx, y1 - 14, 54, 14, K_PILL, () -> "Играть", null, () -> {
            List<Track> lt = listTracks();
            int s = LocalsongClient.selPl;
            if (!lt.isEmpty() && s >= 0 && s < LocalsongClient.PLAYLISTS.size()) {
                LocalsongClient.play(lt.get(0), idsOf(lt), LocalsongClient.PLAYLISTS.get(s).name);
            }
        });
        add(rx + 58, y1 - 14, 54, 14, K_PILL, () -> "Удалить", null, () -> {
            LocalsongClient.deletePlaylist(LocalsongClient.selPl);
            iPage = 0;
            this.clearAndInit();
        });
        refresh();
    }

    private void refresh() {
        if (page == TRACKS) {
            filtered = new ArrayList<>();
            String q = query.trim().toLowerCase(Locale.ROOT);
            for (Track t : LocalsongClient.TRACKS) {
                if (!q.isEmpty() && !t.title.toLowerCase(Locale.ROOT).contains(q)) {
                    continue;
                }
                if (favOnly && !LocalsongClient.isFav(t.id)) {
                    continue;
                }
                filtered.add(t);
            }
            int pages = Math.max(1, (filtered.size() + cap - 1) / cap);
            tPage = Math.max(0, Math.min(tPage, pages - 1));
            for (int i = 0; i < cap; i++) {
                boolean vis = tPage * cap + i < filtered.size();
                cCard[i].b.visible = vis;
                cHeart[i].b.visible = vis;
                cPlus[i].b.visible = vis;
            }
            tPrev.b.active = tPage > 0;
            tNext.b.active = tPage < pages - 1;
        } else if (page == LISTS) {
            int pc = LocalsongClient.PLAYLISTS.size();
            int lpages = Math.max(1, (pc + prows - 1) / prows);
            lPage = Math.max(0, Math.min(lPage, lpages - 1));
            for (int i = 0; i < prows; i++) {
                pRow[i].b.visible = lPage * prows + i < pc;
            }
            List<Track> lt = listTracks();
            int ipages = Math.max(1, (lt.size() + irows - 1) / irows);
            iPage = Math.max(0, Math.min(iPage, ipages - 1));
            for (int i = 0; i < irows; i++) {
                boolean v = iPage * irows + i < lt.size();
                iRow[i].b.visible = v;
                iMinus[i].b.visible = v;
            }
            lPrev.b.active = lPage > 0;
            lNext.b.active = lPage < lpages - 1;
            iPrevB.b.active = iPage > 0;
            iNextB.b.active = iPage < ipages - 1;
        }
    }

    // ---------- рисование ----------

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        int acc = 0xFF000000 | Ui.accent(LocalsongClient.current);
        int h = this.height;
        for (int i = 0; i < h; i += 3) {
            float k = i / (float) h;
            int base = Ui.lerp(0xFF0A0618, 0xFF160A30, k);
            ctx.fill(0, i, this.width, i + 3, Ui.lerp(base, acc, 0.10f * k + pulse * 0.06f));
        }
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        super.render(ctx, mx, my, delta);
        TextRenderer font = this.textRenderer;
        Track cur = LocalsongClient.current;
        boolean playing = LocalsongClient.playing && cur != null;
        long ms = LocalsongClient.elapsed * 50;
        double time = System.currentTimeMillis() / 1000.0;

        Viz.ensure(cur);
        float[] lev = playing ? Viz.levels(cur, ms) : new float[Viz.BANDS];
        if (playing && !Viz.ready(cur)) {
            for (int b = 0; b < lev.length; b++) {
                lev[b] = (float) (0.25 + 0.2 * Math.sin(time * 3 + b * 1.3));
            }
        }
        float bass = Math.max(lev[0], lev[1]);
        pulse += (bass - pulse) * (bass > pulse ? 0.6f : 0.12f);

        drawSidebar(ctx, font);
        if (page == NOW) {
            drawNow(ctx, font, cur, ms, lev, time);
        } else if (page == TRACKS) {
            drawTracks(ctx, font, cur, playing);
        } else {
            drawLists(ctx, font, cur, playing);
        }

        float f = Math.min(1f, (System.currentTimeMillis() - pageT) / 260f);
        if (f < 1f) {
            ctx.fill(x0 - 4, 0, this.width, y1 + 2, (((int) ((1f - f) * 230)) << 24) | 0x0A0618);
        }

        drawBottom(ctx, font, cur, ms);
        String st = LocalsongClient.status;
        if (!st.isEmpty()) {
            ctx.drawTextWithShadow(font, font.trimToWidth(st, this.width - x0 - 8), x0, this.height - 48, 0xFFFFC857);
        }
        for (Btn o : btns) {
            drawBtn(ctx, font, o);
        }
    }

    private void drawSidebar(DrawContext ctx, TextRenderer font) {
        int acc = 0xFF000000 | Ui.accent(LocalsongClient.current);
        int h = this.height - 38;
        for (int i = 0; i < h; i += 3) {
            ctx.fill(0, i, sb, i + 3, Ui.lerp(0xE0140A2C, 0xE00A0618, i / (float) h));
        }
        ctx.fill(sb - 1, 0, sb, h, 0x446B54B0);
        ctx.drawTextWithShadow(font, "Local", 8, 10, 0xFFFFFFFF);
        ctx.drawTextWithShadow(font, "song", 8 + font.getWidth("Local"), 10, acc);
    }

    private void drawBars(DrawContext ctx, float[] lev, int xa, int xb, int base, double time) {
        int n = Math.max(12, Math.min(bars.length, (xb - xa) / 5));
        int maxH = 30;
        int xs = xa + ((xb - xa) - n * 5) / 2;
        int acc = 0xFF000000 | Ui.accent(LocalsongClient.current);
        for (int i = 0; i < n; i++) {
            float p = i / (float) (n - 1) * (Viz.BANDS - 1);
            int lo = (int) p;
            int hi = Math.min(Viz.BANDS - 1, lo + 1);
            float target = lev[lo] + (lev[hi] - lev[lo]) * (p - lo);
            target *= 0.8f + 0.2f * (float) Math.sin(time * 2.5 + i * 0.9);
            bars[i] += (target - bars[i]) * (target > bars[i] ? 0.5f : 0.14f);
            peaks[i] = Math.max(bars[i], peaks[i] - 0.012f);
            int bh = Math.max(2, (int) (bars[i] * maxH));
            int col = Ui.lerp(acc, 0xFFFF7EC8, i / (float) n);
            int x = xs + i * 5;
            ctx.fill(x, base - bh, x + 3, base, col);
            int ph = (int) (peaks[i] * maxH) + 3;
            ctx.fill(x, base - ph, x + 3, base - ph + 1, 0xFFFFFFFF);
        }
    }

    private void drawNow(DrawContext ctx, TextRenderer font, Track cur, long ms, float[] lev, double time) {
        int ch = y1 - y0;
        int s = Math.max(48, Math.min(104, ch - 46));
        int acc = Ui.accent(cur);
        int g = 2 + (int) (pulse * 7);
        ctx.fill(x0 - g, y0 + 4 - g, x0 + s + g, y0 + 4 + s + g, (((int) (26 + pulse * 90)) << 24) | acc);
        Ui.cover(ctx, cur, x0, y0 + 4, s);
        Ui.outline(ctx, x0 - 1, y0 + 3, x0 + s + 1, y0 + 5 + s, 0xFF000000 | acc);

        int rx = x0 + s + 14;
        int rw = x1 - rx;
        String title = cur == null ? "Ничего не играет" : cur.title;
        ctx.drawTextWithShadow(font, font.trimToWidth(title, rw), rx, y0 + 6, 0xFFFFFFFF);
        String sub = cur == null
                ? "Выбери трек во вкладке «Треки»"
                : LocalsongClient.queueName + " · " + (LocalsongClient.queuePos() + 1) + " / " + LocalsongClient.queueSize();
        ctx.drawTextWithShadow(font, font.trimToWidth(sub, rw), rx, y0 + 18, 0xFF9C8CCB);

        List<Lyrics.Line> lines = cur == null ? null : Lyrics.forTrack(cur);
        if (cur != null && rw > 60) {
            if (lines == null || lines.isEmpty()) {
                ctx.drawTextWithShadow(font, "Текста нет", rx, y0 + 44, 0xFF9C8CCB);
                ctx.drawTextWithShadow(font,
                        font.trimToWidth("Положи «" + cur.title + ".lrc» в папку localsong", rw),
                        rx, y0 + 58, 0xFF6A5B90);
            } else {
                int idx = Lyrics.indexAt(lines, ms);
                if (lyricPos < -0.5f) {
                    lyricPos = idx;
                }
                lyricPos += (idx - lyricPos) * 0.16f;
                int cy = y0 + 56;
                for (int j = idx - 2; j <= idx + 2; j++) {
                    if (j < 0 || j >= lines.size()) {
                        continue;
                    }
                float dist = Math.abs(j - lyricPos);
                    if (dist > 2.5f) {
                        continue;
                    }
                    float alpha = Math.max(0f, 1f - dist / 2.5f);
                    int a = Math.max(20, (int) (alpha * 255));
                    int col = (a << 24) | (j == idx ? 0xFFFFFF : 0x9C8CCB);
                    int ly = cy + Math.round((j - lyricPos) * 12);
                    if (ly >= y0 + 30 && ly <= y1 - 8) {
                        ctx.drawTextWithShadow(font, font.trimToWidth(lines.get(j).toString(), rw), rx, ly, col);
                    }
                }
            }
        }
        drawBars(ctx, lev, x0, x1, y1 - 4, time);
    }

         private void drawTracks(DrawContext ctx, TextRenderer font, Track cur, boolean playing) {
        int acc = 0xFF000000 | Ui.accent(cur);
        for (int i = 0; i < cap; i++) {
            Track t = trackAt(i);
            if (t == null) {
                continue;
            }
            int x = x0 + (i % cols) * (cardW + 6);
            int y = y0 + (i / cols) * (cardH + 6);
            boolean isCur = cur != null && cur.id.equals(t.id);
            boolean hov = cCard[i].b.isHovered();

            ctx.fill(x, y, x + cardW, y + cardH, isCur ? 0x553B236E : (hov ? 0x33FFFFFF : 0x22000000));
            ctx.fill(x, y, x + cardW, y + 1, isCur ? acc : 0x448E7CC3);
            ctx.fill(x, y + cardH - 1, x + cardW, y + cardH, isCur ? acc : 0x448E7CC3);
            ctx.fill(x, y, x + 1, y + cardH, isCur ? acc : 0x448E7CC3);
            ctx.fill(x + cardW - 1, y, x + cardW, y + cardH, isCur ? acc : 0x448E7CC3);

            int iconSize = cardH - 8;
            Ui.cover(ctx, t, x + 4, y + 4, iconSize);

            int tx = x + 4 + iconSize + 6;
            int tw = Math.max(10, x + cardW - tx - 4);
            String title = font.trimToWidth(t.title, tw);
            ctx.drawTextWithShadow(font, title, tx, y + 5, isCur ? acc : 0xFFFFFFFF);
            if (t.ms > 0) {
                ctx.drawTextWithShadow(font, LocalsongClient.formatMs(t.ms), tx, y + 17, 0xFF9C8CCB);
            }
        }
        int totalPages = Math.max(1, (filtered.size() + cap - 1) / cap);
        String pageInfo = (tPage + 1) + " / " + totalPages;
        ctx.drawTextWithShadow(font, pageInfo, (x0 + x1 - font.getWidth(pageInfo)) / 2, y1 - 11, 0xFFB8A9DC);
    }

    private void drawLists(DrawContext ctx, TextRenderer font, Track cur, boolean playing) {
        int acc = 0xFF000000 | Ui.accent(cur);
        for (int i = 0; i < prows; i++) {
            int idx = lPage * prows + i;
            if (idx >= LocalsongClient.PLAYLISTS.size()) {
                continue;
            }
            Playlist pl = LocalsongClient.PLAYLISTS.get(idx);
            int y = y0 + i * 22;
            boolean sel = idx == LocalsongClient.selPl;
            ctx.fill(x0, y, x0 + lw, y + 20, sel ? 0x55FFFFFF : 0x22000000);
            if (sel) {
                ctx.fill(x0, y, x0 + 2, y + 20, acc);
            }
            ctx.drawTextWithShadow(font, font.trimToWidth(pl.name, lw - 10), x0 + 6, y + 6,
                    sel ? 0xFFFFFFFF : 0xFFB8A9DC);
        }

        int rx = x0 + lw + 8;
        String plTitle = LocalsongClient.selName();
        ctx.drawTextWithShadow(font, font.trimToWidth(plTitle, x1 - rx), rx, y0 + 2, 0xFFFFFFFF);

        List<Track> lt = listTracks();
        for (int i = 0; i < irows; i++) {
            int idx = iPage * irows + i;
            if (idx >= lt.size()) {
                continue;
            }
            Track t = lt.get(idx);
            int y = y0 + 14 + i * 22;
            ctx.fill(rx, y, x1 - 24, y + 20, 0x22000000);
            ctx.drawTextWithShadow(font, font.trimToWidth(t.title, x1 - rx - 32), rx + 6, y + 6, 0xFFFFFFFF);
        }
    }

    private void drawBottom(DrawContext ctx, TextRenderer font, Track cur, long ms) {
        int by = this.height - 38;
        ctx.fill(sb, by - 2, this.width, this.height, 0xCC0A0618);
        ctx.fill(sb, by - 2, this.width, by - 1, 0x446B54B0);
        if (cur != null) {
            String info = font.trimToWidth(cur.title, Math.max(40, sb - 12));
            ctx.drawTextWithShadow(font, info, 6, by - 36, 0xFFFFFFFF);
            if (cur.ms > 0) {
                String timeStr = LocalsongClient.formatMs(ms) + " / " + LocalsongClient.formatMs(cur.ms);
                ctx.drawTextWithShadow(font, timeStr, x0, by + 10, 0xFF9C8CCB);
            }
        }
    }

      private void drawBtn(DrawContext ctx, TextRenderer font, Btn o) {
        if (!o.b.visible) {
            return;
        }
        int x = o.b.getX();
        int y = o.b.getY();
        int w = o.b.getWidth();
        int h = o.b.getHeight();
        boolean active = o.on.getAsBoolean();
        boolean hovered = o.b.isHovered();
        int acc = 0xFF000000 | Ui.accent(LocalsongClient.current);

        if (o.kind == K_NAV) {
            if (active || hovered) {
                ctx.fill(x, y, x + w, y + h, active ? 0x55FFFFFF : 0x22FFFFFF);
            }
            if (active) {
                ctx.fill(0, y, 3, y + h, acc);
            }
            String txt = o.label.get();
            ctx.drawTextWithShadow(font, font.trimToWidth(txt, w - 12), x + 8, y + (h - 8) / 2,
                    active ? 0xFFFFFFFF : 0xFFB8A9DC);
            return;
        }

        if (o.kind == K_PILL) {
            int bg = active ? acc : (hovered ? 0x44FFFFFF : 0x22000000);
            ctx.fill(x, y, x + w, y + h, bg);
            ctx.fill(x, y, x + w, y + 1, active ? 0xFFFFFFFF : 0x558E7CC3);
            ctx.fill(x, y + h - 1, x + w, y + h, active ? 0xFFFFFFFF : 0x558E7CC3);
            ctx.fill(x, y, x + 1, y + h, active ? 0xFFFFFFFF : 0x558E7CC3);
            ctx.fill(x + w - 1, y, x + w, y + h, active ? 0xFFFFFFFF : 0x558E7CC3);
            String txt = o.label.get();
            int tw = font.getWidth(txt);
            ctx.drawTextWithShadow(font, txt, x + (w - tw) / 2, y + (h - 8) / 2, 0xFFFFFFFF);
            return;
        }

        String sym = switch (o.kind) {
            case K_PREV -> "|<";
            case K_NEXT -> ">|";
            case K_PLAY -> active ? "||" : ">";
            case K_HEART -> active ? "<3" : "+";
            case K_PLUS -> "+";
            case K_MINUS -> "-";
            default -> "";
        };
        if (!sym.isEmpty()) {
            int col = active ? acc : (hovered ? 0xFFFFFFFF : 0xFFD8CFF0);
            int tw = font.getWidth(sym);
            ctx.drawTextWithShadow(font, sym, x + (w - tw) / 2, y + (h - 8) / 2, col);
        }
    }
                }
