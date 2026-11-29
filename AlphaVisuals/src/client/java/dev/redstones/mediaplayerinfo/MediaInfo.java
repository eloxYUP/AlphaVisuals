package dev.redstones.mediaplayerinfo;

public class MediaInfo {
    private final String title;
    private final String artist;
    private final byte[] artworkPng;
    private final long position;
    private final long duration;
    private final boolean playing;

    public MediaInfo(String title, String artist, byte[] artworkPng, long position, long duration, boolean playing) {
        this.title = title != null ? title : "";
        this.artist = artist != null ? artist : "";
        this.artworkPng = artworkPng != null ? artworkPng : new byte[0];
        this.position = position;
        this.duration = duration;
        this.playing = playing;
    }

    public String getTitle() { return title; }
    public String getArtist() { return artist; }
    public byte[] getArtworkPng() { return artworkPng; }
    public long getPosition() { return position; }
    public long getDuration() { return duration; }
    public boolean getPlaying() { return playing; }
}