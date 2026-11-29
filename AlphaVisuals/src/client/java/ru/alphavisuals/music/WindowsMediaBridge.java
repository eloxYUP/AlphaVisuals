package ru.alphavisuals.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.redstones.mediaplayerinfo.IMediaSession;
import dev.redstones.mediaplayerinfo.MediaInfo;
import dev.redstones.mediaplayerinfo.impl.win.WindowsMediaPlayerInfo;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public class WindowsMediaBridge {
    public record MediaSnapshot(
            boolean active,
            String status,
            String title,
            String artist,
            boolean playing,
            double positionSec,
            double durationSec,
            long updatedAtMs,
            byte[] pngCover
    ) {}

    private static ScheduledExecutorService dllExecutor;
    private static volatile IMediaSession activeDllSession;
    private static String lastKey = "";

    private static Process psProcess;
    private static Path cmdFilePath;
    private static volatile boolean psRunning = false;
    private static final ExecutorService CMD_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "AlphaVisuals-MediaCmd");
        t.setDaemon(true);
        return t;
    });

    private static final String PS_SCRIPT = """
            $ErrorActionPreference = 'SilentlyContinue'
            [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
            [Console]::Out.WriteLine('{"active":false,"status":"SMTC (Win11)..."}')
            [Console]::Out.Flush()

            Add-Type -AssemblyName System.Runtime.WindowsRuntime
            Add-Type -AssemblyName System.Drawing
            [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime] | Out-Null
            [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties, Windows.Media.Control, ContentType=WindowsRuntime] | Out-Null
            [Windows.Storage.Streams.DataReader, Windows.Storage.Streams, ContentType=WindowsRuntime] | Out-Null
            [Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType=WindowsRuntime] | Out-Null

            $asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
                $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
            })[0]

            function Await($WinRtTask, $ResultType) {
                if ($null -eq $WinRtTask) { return $null }
                $asTask = $asTaskGeneric.MakeGenericMethod($ResultType)
                $netTask = $asTask.Invoke($null, @($WinRtTask))
                if (-not $netTask.Wait(4000)) { return $null }
                return $netTask.Result
            }

            $mgr = $null
            try {
                $mgr = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
            } catch {}

            $cmdFile = $env:ALPHA_SMTC_CMD
            $lastKey = ""
            $cachedCover = ""

            function PickSession() {
                if ($null -eq $mgr) { return $null }
                $sessions = @($mgr.GetSessions())
                foreach ($s in $sessions) {
                    try {
                        if ($s.GetPlaybackInfo().PlaybackStatus.ToString() -eq 'Playing') { return $s }
                    } catch {}
                }
                $cur = $mgr.GetCurrentSession()
                if ($null -ne $cur) { return $cur }
                if ($sessions.Count -gt 0) { return $sessions[0] }
                return $null
            }

            while ($true) {
                if ($cmdFile -and (Test-Path $cmdFile)) {
                    $cmds = Get-Content -Path $cmdFile -Encoding UTF8
                    Remove-Item -Path $cmdFile -Force
                    $s = PickSession
                    if ($null -ne $s) {
                        foreach ($cmd in $cmds) {
                            try {
                                if ($cmd -eq 'PLAYPAUSE') { Await ($s.TryTogglePlayPauseAsync()) ([bool]) | Out-Null }
                                elseif ($cmd -eq 'NEXT') { Await ($s.TrySkipNextAsync()) ([bool]) | Out-Null }
                                elseif ($cmd -eq 'PREV') { Await ($s.TrySkipPreviousAsync()) ([bool]) | Out-Null }
                                elseif ($cmd.StartsWith('SEEK:')) {
                                    $sec = [double]::Parse($cmd.Substring(5), [System.Globalization.CultureInfo]::InvariantCulture)
                                    $ticks = [int64]([TimeSpan]::FromSeconds($sec).Ticks)
                                    Await ($s.TryChangePlaybackPositionAsync($ticks)) ([bool]) | Out-Null
                                }
                            } catch {}
                        }
                    }
                }

                $session = PickSession
                $emitted = $false
                $diagStatus = if ($null -eq $mgr) { "SMTC недоступен" } else { "SMTC: " + @($mgr.GetSessions()).Count + " сессий" }

                if ($null -ne $session) {
                    try {
                        $props = Await ($session.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
                        $pb = $session.GetPlaybackInfo()
                        $tl = $session.GetTimelineProperties()

                        $title = if ($props -and $props.Title) { $props.Title } else { "" }
                        $artist = if ($props -and $props.Artist) { $props.Artist } else { "" }

                        if ($title.Length -gt 0) {
                            $playing = ($pb.PlaybackStatus.ToString() -eq 'Playing')
                            $dur = [math]::Max(1.0, $tl.EndTime.TotalSeconds)
                            $pos = $tl.Position.TotalSeconds
                            if ($playing) {
                                $elapsed = ([DateTimeOffset]::UtcNow - $tl.LastUpdatedTime).TotalSeconds
                                if ($elapsed -gt 0 -and $elapsed -lt 3600) { $pos += $elapsed }
                            }
                            $pos = [math]::Max(0.0, [math]::Min($dur, $pos))

                            $key = "$artist|$title"
                            $coverOut = ""
                            if ($key -ne $lastKey) {
                                $lastKey = $key
                                $cachedCover = ""
                                if ($null -ne $props.Thumbnail) {
                                    try {
                                        $stream = Await ($props.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
                                        $sz = [uint32]$stream.Size
                                        if ($sz -gt 0 -and $sz -lt 4194304) {
                                            $reader = [Windows.Storage.Streams.DataReader]::new($stream.GetInputStreamAt(0))
                                            Await ($reader.LoadAsync($sz)) ([uint32]) | Out-Null
                                            $bytes = New-Object byte[] $sz
                                            $reader.ReadBytes($bytes)
                                            $reader.Dispose()

                                            $msIn = [System.IO.MemoryStream]::new($bytes)
                                            $bmp = [System.Drawing.Image]::FromStream($msIn)
                                            $res = New-Object System.Drawing.Bitmap(64, 64)
                                            $g = [System.Drawing.Graphics]::FromImage($res)
                                            $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
                                            $g.DrawImage($bmp, 0, 0, 64, 64)
                                            $g.Dispose(); $bmp.Dispose(); $msIn.Dispose()

                                            $msOut = New-Object System.IO.MemoryStream
                                            $res.Save($msOut, [System.Drawing.Imaging.ImageFormat]::Png)
                                            $res.Dispose()
                                            $cachedCover = [Convert]::ToBase64String($msOut.ToArray())
                                            $msOut.Dispose()
                                        }
                                        $stream.Dispose()
                                    } catch {}
                                }
                                $coverOut = $cachedCover
                            }

                            $obj = [ordered]@{
                                active = $true
                                status = "OK"
                                title = $title
                                artist = $artist
                                playing = $playing
                                pos = [math]::Round($pos, 2)
                                dur = [math]::Round($dur, 2)
                                cover = $coverOut
                            }
                            [Console]::Out.WriteLine(($obj | ConvertTo-Json -Compress))
                            $emitted = $true
                        }
                    } catch {}
                }

                if (-not $emitted) {
                    $lastKey = ""
                    $cachedCover = ""
                    $obj = [ordered]@{
                        active = $false
                        status = $diagStatus
                    }
                    [Console]::Out.WriteLine(($obj | ConvertTo-Json -Compress))
                }

                [Console]::Out.Flush()
                Start-Sleep -Milliseconds 350
            }
            """;

    public static void start(Consumer<MediaSnapshot> onSnapshot) {
        if (dllExecutor != null || psRunning) return;
        String os = System.getProperty("os.name", "").toLowerCase();
        if (!os.contains("win")) {
            onSnapshot.accept(new MediaSnapshot(false, "Только Windows", "", "", false, 0, 1, System.currentTimeMillis(), null));
            return;
        }

        Thread initThread = new Thread(() -> {
            if (WindowsMediaPlayerInfo.ensureLoaded()) {
                startDllPoller(onSnapshot);
            } else {
                System.out.println("[AlphaVisuals/Media] DLL недоступна (" + WindowsMediaPlayerInfo.getLoadError() + "), включаем системный SMTC-мост.");
                startSignedPowerShellBridge(onSnapshot);
            }
        }, "AlphaVisuals-MediaInit");
        initThread.setDaemon(true);
        initThread.start();
    }

    private static void startDllPoller(Consumer<MediaSnapshot> onSnapshot) {
        dllExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "AlphaVisuals-MediaDLL");
            t.setDaemon(true);
            return t;
        });

        dllExecutor.scheduleAtFixedRate(() -> {
            try {
                List<IMediaSession> sessions = WindowsMediaPlayerInfo.getInstance().getMediaSessions();
                if (sessions == null || sessions.isEmpty()) {
                    activeDllSession = null;
                    lastKey = "";
                    onSnapshot.accept(new MediaSnapshot(false, "Включите трек в плеере", "", "", false, 0, 1, System.currentTimeMillis(), null));
                    return;
                }

                IMediaSession best = null;
                MediaInfo bestInfo = null;
                for (IMediaSession s : sessions) {
                    if (s == null) continue;
                    MediaInfo info = s.getMedia();
                    if (info == null || info.getTitle() == null || info.getTitle().isEmpty()) continue;
                    if (info.getPlaying()) {
                        best = s;
                        bestInfo = info;
                        break;
                    }
                    if (best == null) {
                        best = s;
                        bestInfo = info;
                    }
                }

                if (best == null || bestInfo == null) {
                    activeDllSession = null;
                    lastKey = "";
                    onSnapshot.accept(new MediaSnapshot(false, "Ожидание трека...", "", "", false, 0, 1, System.currentTimeMillis(), null));
                    return;
                }

                activeDllSession = best;
                String title = bestInfo.getTitle();
                String artist = bestInfo.getArtist();
                boolean playing = bestInfo.getPlaying();

                double pos = Math.max(0.0, bestInfo.getPosition());
                double dur = Math.max(1.0, bestInfo.getDuration());
                if (dur > 36000.0) {
                    pos /= 1000.0;
                    dur /= 1000.0;
                }

                String key = artist + "|" + title;
                byte[] cover = null;
                if (!key.equals(lastKey)) {
                    lastKey = key;
                    cover = bestInfo.getArtworkPng();
                }

                onSnapshot.accept(new MediaSnapshot(true, "OK", title, artist, playing, pos, dur, System.currentTimeMillis(), cover));
            } catch (Throwable e) {
                activeDllSession = null;
                onSnapshot.accept(new MediaSnapshot(false, "Err: " + e.getMessage(), "", "", false, 0, 1, System.currentTimeMillis(), null));
            }
        }, 0, 350, TimeUnit.MILLISECONDS);
    }

    private static void startSignedPowerShellBridge(Consumer<MediaSnapshot> onSnapshot) {
        psRunning = true;
        Thread worker = new Thread(() -> {
            try {
                Path dir = FabricLoader.getInstance().getConfigDir().resolve("alphavisuals");
                Files.createDirectories(dir);
                cmdFilePath = dir.resolve("smtc_cmd.txt");
                Files.deleteIfExists(cmdFilePath);

                String encoded = Base64.getEncoder().encodeToString(PS_SCRIPT.getBytes(StandardCharsets.UTF_16LE));
                ProcessBuilder pb = new ProcessBuilder(
                        "powershell.exe", "-MTA", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded
                );
                pb.environment().put("ALPHA_SMTC_CMD", cmdFilePath.toAbsolutePath().toString());
                pb.redirectErrorStream(true);
                psProcess = pb.start();
                psProcess.getOutputStream().close();

                try (BufferedReader reader = new BufferedReader(new InputStreamReader(psProcess.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while (psRunning && (line = reader.readLine()) != null) {
                        line = line.trim();
                        if (!line.startsWith("{")) continue;
                        try {
                            JsonObject json = JsonParser.parseString(line).getAsJsonObject();
                            boolean active = json.has("active") && json.get("active").getAsBoolean();
                            String status = json.has("status") ? json.get("status").getAsString() : "";
                            if (!active) {
                                onSnapshot.accept(new MediaSnapshot(false, status, "", "", false, 0, 1, System.currentTimeMillis(), null));
                                continue;
                            }
                            String title = json.get("title").getAsString();
                            String artist = json.get("artist").getAsString();
                            boolean playing = json.get("playing").getAsBoolean();
                            double pos = json.get("pos").getAsDouble();
                            double dur = json.get("dur").getAsDouble();
                            byte[] coverBytes = null;
                            if (json.has("cover") && !json.get("cover").getAsString().isEmpty()) {
                                coverBytes = Base64.getDecoder().decode(json.get("cover").getAsString());
                            }
                            onSnapshot.accept(new MediaSnapshot(true, status, title, artist, playing, pos, dur, System.currentTimeMillis(), coverBytes));
                        } catch (Exception ignored) {
                        }
                    }
                }
            } catch (Exception e) {
                onSnapshot.accept(new MediaSnapshot(false, "SMTC Err: " + e.getMessage(), "", "", false, 0, 1, System.currentTimeMillis(), null));
            }
        }, "AlphaVisuals-SMTC");
        worker.setDaemon(true);
        worker.start();
    }

    public static void sendCommand(String cmd) {
        if (psRunning && cmdFilePath != null) {
            try {
                Files.writeString(cmdFilePath, cmd + System.lineSeparator(), StandardCharsets.UTF_8);
            } catch (Exception ignored) {
            }
            return;
        }

        // При работе через MediaPlayerInfo.dll:
        // PLAYPAUSE/NEXT/PREV пробуем через DLL; если DLL бросила ошибку или пришёл SEEK -> делаем через WinRT
        CMD_EXECUTOR.execute(() -> {
            if (!cmd.startsWith("SEEK:") && dllExecutor != null && activeDllSession != null) {
                try {
                    switch (cmd) {
                        case "PLAYPAUSE" -> { activeDllSession.playPause(); return; }
                        case "NEXT" -> { activeDllSession.next(); return; }
                        case "PREV" -> { activeDllSession.previous(); return; }
                    }
                } catch (Throwable t) {
                    System.out.println("[AlphaVisuals/Media] DLL cmd fallback: " + t.getMessage());
                }
            }
            sendWinRtCommandOneShot(cmd);
        });
    }

    private static void sendWinRtCommandOneShot(String cmd) {
        String action;
        if (cmd.equals("PLAYPAUSE")) action = "$s.TryTogglePlayPauseAsync()";
        else if (cmd.equals("NEXT")) action = "$s.TrySkipNextAsync()";
        else if (cmd.equals("PREV")) action = "$s.TrySkipPreviousAsync()";
        else if (cmd.startsWith("SEEK:")) {
            String sec = cmd.substring(5);
            action = "$s.TryChangePlaybackPositionAsync([int64]([TimeSpan]::FromSeconds(" + sec + ").Ticks))";
        } else {
            return;
        }

        String oneShot = """
                Add-Type -AssemblyName System.Runtime.WindowsRuntime
                [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime] | Out-Null
                $asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
                function Aw($t, $rt) { $m = $asTask.MakeGenericMethod($rt); $nt = $m.Invoke($null, @($t)); $nt.Wait(2000) | Out-Null; return $nt.Result }
                $mgr = Aw ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
                $s = $null
                foreach ($it in @($mgr.GetSessions())) { if ($it.GetPlaybackInfo().PlaybackStatus.ToString() -eq 'Playing') { $s = $it; break } }
                if ($null -eq $s) { $s = $mgr.GetCurrentSession() }
                if ($null -eq $s -and @($mgr.GetSessions()).Count -gt 0) { $s = @($mgr.GetSessions())[0] }
                if ($null -ne $s) { Aw (%s) ([bool]) | Out-Null }
                """.formatted(action);

        try {
            String encoded = Base64.getEncoder().encodeToString(oneShot.getBytes(StandardCharsets.UTF_16LE));
            Process p = new ProcessBuilder("powershell.exe", "-MTA", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded).start();
            p.waitFor(3, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
    }

    public static void shutdown() {
        psRunning = false;
        CMD_EXECUTOR.shutdownNow();
        if (dllExecutor != null) {
            dllExecutor.shutdownNow();
            dllExecutor = null;
        }
        if (psProcess != null) {
            psProcess.destroyForcibly();
            psProcess = null;
        }
    }
}