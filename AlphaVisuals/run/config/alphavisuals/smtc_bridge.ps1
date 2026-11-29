[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
[Console]::InputEncoding = [System.Text.Encoding]::UTF8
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
    $asTask = $asTaskGeneric.MakeGenericMethod($ResultType)
    $netTask = $asTask.Invoke($null, @($WinRtTask))
    $netTask.Wait(-1) | Out-Null
    return $netTask.Result
}

$mgr = $null
$initErr = ""
try {
    $mgr = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
} catch {
    $initErr = $_.Exception.Message
}

$cmdTask = [Console]::In.ReadLineAsync()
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

function TryBrowserWindowFallback() {
    $procs = Get-Process -Name chrome, msedge, browser, opera, brave, firefox, yandex, vivaldi -ErrorAction SilentlyContinue
    foreach ($p in $procs) {
        $t = $p.MainWindowTitle
        if ([string]::IsNullOrWhiteSpace($t)) { continue }
        if ($t -match '(YouTube|Яндекс|ВКонтакте|VK|Музыка|Music|SoundCloud|Spotify|Deezer|Rutube|Twitch|Звук)') {
            $clean = $t -replace '\s[-—]\s(Google Chrome|Microsoft Edge|Yandex|Яндекс Браузер|Opera|Brave|Mozilla Firefox|Vivaldi)$', ''
            $clean = $clean -replace '\s[-—]\s(YouTube|Яндекс Музыка|SoundCloud|ВКонтакте)$', ''
            return $clean.Trim()
        }
    }
    return ""
}

while ($true) {
    while ($cmdTask.IsCompleted) {
        $cmd = $cmdTask.Result
        if ($null -eq $cmd) { exit }
        $cmdTask = [Console]::In.ReadLineAsync()
        $s = PickSession
        if ($null -ne $s) {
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

    $session = PickSession
    $emitted = $false
    $diagStatus = if ($initErr) { "Err: $initErr" } elseif ($null -eq $mgr) { "SMTC: null" } else { "SMTC: " + @($mgr.GetSessions()).Count + " сессий" }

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
            } else {
                $diagStatus = "Сессия без названия"
            }
        } catch {
            $diagStatus = "ReadErr: " + $_.Exception.Message
        }
    }

    if (-not $emitted) {
        $fallback = TryBrowserWindowFallback
        if ($fallback.Length -gt 0) {
            $obj = [ordered]@{
                active = $true
                status = "Fallback"
                title = $fallback
                artist = "Браузер"
                playing = $true
                pos = 0
                dur = 180
                cover = ""
            }
            [Console]::Out.WriteLine(($obj | ConvertTo-Json -Compress))
        } else {
            $lastKey = ""
            $cachedCover = ""
            $obj = [ordered]@{
                active = $false
                status = $diagStatus
            }
            [Console]::Out.WriteLine(($obj | ConvertTo-Json -Compress))
        }
    }

    [Console]::Out.Flush()
    Start-Sleep -Milliseconds 350
}
