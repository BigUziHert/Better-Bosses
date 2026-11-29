param([string]$RuntimeRoot = (Join-Path (Split-Path $PSScriptRoot -Parent) 'run-regression'))
$ErrorActionPreference = 'Stop'
$gson = Join-Path $RuntimeRoot 'libraries/com/google/code/gson/gson/2.10.1/gson-2.10.1.jar'
$source = Join-Path $PSScriptRoot 'client/java/survival/balance/clienttest'
$fixture = Join-Path $PSScriptRoot 'client-checks/survival/balance/clienttest/PilotRegression.java'
$classes = New-Item -ItemType Directory -Path (Join-Path ([IO.Path]::GetTempPath()) ("boss-pilot-check-" + [guid]::NewGuid()))
try {
    & javac -encoding UTF-8 -cp $gson -d $classes.FullName (Join-Path $source 'PilotControls.java') (Join-Path $source 'PilotLog.java') $fixture
    if ($LASTEXITCODE -ne 0) { throw 'Could not compile client pilot regression' }
    & java -cp ($classes.FullName + [IO.Path]::PathSeparator + $gson) survival.balance.clienttest.PilotRegression
    if ($LASTEXITCODE -ne 0) { throw 'Client pilot regression failed' }
} finally {
    if ($classes.Parent.FullName -eq ([IO.Path]::GetTempPath()).TrimEnd([IO.Path]::DirectorySeparatorChar)) {
        Remove-Item -LiteralPath $classes.FullName -Recurse -Force
    }
}
