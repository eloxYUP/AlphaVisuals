package ru.alphavisuals.music;

import net.minecraft.util.Identifier;

import java.util.List;

public class MusicTrack {
    public record LyricLine(double timeSec, String text) {}

    public final String key;
    public final String title;
    public final String artist;
    public final double durationSec;

    public Identifier coverId;
    public boolean liked;
    public List<LyricLine> lyrics = List.of();
    public boolean lyricsLoaded = false;

    public MusicTrack(String key, String title, String artist, double durationSec) {
        this.key = key;
        this.title = title;
        this.artist = artist;
        this.durationSec = Math.max(1.0, durationSec);
    }

    public String getCurrentLyric(double currentSec) {
        if (!lyricsLoaded) return "Поиск текста песни...";
        if (lyrics.isEmpty()) return "Текст не найден";

        String active = lyrics.get(0).text();
        for (LyricLine line : lyrics) {
            if (currentSec >= line.timeSec()) {
                active = line.text();
            } else {
                break;
            }
        }
        return active;
    }

    public String getNextLyric(double currentSec) {
        if (!lyricsLoaded || lyrics.isEmpty()) return "";
        for (LyricLine line : lyrics) {
            if (line.timeSec() > currentSec) {
                return line.text();
            }
        }
        return "";
    }
}