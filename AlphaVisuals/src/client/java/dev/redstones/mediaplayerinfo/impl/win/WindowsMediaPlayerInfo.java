package dev.redstones.mediaplayerinfo.impl.win;

import dev.redstones.mediaplayerinfo.IMediaSession;
import net.fabricmc.loader.api.FabricLoader;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class WindowsMediaPlayerInfo {
    private static final WindowsMediaPlayerInfo INSTANCE = new WindowsMediaPlayerInfo();
    private static boolean loaded = false;
    private static String loadError = "";

    public static WindowsMediaPlayerInfo getInstance() {
        return INSTANCE;
    }

    public static boolean ensureLoaded() {
        if (loaded) return true;
        try {
            // Чистый путь без кириллицы и пробелов (LoadLibrary в C++ не любит русские буквы в пути)
            Path publicDir = Path.of("C:", "Users", "Public", "AlphaVisuals");
            if (!Files.exists(publicDir)) {
                Files.createDirectories(publicDir);
            }
            Path targetDll = publicDir.resolve("MediaPlayerInfo.dll");

            // 1. Достаём из ресурсов мода (/assets/alphavisuals/MediaPlayerInfo.dll)
            byte[] resourceBytes = null;
            try (InputStream in = WindowsMediaPlayerInfo.class.getResourceAsStream("/assets/alphavisuals/MediaPlayerInfo.dll")) {
                if (in != null) {
                    resourceBytes = in.readAllBytes();
                }
            }

            // 2. Или ищем рядом в config/alphavisuals или в корне проекта
            if (resourceBytes == null) {
                Path fallback = findOnDisk();
                if (fallback != null) {
                    resourceBytes = Files.readAllBytes(fallback);
                }
            }

            if (resourceBytes != null) {
                if (!Files.exists(targetDll) || Files.size(targetDll) != resourceBytes.length) {
                    Files.write(targetDll, resourceBytes);
                }
            }

            if (!Files.isRegularFile(targetDll)) {
                loadError = "Нет MediaPlayerInfo.dll в resources/assets/alphavisuals";
                return false;
            }

            System.load(targetDll.toAbsolutePath().toString());
            loaded = true;
            System.out.println("[AlphaVisuals/DLL] Загружена: " + targetDll);
            return true;
        } catch (Throwable t) {
            String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            int colon = msg.lastIndexOf(':');
            if (colon > 2 && colon < msg.length() - 2) {
                msg = msg.substring(colon + 1).trim();
            }
            loadError = "DLL: " + msg;
            System.out.println("[AlphaVisuals/DLL] Ошибка: " + t.getMessage());
            return false;
        }
    }

    private static Path findOnDisk() {
        Path cfg = FabricLoader.getInstance().getConfigDir().resolve("alphavisuals").resolve("MediaPlayerInfo.dll");
        if (Files.isRegularFile(cfg)) return cfg;
        if (Files.isRegularFile(Path.of("MediaPlayerInfo.dll"))) return Path.of("MediaPlayerInfo.dll");
        if (Files.isRegularFile(Path.of("..", "MediaPlayerInfo.dll"))) return Path.of("..", "MediaPlayerInfo.dll");
        return null;
    }

    public static String getLoadError() {
        return loadError;
    }

    public native List<IMediaSession> getMediaSessions();
}