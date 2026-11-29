package ru.alphavisuals.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LyricsFetcher {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Pattern LRC_LINE = Pattern.compile("\\[(\\d+):(\\d+(?:\\.\\d+)?)](.*)");
    private static final Map<String, List<MusicTrack.LyricLine>> CACHE = new ConcurrentHashMap<>();

    public static void fetchAsync(MusicTrack track) {
        if (track.title.isEmpty()) {
            track.lyricsLoaded = true;
            return;
        }
        List<MusicTrack.LyricLine> cached = CACHE.get(track.key);
        if (cached != null) {
            track.lyrics = cached;
            track.lyricsLoaded = true;
            return;
        }

        Thread t = new Thread(() -> {
            List<MusicTrack.LyricLine> result = queryLrclib(track.artist, track.title, track.durationSec);
            CACHE.put(track.key, result);
            track.lyrics = result;
            track.lyricsLoaded = true;
        }, "AlphaVisuals-Lyrics");
        t.setDaemon(true);
        t.start();
    }

    private static List<MusicTrack.LyricLine> queryLrclib(String artist, String title, double durationSec) {
        String cleanTitle = cleanTitle(title);
        String cleanArtist = artist == null ? "" : artist.trim();

        if (cleanArtist.isEmpty() && cleanTitle.contains(" - ")) {
            String[] parts = cleanTitle.split(" - ", 2);
            cleanArtist = parts[0].trim();
            cleanTitle = parts[1].trim();
        }
        // Если Яндекс Музыка даёт нескольких артистов через запятую, пробуем также по первому
        String primaryArtist = cleanArtist.contains(",") ? cleanArtist.split(",", 2)[0].trim() : cleanArtist;

        try {
            if (!cleanArtist.isEmpty()) {
                long dur = Math.round(durationSec);
                String url = "https://lrclib.net/api/get?artist_name=" + enc(cleanArtist)
                        + "&track_name=" + enc(cleanTitle)
                        + (dur > 5 ? "&duration=" + dur : "");
                List<MusicTrack.LyricLine> exact = parseSingleObject(get(url));
                if (!exact.isEmpty()) return exact;

                if (!primaryArtist.equals(cleanArtist)) {
                    String url2 = "https://lrclib.net/api/get?artist_name=" + enc(primaryArtist)
                            + "&track_name=" + enc(cleanTitle)
                            + (dur > 5 ? "&duration=" + dur : "");
                    List<MusicTrack.LyricLine> exact2 = parseSingleObject(get(url2));
                    if (!exact2.isEmpty()) return exact2;
                }
            }

            String searchQuery = (primaryArtist + " " + cleanTitle).trim();
            String searchUrl = "https://lrclib.net/api/search?q=" + enc(searchQuery);
            String body = get(searchUrl);
            if (body != null && body.startsWith("[")) {
                JsonArray arr = JsonParser.parseString(body).getAsJsonArray();

                // 1. Сначала ищем syncedLyrics с подходящей длительностью (±10 сек)
                List<MusicTrack.LyricLine> bestSynced = null;
                double bestDiff = Double.MAX_VALUE;
                for (JsonElement el : arr) {
                    if (!el.isJsonObject()) continue;
                    JsonObject obj = el.getAsJsonObject();
                    if (!obj.has("syncedLyrics") || obj.get("syncedLyrics").isJsonNull()) continue;
                    List<MusicTrack.LyricLine> parsed = parseLrc(obj.get("syncedLyrics").getAsString());
                    if (parsed.isEmpty()) continue;

                    double itemDur = obj.has("duration") && !obj.get("duration").isJsonNull()
                            ? obj.get("duration").getAsDouble() : durationSec;
                    double diff = Math.abs(itemDur - durationSec);
                    if (diff < bestDiff) {
                        bestDiff = diff;
                        bestSynced = parsed;
                    }
                }
                if (bestSynced != null) return bestSynced;

                // 2. Если syncedLyrics нет вообще, берём обычный текст
                for (JsonElement el : arr) {
                    if (!el.isJsonObject()) continue;
                    List<MusicTrack.LyricLine> plain = extractPlain(el.getAsJsonObject());
                    if (!plain.isEmpty()) return plain;
                }
            }
        } catch (Exception ignored) {
        }
        return List.of();
    }

    private static String get(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", "AlphaVisuals/1.0 (Minecraft 1.21.11)")
                    .GET()
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() == 200) return resp.body();
        } catch (Exception ignored) {
        }
        return null;
    }

    private static List<MusicTrack.LyricLine> parseSingleObject(String json) {
        if (json == null || !json.startsWith("{")) return List.of();
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        if (obj.has("syncedLyrics") && !obj.get("syncedLyrics").isJsonNull()) {
            List<MusicTrack.LyricLine> synced = parseLrc(obj.get("syncedLyrics").getAsString());
            if (!synced.isEmpty()) return synced;
        }
        return extractPlain(obj);
    }

    private static List<MusicTrack.LyricLine> extractPlain(JsonObject obj) {
        if (obj.has("plainLyrics") && !obj.get("plainLyrics").isJsonNull()) {
            String plain = obj.get("plainLyrics").getAsString();
            List<MusicTrack.LyricLine> lines = new ArrayList<>();
            int idx = 0;
            for (String s : plain.split("\\R")) {
                String trimmed = s.trim();
                if (!trimmed.isEmpty()) {
                    lines.add(new MusicTrack.LyricLine(idx * 4.0, trimmed));
                    idx++;
                }
            }
            return lines;
        }
        return List.of();
    }

    private static List<MusicTrack.LyricLine> parseLrc(String lrc) {
        List<MusicTrack.LyricLine> list = new ArrayList<>();
        for (String raw : lrc.split("\\R")) {
            Matcher m = LRC_LINE.matcher(raw.trim());
            if (m.find()) {
                int min = Integer.parseInt(m.group(1));
                double sec = Double.parseDouble(m.group(2));
                // Убираем пословные LRC-теги вида <00:12.34>
                String text = m.group(3).replaceAll("<\\d+:\\d+(?:\\.\\d+)?>", "").trim();
                if (!text.isEmpty()) {
                    list.add(new MusicTrack.LyricLine(min * 60.0 + sec, text));
                }
            }
        }
        list.sort(Comparator.comparingDouble(MusicTrack.LyricLine::timeSec));
        return list;
    }

    private static String cleanTitle(String t) {
        return t.replaceAll("(?i)\\s*[(\\[](official|lyric|audio|video|music video|clip|hd|4k|feat\\.?.*?)[)\\]]", "").trim();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}