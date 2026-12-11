package com.localsong;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.Command;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.util.InputUtil;
import net.minecraft.resource.ResourcePackManager;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

public class LocalsongClient implements ClientModInitializer {
    public static final String NS = "localsong";
    private static final String PACK = "Localsong";
    private static final Logger LOGGER = LoggerFactory.getLogger("localsong");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static class Track {
        public String id;
        public String file;
        public String title;
        public boolean cover;
        public int cw;
        public int ch;
        public long ms;
    }

    public static class Playlist {
        public String name;
        public List<String> ids = new ArrayList<>();

        public Playlist(String name) {
            this.name = name;
        }
    }

    private static class Data {
        List<Track> tracks = new ArrayList<>();
        List<Playlist> playlists = new ArrayList<>();
        List<String> favs = new ArrayList<>();
        boolean shuffle = false;
        int repeat = 1;
        boolean mini = true;
    }

    public static final String[] REPEAT = {"выкл", "все", "один"};

    public static final List<Track> TRACKS = new ArrayList<>();
    public static final List<Playlist> PLAYLISTS = new ArrayList<>();
    public static final Set<String> FAVS = new LinkedHashSet<>();
    public static boolean shuffle = false;
    public static int repeat = 1;
    public static boolean mini = true;
    public static int selPl = -1;

    public static Track current;
    public static boolean playing;
    public static long elapsed;
    public static String queueName = "Библиотека";
    public static long toastStart;
    public static volatile String status = "";
    public static volatile boolean busy;

    private static SoundInstance instance;
    private static final List<String> source = new ArrayList<>();
    private static final List<String> queue = new ArrayList<>();
    private static int qpos = -1;
    private static KeyBinding openKey;

    @Override
    public void onInitializeClient() {
        try {
            Files.createDirectories(musicDir());
        } catch (Exception ignored) {
        }
        load();

        KeyBinding.Category cat = KeyBinding.Category.create(Identifier.of(NS, "main"));
        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.localsong.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_M, cat));

        ClientTickEvents.END_CLIENT_TICK.register(LocalsongClient::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> save());
        HudRenderCallback.EVENT.register((ctx, tickCounter) -> LocalsongHud.render(ctx));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("localsong").executes(ctx -> {
                    MinecraftClient mc = ctx.getSource().getClient();
                    mc.send(() -> mc.setScreen(new LocalsongScreen()));
                    return Command.SINGLE_SUCCESS;
                })));
    }

    // ---------- воспроизведение ----------

    private static void tick(MinecraftClient c) {
        while (openKey.wasPressed()) {
            if (c.currentScreen == null && c.player != null) {
                c.setScreen(new LocalsongScreen());
            }
        }
        if (!playing) {
            return;
        }
        c.getMusicTracker().stop();
        if (!c.isPaused()) {
            elapsed++;
        }
        if (elapsed > 20 && instance != null && !c.getSoundManager().isPlaying(instance)) {
            onEnded(c);
        }
    }

    private static void onEnded(MinecraftClient c) {
        if (elapsed < 100) {
            status = "Трек не запустился. Включи ресурс-пак Localsong в настройках";
            stop(c);
            return;
        }
        if (repeat == 2) {
            start(c, qpos);
            return;
        }
        int next = qpos + 1;
        if (next >= queue.size()) {
            if (repeat == 1) {
                next = 0;
            } else {
                stop(c);
                return;
            }
        }
        start(c, next);
    }

    public static void play(Track t, List<String> ids, String name) {
        MinecraftClient c = MinecraftClient.getInstance();
        source.clear();
        source.addAll(ids);
        if (!source.contains(t.id)) {
            source.add(0, t.id);
        }
        queueName = name;
        buildQueue(t.id);
        start(c, queue.indexOf(t.id));
    }

    private static void buildQueue(String firstId) {
        queue.clear();
        if (shuffle) {
            List<String> rest = new ArrayList<>(source);
            rest.remove(firstId);
            Collections.shuffle(rest);
            queue.add(firstId);
            queue.addAll(rest);
        } else {
            queue.addAll(source);
        }
    }

    private static void start(MinecraftClient c, int pos) {
        if (pos < 0 || pos >= queue.size()) {
            return;
        }
        Track t = byId(queue.get(pos));
        if (t == null) {
            return;
        }
        stopSound(c);
        qpos = pos;
        current = t;
        SoundEvent ev = SoundEvent.of(Identifier.of(NS, t.id));
        instance = PositionedSoundInstance.music(ev);
        c.getSoundManager().play(instance);
        playing = true;
        elapsed = 0;
        toastStart = System.currentTimeMillis();
        status = "";
    }

    private static void stopSound(MinecraftClient c) {
        if (instance != null) {
            c.getSoundManager().stop(instance);
            instance = null;
        }
    }

    public static void stop(MinecraftClient c) {
        stopSound(c);
        playing = false;
    }

    public static void toggle(MinecraftClient c) {
        if (playing) {
            stop(c);
        } else if (current != null && !queue.isEmpty()) {
            start(c, Math.max(0, qpos));
        } else if (!TRACKS.isEmpty()) {
            play(TRACKS.get(0), allIds(), "Библиотека");
        }
    }

    public static void next(MinecraftClient c) {
        if (queue.isEmpty()) {
            return;
        }
        int n = qpos + 1;
        if (n >= queue.size()) {
            n = 0;
        }
        start(c, n);
    }

    public static void prev(MinecraftClient c) {
        if (queue.isEmpty()) {
            return;
        }
        if (elapsed > 60) {
            start(c, qpos);
            return;
        }
        int n = qpos - 1;
        if (n < 0) {
            n = queue.size() - 1;
        }
        start(c, n);
    }

    public static void toggleShuffle() {
        shuffle = !shuffle;
        if (current != null && !source.isEmpty()) {
            buildQueue(current.id);
            qpos = Math.max(0, queue.indexOf(current.id));
        }
        save();
    }

    public static void cycleRepeat() {
        repeat = (repeat + 1) % 3;
        save();
    }

    public static void toggleMini() {
        mini = !mini;
        save();
    }

    public static int queuePos() {
        return qpos;
    }

    public static int queueSize() {
        return queue.size();
    }

    // ---------- избранное и плейлисты ----------

    public static boolean isFav(String id) {
        return FAVS.contains(id);
    }

    public static void toggleFav(String id) {
        if (!FAVS.remove(id)) {
            FAVS.add(id);
        }
        save();
    }

    public static List<String> allIds() {
        List<String> out = new ArrayList<>();
        for (Track t : TRACKS) {
            out.add(t.id);
        }
        return out;
    }

    public static Track byId(String id) {
        for (Track t : TRACKS) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }

    public static void createPlaylist(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) {
            n = "Плейлист " + (PLAYLISTS.size() + 1);
        }
        PLAYLISTS.add(new Playlist(n));
        selPl = PLAYLISTS.size() - 1;
        save();
    }

    public static void deletePlaylist(int idx) {
        if (idx >= 0 && idx < PLAYLISTS.size()) {
            PLAYLISTS.remove(idx);
            selPl = PLAYLISTS.isEmpty() ? -1 : Math.min(idx, PLAYLISTS.size() - 1);
            save();
        }
    }

    public static boolean addToPlaylist(int idx, String id) {
        if (idx < 0 || idx >= PLAYLISTS.size()) {
            return false;
        }
        Playlist pl = PLAYLISTS.get(idx);
        if (pl.ids.contains(id)) {
            return false;
        }
        pl.ids.add(id);
        save();
        return true;
    }

    public static void removeFromPlaylist(int idx, String id) {
        if (idx >= 0 && idx < PLAYLISTS.size()) {
            PLAYLISTS.get(idx).ids.remove(id);
            save();
        }
    }

    public static String selName() {
        return selPl >= 0 && selPl < PLAYLISTS.size() ? PLAYLISTS.get(selPl).name : "нет";
    }

    public static String formatMs(long ms) {
        long s = Math.max(0, ms / 1000);
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    // ---------- библиотека и ресурс-пак ----------

    public static Path musicDir() {
        return FabricLoader.getInstance().getGameDir().resolve("localsong");
    }

    public static void rebuild(MinecraftClient c) {
        if (busy) {
            return;
        }
        busy = true;
        status = "Сканирую папку localsong...";
        final Path pack = c.getResourcePackDir().resolve(PACK);
        Thread th = new Thread(() -> {
            try {
                List<Track> found = doRebuild(pack);
                c.execute(() -> finishRebuild(c, found));
            } catch (Exception e) {
                LOGGER.warn("Ошибка обновления библиотеки", e);
                status = "Ошибка: " + e.getMessage();
            } finally {
                busy = false;
            }
        }, "localsong-rebuild");
        th.setDaemon(true);
        th.start();
    }

    private static List<Track> doRebuild(Path pack) throws Exception {
        Path dir = musicDir();
        Files.createDirectories(dir);
        List<Path> files = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".ogg"))
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .forEach(files::add);
        }

        Path assets = pack.resolve("assets").resolve(NS);
        Path sounds = assets.resolve("sounds");
        Path covers = assets.resolve("textures").resolve("gui").resolve("cover");
        Files.createDirectories(sounds);
        Files.createDirectories(covers);

        List<Track> found = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        JsonObject root = new JsonObject();
        int n = 0;

        for (Path p : files) {
            n++;
            String file = p.getFileName().toString();
            String base = file.substring(0, file.length() - 4);
            String id = "t" + String.format("%08x", base.toLowerCase(Locale.ROOT).hashCode());
            while (!ids.add(id)) {
                id = id + "x";
            }
            status = "Копирую " + n + " из " + files.size() + ": " + base;

            copyIfNeeded(p, sounds.resolve(id + ".ogg"));

            Track t = new Track();
            t.id = id;
            t.file = file;
            t.title = base;
            t.ms = readDurationMs(p);

            Path png = null;
            for (String ext : new String[]{".png", ".PNG", ".Png"}) {
                Path cand = dir.resolve(base + ext);
                if (Files.isRegularFile(cand)) {
                    png = cand;
                    break;
                }
            }
            Path coverOut = covers.resolve(id + ".png");
            if (png != null) {
                int[] size = readPngSize(png);
                if (size != null) {
                    copyIfNeeded(png, coverOut);
                    t.cover = true;
                    t.cw = size[0];
                    t.ch = size[1];
                }
            }
            if (!t.cover) {
                Files.deleteIfExists(coverOut);
            }

            JsonObject entry = new JsonObject();
            JsonArray arr = new JsonArray();
            JsonObject snd = new JsonObject();
            snd.addProperty("name", NS + ":" + id);
            snd.addProperty("stream", true);
            arr.add(snd);
            entry.add("sounds", arr);
            root.add(id, entry);

            found.add(t);
        }

        cleanDir(sounds, ids, ".ogg");
        cleanDir(covers, ids, ".png");

        Files.writeString(assets.resolve("sounds.json"), GSON.toJson(root), StandardCharsets.UTF_8);
        Files.writeString(pack.resolve("pack.mcmeta"),
                "{\"pack\":{\"description\":\"Localsong tracks\",\"pack_format\":75,"
                        + "\"min_format\":69,\"max_format\":99}}", StandardCharsets.UTF_8);
        return found;
    }

    private static void cleanDir(Path dir, Set<String> keepIds, String ext) throws Exception {
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> all = new ArrayList<>();
            s.forEach(all::add);
            for (Path p : all) {
                String name = p.getFileName().toString();
                if (name.endsWith(ext) && !keepIds.contains(name.substring(0, name.length() - ext.length()))) {
                    Files.deleteIfExists(p);
                }
            }
        }
    }

    private static void copyIfNeeded(Path src, Path dst) throws Exception {
        if (Files.exists(dst) && Files.size(dst) == Files.size(src)) {
            return;
        }
        Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
    }

    private static int[] readPngSize(Path p) {
        try (RandomAccessFile f = new RandomAccessFile(p.toFile(), "r")) {
            byte[] b = new byte[24];
            f.readFully(b);
            if ((b[0] & 0xFF) != 0x89 || b[1] != 'P' || b[2] != 'N' || b[3] != 'G') {
                return null;
            }
            int w = ((b[16] & 0xFF) << 24) | ((b[17] & 0xFF) << 16) | ((b[18] & 0xFF) << 8) | (b[19] & 0xFF);
            int h = ((b[20] & 0xFF) << 24) | ((b[21] & 0xFF) << 16) | ((b[22] & 0xFF) << 8) | (b[23] & 0xFF);
            if (w <= 0 || h <= 0) {
                return null;
            }
            return new int[]{w, h};
        } catch (Exception e) {
            return null;
        }
    }

    private static long readDurationMs(Path p) {
        try (RandomAccessFile f = new RandomAccessFile(p.toFile(), "r")) {
            byte[] head = new byte[512];
            int n = f.read(head);
            int rate = 0;
            for (int i = 0; i + 16 < n; i++) {
                if (head[i] == 1 && head[i + 1] == 'v' && head[i + 2] == 'o' && head[i + 3] == 'r'
                        && head[i + 4] == 'b' && head[i + 5] == 'i' && head[i + 6] == 's') {
                    rate = (head[i + 12] & 0xFF) | ((head[i + 13] & 0xFF) << 8)
                            | ((head[i + 14] & 0xFF) << 16) | ((head[i + 15] & 0xFF) << 24);
                    break;
                }
            }
            long len = f.length();
            int tail = (int) Math.min(len, 65536);
            byte[] t = new byte[tail];
            f.seek(len - tail);
            f.readFully(t);
            for (int j = tail - 14; j >= 0; j--) {
                if (t[j] == 'O' && t[j + 1] == 'g' && t[j + 2] == 'g' && t[j + 3] == 'S') {
                    long g = 0;
                    for (int k = 7; k >= 0; k--) {
                        g = (g << 8) | (t[j + 6 + k] & 0xFF);
                    }
                    if (g > 0 && rate > 0) {
                        return g * 1000L / rate;
                    }
                    return 0;
                }
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    private static void finishRebuild(MinecraftClient c, List<Track> found) {
        TRACKS.clear();
        TRACKS.addAll(found);
        for (Playlist pl : PLAYLISTS) {
            pl.ids.removeIf(id -> byId(id) == null);
        }
        FAVS.removeIf(id -> byId(id) == null);
        if (current != null && byId(current.id) == null) {
            stop(c);
            current = null;
        }
        save();
        if (found.isEmpty()) {
            status = "В папке localsong нет .ogg файлов";
            return;
        }
        status = "Готово, треков: " + found.size() + ". Загружаю ресурсы...";
        applyPack(c);
    }

    private static void applyPack(MinecraftClient c) {
        try {
            ResourcePackManager m = c.getResourcePackManager();
            m.scanPacks();
            String id = "file/" + PACK;
            if (m.getEnabledIds().contains(id)) {
                c.reloadResources();
                status = "Готово. Ресурсы перезагружаются, подожди пару секунд";
            } else if (m.enable(id)) {
                c.options.refreshResourcePacks(m);
                status = "Пак включён, ресурсы перезагружаются";
            } else {
                status = "Пак создан. Включи Localsong в Настройки - Ресурспаки";
            }
        } catch (Exception e) {
            LOGGER.warn("Не удалось включить пак", e);
            status = "Пак создан. Включи Localsong в Настройки - Ресурспаки";
        }
    }

    // ---------- сохранение ----------

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("localsong.json");
    }

    public static void save() {
        try {
            Data d = new Data();
            d.tracks = TRACKS;
            d.playlists = PLAYLISTS;
            d.favs = new ArrayList<>(FAVS);
            d.shuffle = shuffle;
            d.repeat = repeat;
            d.mini = mini;
            Files.writeString(file(), GSON.toJson(d), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("Не удалось сохранить данные", e);
        }
    }

    private static void load() {
        Path f = file();
        if (!Files.exists(f)) {
            return;
        }
                try {
            String json = Files.readString(f, StandardCharsets.UTF_8);
            Data d = GSON.fromJson(json, Data.class);
            if (d == null) {
                return;
            }
            TRACKS.clear();
            if (d.tracks != null) {
                TRACKS.addAll(d.tracks);
            }
            PLAYLISTS.clear();
            if (d.playlists != null) {
                PLAYLISTS.addAll(d.playlists);
            }
            FAVS.clear();
            if (d.favs != null) {
                FAVS.addAll(d.favs);
            }
            shuffle = d.shuffle;
            repeat = d.repeat;
            mini = d.mini;
            selPl = PLAYLISTS.isEmpty() ? -1 : Math.min(selPl, PLAYLISTS.size() - 1);
        } catch (Exception e) {
            LOGGER.warn("Не удалось загрузить данные", e);
        }
    }
}
