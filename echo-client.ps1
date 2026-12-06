param(
    [string]$ServerHost = 'angellight.ddns.net',
    [ValidateRange(1, 65535)][int]$Port = 25565,
    [ValidateRange(1, 1048576)][int]$PayloadBytes = 32,
    [ValidateRange(1, 10000)][int]$Requests = 100,
    [ValidateRange(0, 1000)][double]$RequestsPerSecond = 20,
    [ValidateRange(1, 60)][int]$TimeoutSeconds = 10,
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

$hello = 'SF-ECHO-1'
$peer = [Net.Sockets.TcpClient]::new()
try {
    $peer.NoDelay = [bool]$NoDelay
    $peer.ReceiveTimeout = $TimeoutSeconds * 1000
    $peer.SendTimeout = $TimeoutSeconds * 1000
    $connect = [Diagnostics.Stopwatch]::StartNew()
    $pending = $peer.ConnectAsync($ServerHost, $Port)
    if (-not $pending.Wait([TimeSpan]::FromSeconds($TimeoutSeconds))) { throw 'TCP connection timed out.' }
    $null = $pending.GetAwaiter().GetResult()
    $connect.Stop()
    $stream = $peer.GetStream()
    $greeting = [byte[]]::new($hello.Length)
    $null = Read-Exact $stream $greeting 0 $greeting.Length
    if ([Text.Encoding]::ASCII.GetString($greeting) -cne $hello) { throw 'The endpoint did not identify itself as the SpaceFlight echo server.' }

    $frame = [byte[]]::new($PayloadBytes + 4)
    $response = [byte[]]::new($frame.Length)
    [Random]::new().NextBytes($frame)
    [BitConverter]::GetBytes($PayloadBytes).CopyTo($frame, 0)
    $results = [double[]]::new($Requests)
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $interval = 0.0
    if ($RequestsPerSecond -gt 0) { $interval = 1000.0 / $RequestsPerSecond }
    $next = 0.0
    for ($i = 0; $i -lt $Requests; $i++) {
        $remaining = $next - $clock.Elapsed.TotalMilliseconds
        if ($remaining -gt 0) { [Threading.Thread]::Sleep([int][Math]::Ceiling($remaining)) }
        $start = $clock.Elapsed.TotalMilliseconds
        $stream.Write($frame, 0, $frame.Length)
        $null = Read-Exact $stream $response 0 $response.Length
        $results[$i] = $clock.Elapsed.TotalMilliseconds - $start
        if (-not [Collections.StructuralComparisons]::StructuralEqualityComparer.Equals($frame, $response)) {
            throw "Echo did not match request $($i + 1)."
        }
        $next = $start + $interval
    }
    $elapsed = $clock.Elapsed.TotalSeconds
    $sum = 0.0
    $jitter = 0.0
    for ($i = 0; $i -lt $Requests; $i++) {
        $sum += $results[$i]
        if ($i -gt 0) { $jitter += [Math]::Abs($results[$i] - $results[$i - 1]) }
    }
    if ($Requests -gt 1) { $jitter /= $Requests - 1 }
    [Array]::Sort($results)
    $middle = [int][Math]::Floor($Requests / 2)
    $median = $results[$middle]
    if ($Requests % 2 -eq 0) { $median = ($median + $results[$middle - 1]) / 2 }
    $p95 = $results[[int][Math]::Ceiling(0.95 * $Requests) - 1]

    [pscustomobject]@{
        Endpoint = "${ServerHost}:$Port"
        PayloadBytes = $PayloadBytes
        Requests = $Requests
        AchievedRequestsPerSecond = [Math]::Round($Requests / $elapsed, 2)
        TcpNoDelay = [bool]$NoDelay
        ConnectMs = [Math]::Round($connect.Elapsed.TotalMilliseconds, 3)
        MinimumMs = [Math]::Round($results[0], 3)
        MedianMs = [Math]::Round($median, 3)
        AverageMs = [Math]::Round($sum / $Requests, 3)
        MaximumMs = [Math]::Round($results[-1], 3)
        P95Ms = [Math]::Round($p95, 3)
        JitterMs = [Math]::Round($jitter, 3)
    }
} finally {
    $peer.Dispose()
}
