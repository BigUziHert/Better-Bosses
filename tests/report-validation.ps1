# Shared validation for the regression and release report writers.
function Read-PassingSuites {
    param([string]$Directory, [string[]]$RequiredSuites)
    $byPhase=@{}
    foreach ($file in (Get-ChildItem -LiteralPath $Directory -File -Filter '*.json' | Sort-Object Name)) {
        $suite=Get-Content -LiteralPath $file.FullName -Raw | ConvertFrom-Json -NoEnumerate
        if ($suite -isnot [pscustomobject] -or $suite.PSObject.Properties.Name -notcontains 'checks') { continue }
        $key=$suite.phase
        if ($key -isnot [string] -or [string]::IsNullOrWhiteSpace($key) -or $byPhase.ContainsKey($key)) {
            throw "Missing or duplicate suite phase in $($file.Name): '$key'"
        }
        $total=$suite.total
        $failed=$suite.failed
        if (($total -isnot [long] -and $total -isnot [int]) -or ($failed -isnot [long] -and $failed -isnot [int]) -or
            $suite.checks -isnot [array] -or $suite.checks.Count -eq 0 -or $suite.checks.Count -ne $total) {
            throw "Incomplete checks for $key in $($file.Name). Recorded total: $total"
        }
        $observedFailures=0
        foreach ($check in $suite.checks) {
            if ($null -eq $check -or $check.passed -isnot [bool]) { throw "Missing boolean check result in $key" }
            if (!$check.passed) { $observedFailures++ }
        }
        if ($observedFailures -ne $failed -or $failed -ne 0) {
            throw "Suite $key reports $failed failed checks; observed $observedFailures. Cannot publish a pass."
        }
        $byPhase.Add($key,$suite)
    }
    if (!$byPhase.Count) { throw "No completed suites with checks in $Directory" }
    foreach ($name in $RequiredSuites) {
        if (!$byPhase.ContainsKey($name)) { throw "Missing required suite: $name" }
    }
    $byPhase.Values | Sort-Object phase
}

# Confine attestation to the compared mods/config trees and the period between snapshots.
# Only an explicit record of the operation can attribute writes when differences exist.
function Read-SurvivalSourceAudit {
    param([string]$Path)
    $result=[ordered]@{
        foldersModified=$null; sourceReadOnly=$null; installedIntoSurvival=$null
        sha256=$null; beforeFiles=$null; afterFiles=$null
        description='No source comparison was supplied. Read-only and installation status are unknown.'
    }
    if (!$Path) { return [pscustomobject]$result }
    $resolved=(Resolve-Path -LiteralPath $Path -ErrorAction Stop).ProviderPath
    $audit=Get-Content -LiteralPath $resolved -Raw | ConvertFrom-Json
    $result.sha256=(Get-FileHash -LiteralPath $resolved -Algorithm SHA256).Hash
    $names=$audit.PSObject.Properties.Name
    if ($names -contains 'writesToSource' -and $audit.writesToSource -isnot [bool]) {
        throw 'Source audit writesToSource must be a boolean'
    }
    if ($names -contains 'protectedRoots') {
        $roots=@($audit.protectedRoots | ForEach-Object { ([string]$_).Replace('\','/').TrimEnd('/') })
        if ('S:/Survival/mods' -notin $roots -or 'S:/Survival/config' -notin $roots) { throw 'Source audit does not cover the survival mods and config roots' }
        foreach ($key in 'added','missing','changed') {
            if ($audit.$key -isnot [array]) { throw "Source audit lacks a complete $key list" }
        }
        $before=$audit.beforeCount
        $after=$audit.afterCount
        $added=$audit.added.Count
        $missing=$audit.missing.Count
        $changed=$audit.changed.Count
    } else {
        if (([string]$audit.source).Replace('\','/').TrimEnd('/') -ne 'S:/Survival' -or
            'mods' -notin $audit.scope -or 'config' -notin $audit.scope) { throw 'Unexpected source audit scope' }
        foreach ($key in 'added','removed','contentChanged','metadataOnlyChanged','readErrors','unstableReads') {
            if (($audit.$key -isnot [long] -and $audit.$key -isnot [int]) -or $audit.$key -lt 0) { throw "Invalid source audit count: $key" }
        }
        if ($audit.readErrors -or $audit.unstableReads) { throw 'Source audit could not compare every file' }
        $before=$audit.baselineFiles
        $after=$audit.currentFiles
        $added=$audit.added
        $missing=$audit.removed
        $changed=$audit.contentChanged+$audit.metadataOnlyChanged
    }
    foreach ($count in $before,$after) {
        if (($count -isnot [long] -and $count -isnot [int]) -or $count -le 0) { throw 'Source audit has no valid inventory counts' }
    }
    if ($after -ne $before+$added-$missing) { throw 'Source audit inventories and difference counts disagree' }
    if ($missing -gt $before -or $added -gt $after -or $changed -gt ($before-$missing)) {
        throw 'Source audit differences exceed the available inventory'
    }
    $modified=($added+$missing+$changed) -gt 0
    if ($names -contains 'allUnchanged' -and ($audit.allUnchanged -isnot [bool] -or $audit.allUnchanged -eq $modified)) {
        throw 'Source audit verdict disagrees with its differences'
    }
    $result.foldersModified=$modified
    $result.beforeFiles=$before
    $result.afterFiles=$after
    if ($names -contains 'writesToSource') { $result.sourceReadOnly=!$audit.writesToSource }
    elseif (!$modified) { $result.sourceReadOnly=$true }
    if ($result.sourceReadOnly -eq $true) { $result.installedIntoSurvival=$false }
    $result.description="The before/after audit covered the survival mods and config trees ($before files before, $after after). It recorded $added additions, $missing removals and $changed changes. Snapshot comparisons establish net changes during this interval."
    return [pscustomobject]$result
}
