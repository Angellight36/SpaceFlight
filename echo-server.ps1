param(
    [ValidateRange(1, 65535)][int]$Port = 25565,
    [ValidateRange(1, 1000)][int]$Connections = 1,
    [ValidateRange(1, 600)][int]$AcceptTimeoutSeconds = 120,
    [ValidateRange(1, 60)][int]$IdleTimeoutSeconds = 10,
    [switch]$NoDelay
)
$ErrorActionPreference = 'Stop'

function Read-Exact($Stream, [byte[]]$Buffer, [int]$Offset, [int]$Count, [bool]$AllowEof = $false) {
    $total = 0
    while ($total -lt $Count) {
        $read = $Stream.Read($Buffer, $Offset + $total, $Count - $total)
        if ($read -eq 0) {
            if ($AllowEof -and $total -eq 0) { return $false }
            throw 'The connection ended in the middle of an echo frame.'
        }
        $total += $read
    }
    return $true
}

$limit = 1MB
$header = 4
$hello = [Text.Encoding]::ASCII.GetBytes('SF-ECHO-1')
$listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, $Port)
$listener.ExclusiveAddressUse = $true
try {
    try { $listener.Start() }
    catch { throw "Cannot bind echo server to 127.0.0.1:${Port}. Check whether SpaceFlight, Minecraft, or another process is listening. $($_.Exception.Message)" }
    [Console]::WriteLine("Echo server listening on 127.0.0.1:${Port} (TCP_NODELAY=$NoDelay).")
    for ($connection = 0; $connection -lt $Connections; $connection++) {
        $pending = $listener.AcceptTcpClientAsync()
        if (-not $pending.Wait([TimeSpan]::FromSeconds($AcceptTimeoutSeconds))) {
            [Console]::WriteLine('No further connection arrived before the accept timeout.')
            break
        }
        $peer = $pending.GetAwaiter().GetResult()
        try {
            $peer.NoDelay = [bool]$NoDelay
            $peer.ReceiveTimeout = $IdleTimeoutSeconds * 1000
            $peer.SendTimeout = $IdleTimeoutSeconds * 1000
            $stream = $peer.GetStream()
            $stream.Write($hello, 0, $hello.Length)
            $frame = [byte[]]::new($limit + $header)
            $count = 0
            # Bound one session even when the listening port is exposed through the tunnel.
            $session = [Diagnostics.Stopwatch]::StartNew()
            while ($count -lt 100000 -and $session.Elapsed.TotalMinutes -lt 10 -and (Read-Exact $stream $frame 0 $header $true)) {
                $size = [BitConverter]::ToInt32($frame, 0)
                if ($size -lt 1 -or $size -gt $limit) { throw "Invalid echo payload size $size." }
                $null = Read-Exact $stream $frame $header $size
                $stream.Write($frame, 0, $size + $header)
                $count++
            }
            [Console]::WriteLine("Echoed $count requests.")
        } catch {
            [Console]::Error.WriteLine("Echo connection closed: $($_.Exception.Message)")
        } finally {
            $peer.Dispose()
        }
    }
} finally {
    $listener.Stop()
}
