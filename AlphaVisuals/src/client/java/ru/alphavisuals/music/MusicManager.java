package ru.alphavisuals.music;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.ByteArrayInputStream;
import java.util.HashSet;
import java.util.OptionalDouble;
import java.util.Set;

public class MusicManager {
    private static final Set<String> LIKED_KEYS = new HashSet<>();

    private static volatile WindowsMediaBridge.MediaSnapshot latestSnapshot =
            new WindowsMediaBridge.MediaSnapshot(false, "Запуск MediaPlayerInfo...", "", "", false, 0, 1, System.currentTimeMillis(), null);
    private static volatile byte[] pendingCoverBytes = null;
    private static volatile String pendingCoverKey = "";

    private static MusicTrack currentTrack = null;
    private static Identifier fallbackCoverId = null;
    private static GpuSampler linearSampler = null;

    // Плавный локальный таймер, чтобы время и слова не прыгали назад из-за редкого обновления SMTC
    private static double smoothPosSec = 0.0;
    private static double lastRawPosSec = -1.0;
    private static long lastTickMs = System.currentTimeMillis();

    public static void init() {
        WindowsMediaBridge.start(snapshot -> {
            latestSnapshot = snapshot;
            if (snapshot.active() && snapshot.pngCover() != null && snapshot.pngCover().length > 0) {
                pendingCoverKey = buildKey(snapshot.artist(), snapshot.title());
                pendingCoverBytes = snapshot.pngCover();
            }
        });
    }

    public static void tickRenderThread() {
        long now = System.currentTimeMillis();
        double dt = Math.min(0.1, Math.max(0.0, (now - lastTickMs) / 1000.0));
        lastTickMs = now;

        WindowsMediaBridge.MediaSnapshot snap = latestSnapshot;
        if (!snap.active()) {
            currentTrack = null;
            smoothPosSec = 0.0;
            lastRawPosSec = -1.0;
            return;
        }

        String key = buildKey(snap.artist(), snap.title());
        if (currentTrack == null || !currentTrack.key.equals(key)) {
            MusicTrack track = new MusicTrack(key, snap.title(), snap.artist(), snap.durationSec());
            track.liked = LIKED_KEYS.contains(key);
            currentTrack = track;
            smoothPosSec = snap.positionSec();
            lastRawPosSec = snap.positionSec();
            LyricsFetcher.fetchAsync(track);
        } else {
            // Если пользователь реально перемотал трек (скачок rawPos > 1.8 сек или изменение > 1.2 сек от нашего таймера)
            double raw = snap.positionSec();
            if (Math.abs(raw - lastRawPosSec) > 0.05) {
                lastRawPosSec = raw;
                if (Math.abs(raw - smoothPosSec) > 1.8) {
                    smoothPosSec = raw;
                }
            }
            if (snap.playing()) {
                smoothPosSec += dt;
            }
            smoothPosSec = Math.max(0.0, Math.min(currentTrack.durationSec, smoothPosSec));
        }

        if (pendingCoverBytes != null && pendingCoverKey.equals(currentTrack.key)) {
            byte[] bytes = pendingCoverBytes;
            pendingCoverBytes = null;
            uploadCoverForTrack(currentTrack, bytes);
        }
    }

    public static String getDebugStatus() {
        String s = latestSnapshot.status();
        return (s == null || s.isEmpty()) ? "Ожидание..." : s;
    }

    public static boolean hasActiveTrack() {
        return currentTrack != null && latestSnapshot.active();
    }

    public static MusicTrack getCurrent() {
        return currentTrack;
    }

    public static boolean isPlaying() {
        return latestSnapshot.playing();
    }

    public static double getPositionSec() {
        if (currentTrack == null) return 0.0;
        return Math.max(0.0, Math.min(currentTrack.durationSec, smoothPosSec));
    }

    public static void togglePlay() {
        WindowsMediaBridge.sendCommand("PLAYPAUSE");
    }

    public static void next() {
        WindowsMediaBridge.sendCommand("NEXT");
    }

    public static void prev() {
        WindowsMediaBridge.sendCommand("PREV");
    }

    public static void seek(double progress01) {
        // MediaPlayerInfo 0.1.0 не поддерживает прямой seek в Windows
    }

    public static void toggleLike() {
        if (currentTrack == null) return;
        currentTrack.liked = !currentTrack.liked;
        if (currentTrack.liked) {
            LIKED_KEYS.add(currentTrack.key);
        } else {
            LIKED_KEYS.remove(currentTrack.key);
        }
    }

    public static Set<String> getLikedKeys() {
        return LIKED_KEYS;
    }

    public static void setLikedKeys(Set<String> keys) {
        LIKED_KEYS.clear();
        LIKED_KEYS.addAll(keys);
        if (currentTrack != null) {
            currentTrack.liked = LIKED_KEYS.contains(currentTrack.key);
        }
    }

    public static Identifier getCoverTexture(MusicTrack track) {
        if (track != null && track.coverId != null) {
            return track.coverId;
        }
        return getFallbackCover();
    }

    private static void uploadCoverForTrack(MusicTrack track, byte[] pngBytes) {
        try {
            NativeImage src = NativeImage.read(new ByteArrayInputStream(pngBytes));
            int sw = src.getWidth();
            int sh = src.getHeight();
            int size = 64;
            NativeImage dst = new NativeImage(size, size, false);

            for (int y = 0; y < size; y++) {
                int sy = Math.min(sh - 1, (y * sh) / size);
                for (int x = 0; x < size; x++) {
                    int sx = Math.min(sw - 1, (x * sw) / size);
                    int argb = src.getColorArgb(sx, sy);
                    float a = roundedAlpha(x, y, size, size, 10.0f);
                    int origA = (argb >>> 24) & 0xFF;
                    int newA = Math.round(origA * a);
                    dst.setColorArgb(x, y, (newA << 24) | (argb & 0x00FFFFFF));
                }
            }
            src.close();

            Identifier id = Identifier.of("alphavisuals", "live_cover_" + Integer.toUnsignedString(track.key.hashCode()));
            registerLinearTexture(id, dst);
            track.coverId = id;
        } catch (Exception ignored) {
        }
    }

    private static Identifier getFallbackCover() {
        if (fallbackCoverId != null) return fallbackCoverId;
        int size = 64;
        NativeImage img = new NativeImage(size, size, false);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float t = (x + y) / 128.0f;
                int r = Math.round(244 + (130 - 244) * t);
                int g = Math.round(114 + (35 - 114) * t);
                int b = Math.round(182 + (140 - 182) * t);
                float dx = x - 31.5f, dy = y - 31.5f;
                float dist = (float) Math.sqrt(dx * dx + dy * dy);
                if (dist > 14 && dist < 17) { r = 255; g = 220; b = 240; }
                else if (dist < 5) { r = 255; g = 255; b = 255; }
                int a = Math.round(roundedAlpha(x, y, size, size, 10.0f) * 255.0f);
                img.setColorArgb(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
        fallbackCoverId = Identifier.of("alphavisuals", "music_fallback_cover");
        registerLinearTexture(fallbackCoverId, img);
        return fallbackCoverId;
    }

    private static float roundedAlpha(int x, int y, int w, int h, float r) {
        float px = x + 0.5f;
        float py = y + 0.5f;
        float qx = Math.max(r - px, Math.max(0, px - (w - r)));
        float qy = Math.max(r - py, Math.max(0, py - (h - r)));
        float d = (float) Math.sqrt(qx * qx + qy * qy) - r;
        return Math.max(0.0f, Math.min(1.0f, 0.5f - d));
    }

    private static void registerLinearTexture(Identifier id, NativeImage img) {
        if (linearSampler == null) {
            linearSampler = RenderSystem.getDevice().createSampler(
                    AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                    FilterMode.LINEAR, FilterMode.LINEAR,
                    1, OptionalDouble.empty()
            );
        }
        NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> id.toString(), img) {
            @Override
            public GpuSampler getSampler() {
                return linearSampler;
            }
        };
        tex.upload();
        MinecraftClient.getInstance().getTextureManager().registerTexture(id, tex);
    }

    private static String buildKey(String artist, String title) {
        return (artist == null ? "" : artist.trim()) + "|" + (title == null ? "" : title.trim());
    }

    public static String formatTime(double sec) {
        int s = Math.max(0, (int) Math.floor(sec));
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }
}