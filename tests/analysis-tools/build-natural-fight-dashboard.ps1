param(
    [string]$ManifestPath,
    [string]$ObserverPath,
    [string]$OutRoot,
    [string]$AdditionalImagesPath,
    [string]$ScreenshotBasePath,
    [string]$EvidenceRoot
)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'evidence-io.ps1')
if (!$EvidenceRoot) {
    $EvidenceRoot = Get-EvidenceRoot $PSScriptRoot
    if ($ManifestPath) {
        $manifestDirectory = (Get-Item -LiteralPath $ManifestPath).DirectoryName
        if (Test-Path -LiteralPath (Join-Path $manifestDirectory 'continuous-fights')) { $EvidenceRoot = $manifestDirectory }
    }
}
$EvidenceRoot = (Get-Item -LiteralPath $EvidenceRoot).FullName
$workRoot = Get-EvidenceWorkRoot $EvidenceRoot
$bundle = Test-Path -LiteralPath (Join-Path $EvidenceRoot 'continuous')
if (!$ManifestPath) { $ManifestPath = Join-Path $EvidenceRoot 'final-damage-analyses.json' }
if (!$ObserverPath) { $ObserverPath = Join-Path $EvidenceRoot 'client-observer-segments/final-all-observations.jsonl' }
if (!$AdditionalImagesPath) { $AdditionalImagesPath = Join-Path $EvidenceRoot 'selected-observer-images.json' }
if (!$ScreenshotBasePath) {
    $ScreenshotBasePath = if ($bundle) { Join-Path $EvidenceRoot 'natural-fight-dashboard' }
        elseif (Test-Path -LiteralPath (Join-Path $workRoot 'client-project/run-client-playtest')) { Join-Path $workRoot 'client-project/run-client-playtest' }
        else { Join-Path $workRoot 'run-client-playtest' }
}
if (!$OutRoot) {
    $OutRoot = if ($bundle) { Join-Path $EvidenceRoot 'natural-fight-dashboard-rebuilt' } else { Join-Path $EvidenceRoot 'natural-fight-dashboard' }
}
$OutRoot = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutRoot)
$ScreenshotBasePath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($ScreenshotBasePath)
# Earlier manifests retain the original work machine's absolute paths. Rebase
# those recorded source locations to the selected workspace or packaged copy.
function Resolve-RecordedPath([string]$Path) {
    $recorded = $Path.Replace('\','/')
    $absoluteEvidence = $EvidenceRoot.Replace('\','/').TrimEnd('/') + '/'
    if ($recorded.StartsWith($absoluteEvidence, [StringComparison]::OrdinalIgnoreCase)) { return $Path }
    if ($recorded.StartsWith('evidence/')) { return Join-Path $EvidenceRoot $recorded.Substring('evidence/'.Length) }
    if ($recorded -match '(?i)/tests/results/rise-full-fights/(?<tail>.+)$') {
        $tail = $Matches.tail
        if ($bundle) {
            foreach ($group in 'continuous','diagnostic-1.3.0') {
                $local = Join-Path $EvidenceRoot "$group/$tail"
                if (Test-Path -LiteralPath $local) { return $local }
            }
            throw "Fight evidence missing from bundle: $tail"
        }
        return Join-Path $workRoot "tests/results/rise-full-fights/$tail"
    }
    if ($recorded -match '(?i)/evidence/(?<tail>.+)$') { return Join-Path $EvidenceRoot $Matches.tail }
    if (![IO.Path]::IsPathRooted($Path)) { return Join-Path $EvidenceRoot $Path }
    return $Path
}
$expected=@{'infernal_dragon'=1400;'underworld_knight'=1100;'yeti'=1100;'sandworm'=1200;'kraken'=1500}
$utf8=New-Object Text.UTF8Encoding($false)
function Read-Lines([string]$path){
    $snapshot = Read-EvidenceSnapshot $path
    if ($snapshot.PendingBytes) { throw "Unfinished final record in closed evidence: $path" }
    Get-EvidenceRows $snapshot $path
}
function Html($value){[Net.WebUtility]::HtmlEncode([string]$value)}
# ConvertFrom-Json may parse ISO timestamps with <=7 fractional digits into a
# UTC DateTime but retain Java's 9-digit timestamps as strings. Casting retains
# DateTime.Kind; Parse(DateTime) would stringify it and incorrectly assume local time.
function Utc-Time($value){([DateTimeOffset]$value).ToUniversalTime()}
$manifest=Get-Content -LiteralPath $ManifestPath -Raw|ConvertFrom-Json
if(@($manifest).Count-ne5){throw 'Exactly five finalized encounter entries are required'}
$additionalImages=@()
if(Test-Path -LiteralPath $AdditionalImagesPath){$additionalImages=@(Get-Content -LiteralPath $AdditionalImagesPath -Raw|ConvertFrom-Json)}
$nativeAssistance=Get-Content -LiteralPath (Join-Path $EvidenceRoot 'continuous-fights/kraken-native-navigation-assistances.json') -Raw|ConvertFrom-Json
$observerSnapshot = Read-EvidenceSnapshot $ObserverPath
$observations = @(Get-EvidenceRows $observerSnapshot $ObserverPath)
$samples=@($observations|Where-Object{$_.event-eq'client_sample'})
$screenshots=New-Object Collections.Generic.List[object]
$context=@();$lastNonempty=@()
foreach($entry in $observations){
    if($entry.PSObject.Properties['bosses']){$context=@($entry.bosses);if($context.Count){$lastNonempty=$context}}
    if($entry.event-eq'screenshot_requested'){
        $owners=if($context.Count){$context}else{$lastNonempty}
        $recorded = ([string]$entry.file).Replace('\','/')
        if ($bundle) {
            # Only reviewed screenshots are shipped. Their unique filenames are
            # preserved when the package is moved to another machine.
            $shotPath = Join-Path $ScreenshotBasePath ('screenshots/' + [IO.Path]::GetFileName($recorded))
        } elseif ([IO.Path]::IsPathRooted($recorded)) { $shotPath = $recorded }
        else { $shotPath = Join-Path $ScreenshotBasePath $recorded }
        $shotPath = [IO.Path]::GetFullPath($shotPath)
        foreach($boss in $owners){$screenshots.Add([pscustomobject]@{boss=$boss.id;utc=$entry.utc;reason=$entry.reason;phase=$boss.phase;enraged=$boss.enraged;file=$shotPath;exists=(Test-Path -LiteralPath $shotPath)})}
    }
}
$dashboard=New-Object Collections.Generic.List[object]
foreach($item in $manifest){
    $short=[string]$item.boss
    if(!$expected.ContainsKey($short)){throw ('Unexpected boss '+$short)}
    if(!$item.productionVersion-or!$item.productionJarSha256){throw ('Per-run production version and JAR hash required for '+$short)}
    $id='block_factorys_bosses:'+$short
    $fightPath = Resolve-RecordedPath $item.fightLog
    $analysisDirectory = Resolve-RecordedPath $item.analysisDirectory
    $fight=@(Read-Lines $fightPath)
    $last=$fight[-1]
    if($last.record-ne'finished'-or$last.outcome-notlike'won*'){throw ('Encounter is not a completed win: '+$item.fightLog)}
    $started=@($fight|Where-Object{$_.record-eq'started'})[0]
    if (!$started.timestamp -or !$last.timestamp) { throw "Missing encounter timestamps for $short" }
    $windowStart=Utc-Time $started.timestamp
    $windowEnd=(Utc-Time $last.timestamp).AddSeconds(2)
    $serverPhases=@($last.observedBossPhases)
    $serverPhaseProvenance='Recorded by final helper summary'
    $requiredPhases=$last.requiredPhasesObserved
    if($null-eq$last.observedBossPhases){
        $serverPhases=@(foreach($phaseEvent in $fight|Where-Object{$_.record-eq'native_phase_change'}){
            foreach($state in $phaseEvent.states.PSObject.Properties){
                if($state.Name.StartsWith($id+'#')-and$state.Value.PSObject.Properties['getBossPhase']){[int]$state.Value.getBossPhase}
            }
        })|Sort-Object -Unique
        $serverPhaseProvenance='Derived from immutable native_phase_change event states (legacy helper lacks final phase fields)'
        if($short-eq'infernal_dragon'){$requiredPhases=@(0,2,3,5|Where-Object{$_-notin$serverPhases}).Count-eq0}
    }
    $analysis=Get-Content -LiteralPath (Join-Path $analysisDirectory 'summary.json') -Raw|ConvertFrom-Json
    $damage=@(Read-Lines (Join-Path $analysisDirectory 'corrected-analysis.jsonl'))
    if (!$analysis.snapshotInputs -or !$damage.Count -or $damage.Count -ne $analysis.rows) { throw "Incomplete damage analysis for $short" }
    foreach ($countField in 'rows','unresolvedFormulaMismatches','equipmentBreakExplainedMismatches','possibleCeilingFailures','unknownBlockedRows') {
        Assert-EvidenceNumber $analysis.$countField $countField $analysisDirectory
    }
    foreach ($row in $damage) {
        foreach ($field in 'observedHearts','armor','toughness','protectionEPF') {
            Assert-EvidenceNumber $row.$field $field $analysisDirectory
        }
        foreach ($field in 'unresolvedFormulaMismatch','exceedsCeilingEvenWithoutUnknownBlocking','blockedHPKnown') {
            if ($row.$field -isnot [bool]) { throw "Missing boolean '$field' in corrected analysis for $short" }
        }
    }
    if (@($damage | Where-Object unresolvedFormulaMismatch).Count -ne $analysis.unresolvedFormulaMismatches -or
        @($damage | Where-Object exceedsCeilingEvenWithoutUnknownBlocking).Count -ne $analysis.possibleCeilingFailures -or
        @($damage | Where-Object { !$_.blockedHPKnown }).Count -ne $analysis.unknownBlockedRows) {
        throw "Damage summary disagrees with corrected records for $short"
    }
    $hashChecks = @(foreach ($inputRecord in $analysis.snapshotInputs) {
        $sourcePath = Resolve-RecordedPath $inputRecord.path
        $current = Read-EvidenceSnapshot $sourcePath
        if ($current.PendingBytes -or $current.Hash -ne $inputRecord.snapshotSha256) { throw "Raw audit changed after final analysis: $sourcePath" }
        [pscustomobject]@{path=$sourcePath;recordedSha256=$inputRecord.snapshotSha256;currentSha256=$current.Hash;matches=$true}
    })
    $windowClient=@($samples|Where-Object{(Utc-Time $_.utc)-ge$windowStart-and(Utc-Time $_.utc)-le$windowEnd})
    $client=@($windowClient|Where-Object{@($_.bosses|Where-Object{$_.id-eq$id}).Count})
    if (!$client.Count) { throw "No matched observer samples for $short ($windowStart to $windowEnd)" }
    foreach ($sample in $windowClient) {
        foreach ($flag in 'cinematicActive','targetIsPlayer','guiHidden') {
            if ($sample.camera.$flag -isnot [bool]) { throw "Missing camera field '$flag' for $short at $($sample.utc)" }
        }
        Assert-EvidenceNumber $sample.camera.fovSetting 'camera.fovSetting' "$short at $($sample.utc)"
    }
    $bossData=@($client|ForEach-Object{$_.bosses|Where-Object{$_.id-eq$id}})
    foreach ($bossSample in $bossData) {
        if ($bossSample.blackScreen -isnot [bool]) { throw "Missing blackout observation for $short" }
    }
    $phaseEvents=@($observations|Where-Object{$_.event-eq'boss_phase_observed'-and(Utc-Time $_.utc)-ge$windowStart-and(Utc-Time $_.utc)-le$windowEnd}|ForEach-Object{$_.bosses|Where-Object{$_.id-eq$id}})
    $shots=@($screenshots|Where-Object{$_.boss-eq$id-and$_.exists-and(Utc-Time $_.utc)-ge$windowStart-and(Utc-Time $_.utc)-le$windowEnd})
    $selection=@()
    if($shots.Count){$selection+=@($shots|Select-Object -First 1);$selection+=@($shots|Where-Object{$_.reason-eq'phase_change'});$selection+=@($shots|Where-Object{$_.reason-eq'boss_removed'}|Select-Object -Last 1);$selection+=@($shots|Select-Object -Last 1)}
    $extraNames=@($additionalImages|Where-Object{$_.boss-eq$id}|ForEach-Object{$_.fileName})
    foreach ($requiredImage in $extraNames) {
        if (!@($shots | Where-Object { (Split-Path -Leaf $_.file) -eq $requiredImage }).Count) { throw "Missing selected screenshot for ${short}: $requiredImage" }
    }
    $selection+=@($shots|Where-Object{(Split-Path -Leaf $_.file)-in$extraNames})
    $selection=@($selection|Sort-Object file -Unique)
    $intact=@($damage|Where-Object{$_.armor-eq20-and$_.toughness-eq12-and$_.protectionEPF-eq16-and!$_.equipmentExplanation})
    $damageDetails=@($damage|Group-Object profiles,damageType|ForEach-Object{
        $group=@($_.Group);$healthy=@($group|Where-Object{$_.armor-eq20-and$_.toughness-eq12-and$_.protectionEPF-eq16-and!$_.equipmentExplanation})
        [pscustomobject]@{profile=$group[0].profiles;damageType=$group[0].damageType;records=$group.Count;classifications=@($group.classification|Select-Object -Unique);intactNetheriteP4Records=$healthy.Count;intactNetheriteP4MinHearts=($healthy.observedHearts|Measure-Object -Minimum).Minimum;intactNetheriteP4MaxHearts=($healthy.observedHearts|Measure-Object -Maximum).Maximum;allEquipmentMinHearts=($group.observedHearts|Measure-Object -Minimum).Minimum;allEquipmentMaxHearts=($group.observedHearts|Measure-Object -Maximum).Maximum;approvedPlainDiamondReferenceHearts=($group.approvedDiamondHeartsReference|Select-Object -First 1)}
    })
    $camera=[ordered]@{
        samples=$client.Count;totalWindowSamples=$windowClient.Count;bossNotTrackedSamples=$windowClient.Count-$client.Count;firstObservedUtc=($client|Select-Object -First 1).utc;lastObservedUtc=($client|Select-Object -Last 1).utc
        observationWindowStart=$windowStart.ToString('o');observationWindowEndIncludingRemovalGrace=$windowEnd.ToString('o')
        firstObservedBossPhase=$bossData[0].phase
        observedBossPhases=@(@($bossData.phase)+@($phaseEvents.phase)|Sort-Object -Unique)
        observedYetiFlags=@(@($bossData.enraged)+@($phaseEvents.enraged)|Where-Object{$_-isnot[string]}|Sort-Object -Unique)
        maxHPValues=@($bossData.maxHealth|Sort-Object -Unique);maxHPMismatchSamples=@($bossData|Where-Object{$_.maxHealth-ne$expected[$short]}).Count
        cinematicManagerActiveSamples=@($windowClient|Where-Object{$_.camera.cinematicActive-is[bool]-and$_.camera.cinematicActive-eq$true}).Count
        cinematicBossFlagSamples=@($bossData|Where-Object{$_.cinematic-is[bool]-and$_.cinematic-eq$true}).Count
        cinematicBossFlagUnavailableSamples=@($bossData|Where-Object{$_.cinematic-is[string]-and$_.cinematic-eq'unavailable'}).Count
        blackScreenSamples=@($bossData|Where-Object{$_.blackScreen-is[bool]-and$_.blackScreen-eq$true}).Count
        cameraNotPlayerSamples=@($windowClient|Where-Object{$_.camera.targetIsPlayer-is[bool]-and$_.camera.targetIsPlayer-eq$false}).Count
        guiHiddenSamples=@($windowClient|Where-Object{$_.camera.guiHidden-is[bool]-and$_.camera.guiHidden-eq$true}).Count
        configuredFovValues=@($windowClient.camera.fovSetting|Sort-Object -Unique)
        configuredFovChangedSamples=@($windowClient|Where-Object{$_.camera.fovSetting-ne70}).Count
        lastComputeFovValues=@($windowClient|Where-Object{$_.camera.PSObject.Properties['renderedFov']}|ForEach-Object{$_.camera.renderedFov}|Sort-Object -Unique)
        lastComputeFovNot70Samples=@($windowClient|Where-Object{$_.camera.PSObject.Properties['renderedFov']-and[Math]::Abs([double]$_.camera.renderedFov-70)-gt0.01}).Count
        lastComputeFovUnavailableSamples=@($windowClient|Where-Object{!$_.camera.PSObject.Properties['renderedFov']}).Count
        configuredWorldFovCallbackValues=@($windowClient|Where-Object{$_.camera.PSObject.Properties['configuredWorldFovCallback']}|ForEach-Object{$_.camera.configuredWorldFovCallback}|Sort-Object -Unique)
        configuredWorldFovCallbackUnavailableSamples=@($windowClient|Where-Object{!$_.camera.PSObject.Properties['configuredWorldFovCallback']}).Count
        screenshots=$shots.Count;representativeScreenshots=$selection
        scope='Real connected client in observer/spectator mode; automated native framebuffer captures, not human play. Camera flags cover every client sample in the fight time window, including explicitly counted periods without tracked boss entities. Boss HP/phases cover tracked samples only. Activation/boss_removed screenshot labels describe client tracking changes, not necessarily native spawn/death. FOV callback is most recent native world/hand callback; configured FOV and cinematic-manager state are reported separately.'
    }
    $dashboard.Add([pscustomobject][ordered]@{
        boss=$id;productionVersion=$item.productionVersion;productionJarSha256=$item.productionJarSha256;expectedMaxHP=$expected[$short];outcome=$last.outcome;fightTicks=$last.tick;requiredServerPhasesObserved=$requiredPhases
        serverPhases=$serverPhases;serverPhaseProvenance=$serverPhaseProvenance;serverYetiFlags=$last.observedYetiFlags;serverSandwormGates=$last.observedSandwormGates
        maxHPMismatchServerTicks=$last.maxHpMismatchTicks;cinematicBlackServerTicks=$last.cinematicBlackTicks;cinematicEntityServerTicks=$last.cinematicEntityTicks;cinematicPlayerLockServerTicks=$last.cinematicPlayerLockTicks
        testSupport=$last.playerSupport;damageRecords=$damage.Count;balancedBossDamageRecords=@($damage|Where-Object{$_.profiles}).Count
        effectiveNavigationAssistances=if($short-eq'kraken'){$nativeAssistance.effectiveNavigationAssistances}else{0}
        damageProfileCount=@($damage.profiles|Where-Object{$_}|Select-Object -Unique).Count
        unresolvedMitigationMismatches=$analysis.unresolvedFormulaMismatches;incomingSnapshotEquipmentBreakMismatchesExplained=$analysis.equipmentBreakExplainedMismatches
        rawCeilingViolations=$analysis.possibleCeilingFailures;blockedRawUnknownRecords=$analysis.unknownBlockedRows
        fullRawCeilingProvenRecords=@($damage|Where-Object{$_.profiles-and$_.absoluteRawCeilingProven}).Count
        unprofiledControls=@($damage|Where-Object{!$_.profiles}|Group-Object classification,damageType|ForEach-Object{[pscustomobject]@{classification=$_.Group[0].classification;damageType=$_.Group[0].damageType;records=$_.Count}})
        unclassifiedReviewRecords=$analysis.unclassified;intactNetheriteP4Records=$intact.Count;damageByProfile=$damageDetails
        client=$camera;fightLog=$fightPath;analysisDirectory=$analysisDirectory;immutableSourceHashes=$hashChecks
    })
}
if(@($dashboard.boss|Select-Object -Unique).Count-ne5){throw 'Duplicate finalized boss entry'}
$result=[ordered]@{
    generatedAt=[DateTime]::UtcNow.ToString('o');scope='Five native-AI phase-validation encounters with a simulated player and separate real-client observer. Initial 10000HP support; ordinary armor, native durability and damage. Kraken includes documented avatar navigation assistance. Not a 20HP survival or human-play claim; older encounter timelines include chunk-loading pauses noted below.'
    methodology='All natural incoming damage rows independently recomputed from immutable native reduction ledgers. Approved profile references are plain-diamond Hard damage; observed continuous-fight damage is netherite/P4 until armor naturally breaks. Unknown old Dragon blocking data is never treated as zero.'
    manifest=$ManifestPath;observerLog=$ObserverPath;observerSha256=$observerSnapshot.Hash;observerSnapshotBytes=$observerSnapshot.Length;observerPendingBytes=$observerSnapshot.PendingBytes
    screenshotMediaBase=$ScreenshotBasePath
    isolatedEnvironmentManifest=(Join-Path $EvidenceRoot 'client-playtest-environment.json')
    recordedNavigationAssistance=@(Get-Content -LiteralPath (Join-Path $EvidenceRoot 'continuous-fights/kraken-navigation-assistance.json') -Raw|ConvertFrom-Json)
    acceptedKrakenNavigationAssistance=$nativeAssistance
    earlierExcludedRuns=@(Get-Content -LiteralPath (Join-Path $EvidenceRoot 'excluded-native-runs.json') -Raw|ConvertFrom-Json)
    damageRecords=($dashboard.damageRecords|Measure-Object -Sum).Sum;balancedBossDamageRecords=($dashboard.balancedBossDamageRecords|Measure-Object -Sum).Sum
    unresolvedMitigationMismatches=($dashboard.unresolvedMitigationMismatches|Measure-Object -Sum).Sum;rawCeilingViolations=($dashboard.rawCeilingViolations|Measure-Object -Sum).Sum
    unclassifiedReviewRecordCount=(@($dashboard|ForEach-Object{@($_.unclassifiedReviewRecords).Count})|Measure-Object -Sum).Sum
limitations=@('Natural encounters do not guarantee every native move is selected. Focused attack-case tests provide separate broader coverage.', 'A client sample is recorded every 20 client ticks and a PNG about every 400 ticks plus phase/death observations. This is sampled rendered evidence, not continuous video.', 'Native spectator flight multiplies the player FOV modifier by 1.1, so a configured FOV of 70 can render near 77 without a cinematic. The report preserves these callback changes and separately counts cinematic-manager, GUI, black-screen and camera-target flags.', 'Only isolated copies exclude the three interdependent Sable ragdoll add-ons; Sable core remains. Client LOD rendering was disabled for stable observation.')
    bosses=$dashboard
}
$result.scope+=' Effective Kraken navigation assists: '+$nativeAssistance.effectiveNavigationAssistances+'.'
$dragon = $dashboard | Where-Object boss -eq 'block_factorys_bosses:infernal_dragon'
$result.limitations += "The first tracked Dragon sample recorded phase $($dragon.client.firstObservedBossPhase). Server and focused camera checks cover earlier activation separately."
foreach ($boss in $dashboard) {
    if ($boss.blockedRawUnknownRecords) {
        $result.limitations += "$($boss.boss) has $($boss.blockedRawUnknownRecords) hits with unknown blocked damage. Their post-block raw damage is a lower bound."
    }
    if ($boss.incomingSnapshotEquipmentBreakMismatchesExplained) {
        $result.limitations += "$($boss.boss) equipment mismatches explained by the surviving armor slots on the same hit: $($boss.incomingSnapshotEquipmentBreakMismatchesExplained)."
    }
}
$result.limitations+=@('Knight and Yeti crossed the initially loaded arena. Observer relocation/forced chunk loading resumed native simulation; elapsed encounter duration is not uninterrupted AI simulation. The final Sandworm/Kraken helper additionally mirrors vanilla player chunk-tracker movement. No boss HP, phase, or attack cooldown was reset to resume these encounters.')
$result.limitations+=@('A canceled Kraken navigation trial is retained separately. Its attempted avatar-only teleport was ineffective on the simulated FakePlayer; raw position stayed unchanged. See recordedNavigationAssistance. No boss/tentacle HP, phase or effects were changed.', 'The separate spectator observer received Night Vision and viewpoint relocation for readable captures. This did not change the fighting avatar, boss state, weather or world time.')
$result.limitations+=@('The accepted Kraken encounter includes documented avatar navigation assistance through a temporary boat. This validates the native boss lifecycle with unchanged boss HP, phases and effects; it is not an unassisted movement-controller or survival win. Temporary boat items are excluded from native boss-loot claims.')
$result.limitations+=@('The final Kraken segment used an avatar mounted in a NoGravity boat. Mounted combat constrains movement and knockback compared with unmounted combat. Observed incoming damage is still independently audited; this is not evidence of an unassisted survival or navigation pass.')
$flagCounts = foreach ($boss in $dashboard) {
    "$($boss.boss.Split(':')[-1]) $($boss.client.cinematicBossFlagSamples)"
}
$cameras = @($dashboard | ForEach-Object { $_.client })
$active = ($cameras.cinematicManagerActiveSamples | Measure-Object -Sum).Sum
$away = ($cameras.cameraNotPlayerSamples | Measure-Object -Sum).Sum
$hidden = ($cameras.guiHiddenSamples | Measure-Object -Sum).Sum
$black = ($cameras.blackScreenSamples | Measure-Object -Sum).Sum
$unavailable = ($cameras.cinematicBossFlagUnavailableSamples | Measure-Object -Sum).Sum
$result.limitations += "Native cinematic flag samples by boss: $($flagCounts -join ', '). $unavailable samples reported this flag as unavailable. Observed camera-manager activations: $active. Camera away from player: $away. Hidden GUI: $hidden. Black screen: $black."
New-Item -ItemType Directory -Path $OutRoot -Force|Out-Null
$imageDirectory=Join-Path $OutRoot 'screenshots'
New-Item -ItemType Directory -Path $imageDirectory -Force|Out-Null
foreach($boss in $dashboard){
    foreach($shot in $boss.client.representativeScreenshots){
        $leaf=Split-Path -Leaf $shot.file
        $destination = Join-Path $imageDirectory $leaf
        if ([IO.Path]::GetFullPath($shot.file) -ne [IO.Path]::GetFullPath($destination)) { Copy-Item -LiteralPath $shot.file -Destination $destination -Force }
        $shot|Add-Member -NotePropertyName portablePath -NotePropertyValue ('screenshots/'+$leaf)
        $shot|Add-Member -NotePropertyName imageSha256 -NotePropertyValue (Get-FileHash -LiteralPath $shot.file -Algorithm SHA256).Hash
    }
}
[IO.File]::WriteAllText((Join-Path $OutRoot 'dashboard.json'),($result|ConvertTo-Json -Depth 18),$utf8)
$dashboard|ForEach-Object{[pscustomobject]@{boss=$_.boss;productionVersion=$_.productionVersion;productionJarSha256=$_.productionJarSha256;maxHP=$_.expectedMaxHP;outcome=$_.outcome;damageRecords=$_.damageRecords;balancedBossDamageRecords=$_.balancedBossDamageRecords;profiles=$_.damageProfileCount;mitigationErrors=$_.unresolvedMitigationMismatches;rawCeilingErrors=$_.rawCeilingViolations;unknownBlocking=$_.blockedRawUnknownRecords;clientSamples=$_.client.samples;clientPhases=($_.client.observedBossPhases-join',');cameraActive=$_.client.cinematicManagerActiveSamples;blackScreen=$_.client.blackScreenSamples;cameraNotPlayer=$_.client.cameraNotPlayerSamples;guiHidden=$_.client.guiHiddenSamples;configuredFovChanges=$_.client.configuredFovChangedSamples}}|Export-Csv -LiteralPath (Join-Path $OutRoot 'dashboard.csv') -NoTypeInformation -Encoding UTF8
$html=New-Object Text.StringBuilder
[void]$html.Append('<!doctype html><html lang="en"><meta charset="utf-8"><title>Bosses Rise native fight evidence</title><style>body{font:16px system-ui,sans-serif;max-width:1200px;margin:36px auto;padding:0 20px;color:#17212b;background:#f7f9fb}h1{font-size:28px}table{border-collapse:collapse;width:100%;background:white}th,td{text-align:left;border:1px solid #ccd4dd;padding:10px}th{background:#e9eef4}small{color:#48596a}.notes{background:#fff5df;padding:16px;border-left:4px solid #c99127}li{margin:8px 0}.shots{display:flex;gap:10px;flex-wrap:wrap}.shots img{width:260px;height:auto;border:1px solid #ccd4dd}article{margin:30px 0}a{color:#125c97}</style><h1>Bosses Rise: native fight evidence</h1>')
[void]$html.Append('<p>'+ (Html $result.scope) +'</p><p>'+ (Html $result.methodology) +'</p><table><tr><th>Boss</th><th>Artifact version</th><th>Max HP</th><th>Damage records</th><th>Profiles observed</th><th>Unresolved mitigation errors</th><th>Raw ceiling violations</th><th>Client camera / blackout flags</th></tr>')
foreach($boss in $dashboard){$ceilingLabel=[string]$boss.rawCeilingViolations;if($boss.blockedRawUnknownRecords){$ceilingLabel+=' observed; legacy blocking unknown'};[void]$html.Append('<tr><td>'+(Html $boss.boss)+'</td><td>'+(Html $boss.productionVersion)+'</td><td>'+$boss.expectedMaxHP+'</td><td>'+$boss.damageRecords+'</td><td>'+$boss.damageProfileCount+'</td><td>'+$boss.unresolvedMitigationMismatches+'</td><td>'+(Html $ceilingLabel)+'</td><td>'+$boss.client.cinematicManagerActiveSamples+' / '+$boss.client.blackScreenSamples+'</td></tr>')}
[void]$html.Append('</table><div class="notes"><strong>Evidence limits</strong><ul>')
foreach($note in $result.limitations){[void]$html.Append('<li>'+(Html $note)+'</li>')}
[void]$html.Append('</ul></div>')
[void]$html.Append('<h2>Earlier trials retained separately</h2><ul>')
foreach($trial in $result.earlierExcludedRuns){[void]$html.Append('<li><strong>'+(Html ($trial.boss+' '+$trial.productionVersion+' — '+$trial.outcome))+':</strong> '+(Html $trial.reason)+'</li>')}
[void]$html.Append('</ul>')
foreach($boss in $dashboard){
    [void]$html.Append('<article><h2>'+(Html $boss.boss)+'</h2><p>'+ $boss.client.samples +' client samples; observed native phase values '+(Html ($boss.client.observedBossPhases-join', '))+'. HUD-hidden flags: '+$boss.client.guiHiddenSamples+'; camera-away-from-player flags: '+$boss.client.cameraNotPlayerSamples+'.</p><div class="shots">')
    foreach($shot in $boss.client.representativeScreenshots){$url=$shot.portablePath;[void]$html.Append('<figure><a href="'+(Html $url)+'"><img src="'+(Html $url)+'" alt="'+(Html ($boss.boss+' '+$shot.reason))+'"></a><figcaption>'+(Html ($shot.reason+'; phase '+$shot.phase))+'</figcaption></figure>')}
    [void]$html.Append('</div></article>')
}
[void]$html.Append('<p><small>See dashboard.json for exact source hashes, profile measurements, unknown blocking counts and unclassified native damage controls. Generated '+(Html $result.generatedAt)+'.</small></p></html>')
[IO.File]::WriteAllText((Join-Path $OutRoot 'index.html'),$html.ToString(),$utf8)
[ordered]@{output=$OutRoot;bosses=$dashboard.Count;damageRecords=$result.damageRecords;mitigationErrors=$result.unresolvedMitigationMismatches;ceilingErrors=$result.rawCeilingViolations}|ConvertTo-Json
