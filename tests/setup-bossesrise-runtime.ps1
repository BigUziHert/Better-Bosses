param(
    [string]$RuntimeRoot = '',
    [string]$EvidenceRoot = ''
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path $PSScriptRoot -Parent
$sourceRoot = 'S:\Survival'
$runtime = if ($RuntimeRoot) { [System.IO.Path]::GetFullPath($RuntimeRoot) } else { Join-Path $repo 'run-regression' }
$auditRoot = if ($EvidenceRoot) { [System.IO.Path]::GetFullPath($EvidenceRoot) } else { Join-Path $PSScriptRoot 'evidence\bossesrise' }
foreach ($destination in @($runtime, $auditRoot)) {
    if ($destination.StartsWith([System.IO.Path]::GetFullPath($sourceRoot), [System.StringComparison]::OrdinalIgnoreCase)) {
        throw 'Test destinations must not be inside the read-only source server.'
    }
}
if (Test-Path -LiteralPath $runtime) {
    throw "Runtime already exists: $runtime. Preserve it and use the existing test copy."
}
New-Item -ItemType Directory -Path $runtime, $auditRoot -Force | Out-Null

$sourceAudit = foreach ($folder in @('mods', 'config')) {
    Get-ChildItem -LiteralPath (Join-Path $sourceRoot $folder) -Recurse -File | ForEach-Object {
        [pscustomobject]@{
            path = $_.FullName
            length = $_.Length
            modifiedUtc = $_.LastWriteTimeUtc.ToString('o')
            sha256 = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash
        }
    }
}
$sourceAudit | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $auditRoot 'source-before.json') -Encoding utf8

foreach ($folder in @('mods', 'config', 'defaultconfigs', 'libraries', 'kubejs')) {
    Copy-Item -LiteralPath (Join-Path $sourceRoot $folder) -Destination $runtime -Recurse
}
Copy-Item -LiteralPath (Join-Path $sourceRoot 'eula.txt') -Destination $runtime
New-Item -ItemType Directory -Path (Join-Path $runtime 'world') | Out-Null
Copy-Item -LiteralPath (Join-Path $sourceRoot 'world\serverconfig') -Destination (Join-Path $runtime 'world') -Recurse

$properties = Get-Content -LiteralPath (Join-Path $sourceRoot 'server.properties') -Raw
$changes = @{
    'server-ip' = '127.0.0.1'
    'server-port' = '25576'
    'query.port' = '25576'
    'rcon.port' = '25586'
    'online-mode' = 'false'
    'enforce-secure-profile' = 'false'
    'level-name' = 'world'
    'level-type' = 'minecraft\:flat'
    'generator-settings' = '{"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],"biome":"minecraft:plains"}'
    'generate-structures' = 'false'
    'view-distance' = '3'
    'simulation-distance' = '3'
    'motd' = 'DISPOSABLE Bosses Rise compatibility test'
}
foreach ($entry in $changes.GetEnumerator()) {
    $pattern = '(?m)^' + [regex]::Escape($entry.Key) + '=.*$'
    $replacement = $entry.Key + '=' + $entry.Value
    $properties = [regex]::Replace($properties, $pattern, [System.Text.RegularExpressions.MatchEvaluator]{ param($match) $replacement })
}
$properties | Set-Content -LiteralPath (Join-Path $runtime 'server.properties') -Encoding utf8
$voicePath = Join-Path $runtime 'config\voicechat\voicechat-server.properties'
$voice = Get-Content -LiteralPath $voicePath -Raw
$voice = $voice -replace '(?m)^port=.*$', 'port=24476' -replace '(?m)^bind_address=.*$', 'bind_address=127.0.0.1'
$voice | Set-Content -LiteralPath $voicePath -Encoding utf8
Write-Output "Prepared isolated runtime: $runtime"
Write-Output "Source SHA-256 inventory: $(Join-Path $auditRoot 'source-before.json')"
