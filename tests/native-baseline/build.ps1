param(
    [Parameter(Mandatory)][string]$RuntimeRoot,
    [string]$BuildRoot = (Join-Path $PSScriptRoot '../build/native-baseline')
)
$ErrorActionPreference='Stop'
$libraryRoot=Join-Path $RuntimeRoot 'libraries'
$patchedServer=Join-Path $libraryRoot 'net/neoforged/neoforge/21.1.264/neoforge-21.1.264-server.jar'
if(!(Test-Path -LiteralPath $patchedServer)){throw "Missing NeoForge patched server: $patchedServer"}
$minecraftServer=Join-Path $libraryRoot 'net/minecraft/server/1.21.1-20240808.144430/server-1.21.1-20240808.144430-srg.jar'
$others=Get-ChildItem -LiteralPath $libraryRoot -Recurse -Filter '*.jar'|Where-Object {$_.FullName -ne $patchedServer -and $_.FullName -ne $minecraftServer}|ForEach-Object {$_.FullName}
$classpath=(@($patchedServer,$minecraftServer)+$others)-join ';'
$classes=Join-Path $BuildRoot 'classes'
New-Item -ItemType Directory -Force -Path $classes|Out-Null
$sources=Get-ChildItem -LiteralPath "$PSScriptRoot/src/main/java" -Recurse -Filter '*.java'|ForEach-Object {$_.FullName}
& javac -proc:none -encoding UTF-8 -cp $classpath -d $classes @sources
if($LASTEXITCODE -ne 0){throw 'Native probe compilation failed'}
Copy-Item -LiteralPath "$PSScriptRoot/src/main/resources/META-INF" -Destination $classes -Recurse -Force
$artifact=Join-Path $BuildRoot 'rise-native-probe-1.0.0.jar'
& jar --create --file $artifact -C $classes .
if($LASTEXITCODE -ne 0){throw 'Native probe jar creation failed'}
Write-Output $artifact
(Get-FileHash -LiteralPath $artifact -Algorithm SHA256).Hash
