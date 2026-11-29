function Get-EvidenceRoot {
    param([string]$ScriptDirectory)
    if ((Split-Path $ScriptDirectory -Leaf) -eq 'analysis-tools') {
        $parent = Split-Path $ScriptDirectory -Parent
        if ((Split-Path $parent -Leaf) -eq 'tests') { return (Join-Path $parent 'evidence') }
        return $parent
    }
    return $ScriptDirectory
}

function Get-EvidenceWorkRoot {
    param([string]$EvidenceRoot)
    $parent = Split-Path $EvidenceRoot -Parent
    if ((Split-Path $parent -Leaf) -eq 'tests') { return (Split-Path $parent -Parent) }
    return $parent
}

# Capture exactly the file length observed at open, without denying an appending
# writer or a metadata replacement. Hash only complete, newline-terminated rows.
function Read-EvidenceSnapshot {
    param([Parameter(Mandatory)][string]$Path)
    $Path = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Path)
    $share = [IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete
    $stream = [IO.File]::Open($Path, [IO.FileMode]::Open, [IO.FileAccess]::Read, $share)
    try {
        $length = $stream.Length
        $bytes = [byte[]]::new($length)
        $position = 0
        while ($position -lt $length) {
            $read = $stream.Read($bytes, $position, $length - $position)
            if ($read -eq 0) { throw "Log truncated during snapshot: $Path" }
            $position += $read
        }
    } finally { $stream.Dispose() }
    $complete = [Array]::LastIndexOf($bytes, [byte]10) + 1
    $hasher = [Security.Cryptography.SHA256]::Create()
    try { $hash = [BitConverter]::ToString($hasher.ComputeHash($bytes, 0, $complete)).Replace('-', '') }
    finally { $hasher.Dispose() }
    $text = [Text.UTF8Encoding]::new($false, $true).GetString($bytes, 0, $complete)
    [pscustomobject]@{ Lines=$text -split '\r?\n'; Length=$complete; PendingBytes=$length-$complete; Hash=$hash }
}

function Convert-EvidenceLine {
    param([string]$Line, [string]$Path, [int]$Number)
    try { $record = $Line | ConvertFrom-Json -ErrorAction Stop }
    catch { throw "Invalid JSON at ${Path}:${Number}. $($_.Exception.Message)" }
    if ($record -isnot [pscustomobject] -or !$Line.TrimStart().StartsWith('{')) { throw "Expected JSON object at ${Path}:$Number" }
    return $record
}

function Get-EvidenceRows {
    param($Snapshot, [string]$Path)
    $number = 0
    foreach ($line in $Snapshot.Lines) {
        $number++
        if (![string]::IsNullOrWhiteSpace($line)) { Convert-EvidenceLine $line $Path $number }
    }
}

function Assert-EvidenceNumber {
    param($Value, [string]$Name, [string]$Location)
    $numeric = $Value -is [long] -or $Value -is [int] -or $Value -is [double] -or
        $Value -is [decimal] -or $Value -is [float] -or $Value -is [bigint]
    if (!$numeric -or [double]::IsNaN([double]$Value) -or [double]::IsInfinity([double]$Value)) {
        throw "Expected finite numeric field '$Name' at $Location"
    }
}
