param(
    [string]$RuntimeRoot = '',
    [string]$BuildRoot = ''
)
$ErrorActionPreference='Stop'
$testRoot=$PSScriptRoot
$repo=Split-Path $testRoot -Parent
if (!$RuntimeRoot) { $RuntimeRoot=Join-Path $repo 'run-regression' }
if (!$BuildRoot) { $BuildRoot=Join-Path $testRoot 'build' }
$libraryRoot=Join-Path $RuntimeRoot 'libraries'
$patchedServer=Join-Path $libraryRoot 'net\neoforged\neoforge\21.1.264\neoforge-21.1.264-server.jar'
$minecraftServer=Join-Path $libraryRoot 'net\minecraft\server\1.21.1-20240808.144430\server-1.21.1-20240808.144430-srg.jar'
$allLibraryJars=Get-ChildItem -LiteralPath $libraryRoot -Recurse -Filter '*.jar' | Where-Object { $_.FullName -ne $patchedServer -and $_.FullName -ne $minecraftServer } | ForEach-Object {$_.FullName}
$classpath=(@($patchedServer,$minecraftServer)+$allLibraryJars)-join [IO.Path]::PathSeparator
$outputRoot=[IO.Directory]::CreateDirectory($BuildRoot).FullName
$stageName='compile-'+[guid]::NewGuid().ToString('N')
$stage=Join-Path $outputRoot $stageName
$classes=Join-Path $stage 'classes'
$jarPath=Join-Path $outputRoot 'survival-boss-balance-tests-1.0.0.jar'
try {
    [void][IO.Directory]::CreateDirectory($classes)
    $sources=@(Get-ChildItem -LiteralPath (Join-Path $testRoot 'src/main/java') -Recurse -Filter '*.java' | ForEach-Object FullName)
    & javac -encoding UTF-8 -cp $classpath -d $classes @sources
    if($LASTEXITCODE -ne 0){throw 'Test mod compilation failed'}
    Copy-Item -LiteralPath (Join-Path $testRoot 'src/main/resources/META-INF') -Destination $classes -Recurse
    $candidate=Join-Path $stage 'helper.jar'
    & jar --create --file $candidate -C $classes .
    if($LASTEXITCODE -ne 0){throw 'Test jar creation failed'}
    # Publish a complete archive only; failed and concurrent builds use independent staging.
    [IO.File]::Move($candidate,$jarPath,$true)
} finally {
    if (Test-Path -LiteralPath $stage) {
        $actual=(Resolve-Path -LiteralPath $stage).ProviderPath
        if ([IO.Path]::GetDirectoryName($actual) -ne $outputRoot -or [IO.Path]::GetFileName($actual) -ne $stageName) {
            throw "Unexpected compiler staging directory: $actual"
        }
        Remove-Item -LiteralPath $actual -Recurse -Force
    }
}
Write-Output $jarPath
