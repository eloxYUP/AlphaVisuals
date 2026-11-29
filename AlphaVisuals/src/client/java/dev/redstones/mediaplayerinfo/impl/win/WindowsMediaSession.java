package dev.redstones.mediaplayerinfo.impl.win;

import dev.redstones.mediaplayerinfo.IMediaSession;
import dev.redstones.mediaplayerinfo.MediaInfo;

public class WindowsMediaSession implements IMediaSession {
    private final MediaInfo media;
    private final String owner;
    private final int id;

    public WindowsMediaSession(MediaInfo media, String owner, int id) {
        this.media = media;
        this.owner = owner != null ? owner : "";
        this.id = id;
    }

    @Override
    public String getOwner() { return owner; }

    @Override
    public MediaInfo getMedia() { return media; }

    @Override
    public native void play();

    @Override
    public native void pause();

    @Override
    public native void playPause();

    @Override
    public native void stop();

    @Override
    public native void next();

    @Override
    public native void previous();
}