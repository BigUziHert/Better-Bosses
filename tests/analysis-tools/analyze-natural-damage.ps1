param(
    [string]$RunRoot,
    [string]$OutRoot,
    [switch]$Preview,
    [string]$EvidenceRoot
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'evidence-io.ps1')
if (!$EvidenceRoot) { $EvidenceRoot = Get-EvidenceRoot $PSScriptRoot }
if (!$RunRoot) {
    $RunRoot = Join-Path $EvidenceRoot 'continuous'
    if (!(Test-Path -LiteralPath $RunRoot)) { $RunRoot = Join-Path (Get-EvidenceWorkRoot $EvidenceRoot) 'tests/results/rise-full-fights' }
}
if (!$OutRoot) { $OutRoot = Join-Path $EvidenceRoot 'natural-damage-corrected' }
$OutRoot = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutRoot)
# Offline read-only analysis of immutable Post-event ledger values. This does
# not edit original event files or trust their known-buggy balancedRawHP field.
$targets = @{
    'rise_dragon.claw'=4.5; 'rise_dragon.bite'=4.0; 'rise_dragon.tail'=6.0
    'rise_dragon.fireball'=3.5; 'rise_dragon.blast'=5.0; 'rise_dragon.breath'=0.75
    'rise_knight.melee'=4.0; 'rise_knight.heavy'=6.0; 'rise_knight.shockwave'=3.0
    'rise_knight.soul_blast'=2.0; 'rise_knight.rift'=1.25; 'rise_knight.ground_wave'=2.5; 'rise_knight.repel'=0.75
    'rise_yeti.melee'=4.0; 'rise_yeti.smash'=6.0; 'rise_yeti.ice_spike'=2.5
    'rise_yeti.ice_cluster'=4.5; 'rise_yeti.ice_projectile'=2.5; 'rise_yeti.frost'=0.75
    'rise_sandworm.contact'=4.5; 'rise_sandworm.bite'=6.0; 'rise_sandworm.slam'=7.0
    'rise_sandworm.poison_spit'=2.5; 'rise_sandworm.sand_column'=2.5
    'rise_kraken.tentacle'=5.0; 'rise_kraken.cannonball'=3.0; 'rise_kraken.crate'=1.5
    'rise_kraken.blast'=5.0; 'rise_kraken.minion'=1.5; 'rise_kraken.trident'=2.5
}
$utf8 = New-Object System.Text.UTF8Encoding($false)
$created = [DateTime]::UtcNow.ToString('o')
$directory = Join-Path $OutRoot ([DateTime]::UtcNow.ToString('yyyy-MM-ddTHH-mm-ssZ'))
$rows = New-Object System.Collections.Generic.List[object]
$inputs = New-Object System.Collections.Generic.List[object]
$incompleteLines = New-Object System.Collections.Generic.List[object]

foreach ($file in Get-ChildItem -LiteralPath $RunRoot -Recurse -File -Filter 'natural-damage-audit.jsonl') {
    $snapshot = Read-EvidenceSnapshot $file.FullName
    $hash = $snapshot.Hash
    $inputs.Add([ordered]@{ path=$file.FullName; snapshotBytes=$snapshot.Length; snapshotSha256=$hash })
    if ($snapshot.PendingBytes) {
        $incompleteLines.Add([ordered]@{path=$file.FullName; omittedTrailingBytes=$snapshot.PendingBytes})
    }
    $fightPath = $file.DirectoryName.Substring(0,$file.DirectoryName.Length-'-damage-audit'.Length)+'.jsonl'
    $events = @()
    if (Test-Path -LiteralPath $fightPath) {
        $fightSnapshot = Read-EvidenceSnapshot $fightPath
        if ($fightSnapshot.PendingBytes) {
            $incompleteLines.Add([ordered]@{path=$fightPath; omittedTrailingBytes=$fightSnapshot.PendingBytes})
        }
        $lineNumber = 0
        $events = @(foreach ($line in $fightSnapshot.Lines) {
            $lineNumber++
            if ($line -notmatch '"record"\s*:\s*"player_damage"') { continue }
            $event = Convert-EvidenceLine $line $fightPath $lineNumber
            foreach ($field in 'tick','damage','hpAfter') {
                Assert-EvidenceNumber $event.$field $field "${fightPath}:$lineNumber"
            }
            $event
        })
    }
    # Both files observe the same Post events in order. A simulated player's
    # tickCount can drift from encounter ticks when native chunk ticking stops.
    # Accept order association only when ALL records independently match damage
    # type, final damage, and HP-after, with equal row counts.
    $number = 0
    $auditSequence = @(foreach ($line in $snapshot.Lines) {
        $number++
        if ([string]::IsNullOrWhiteSpace($line)) { continue }
        $entry = Convert-EvidenceLine $line $file.FullName $number
        $location = "$($file.FullName):$number"
        foreach ($field in 'tick','observedDamageHP','hpBefore','hpAfter','nativeRawHP','balancedRawHP','armor','toughness','protectionEPF') {
            Assert-EvidenceNumber $entry.$field $field $location
        }
        foreach ($flag in 'bypassesArmor','bypassesEnchantments') {
            if ($entry.$flag -isnot [bool]) { throw "Expected boolean field '$flag' at $location" }
        }
        if ($entry.damageType -isnot [string] -or !$entry.damageType -or $entry.profiles -isnot [array]) {
            throw "Missing damage type or profile array at $location"
        }
        foreach ($field in 'INVULNERABILITY','ARMOR','ENCHANTMENTS','MOB_EFFECTS','ABSORPTION','INNATE_RESISTANCE') {
            Assert-EvidenceNumber $entry.nativeReductions.$field "nativeReductions.$field" $location
        }
        foreach ($property in $entry.nativeReductions.PSObject.Properties) {
            Assert-EvidenceNumber $property.Value "nativeReductions.$($property.Name)" $location
        }
        if ($null -ne $entry.blockedHP) { Assert-EvidenceNumber $entry.blockedHP 'blockedHP' $location }
        $entry | Add-Member -NotePropertyName evidenceLine -NotePropertyValue $number
        $entry
    })
    $orderedAssociationValid=$auditSequence.Count-gt0-and$auditSequence.Count-eq$events.Count
    if($orderedAssociationValid){for($index=0;$index-lt$auditSequence.Count;$index++){
        if($auditSequence[$index].damageType-ne$events[$index].damageType-or[Math]::Abs([double]$auditSequence[$index].observedDamageHP-[double]$events[$index].damage)-gt0.00001-or[Math]::Abs([double]$auditSequence[$index].hpAfter-[double]$events[$index].hpAfter)-gt0.002){$orderedAssociationValid=$false;break}
    }}
    $ordinal=-1
    foreach ($entry in $auditSequence) {
        $number = $entry.evidenceLine
        $ordinal++
        $reduction = @{}
        foreach ($property in $entry.nativeReductions.PSObject.Properties) { $reduction[$property.Name] = [double]$property.Value }
        $loss = [double]$entry.observedDamageHP
        $ledgerRaw = $loss
        foreach ($value in $reduction.Values) { $ledgerRaw += $value }
        $blockedKnown = $null -ne $entry.blockedHP
        $blocked = if ($blockedKnown) { [double]$entry.blockedHP } else { $null }
        # The ledger identifies the amount AFTER blocking even if old rows omit
        # blockedHP. Absolute pre-block calibrated raw is then only a lower bound.
        $calibratedRaw = if ($blockedKnown) { $ledgerRaw + $blocked } else { $null }
        $preArmor = [Math]::Max([double]0,$ledgerRaw-$reduction['INVULNERABILITY'])
        $expectedAfterArmor = $preArmor
        if (!$entry.bypassesArmor) {
            $effective = [Math]::Max([double]$entry.armor*0.2,[Math]::Min([double]20,[double]$entry.armor-$preArmor/(2+[double]$entry.toughness/4)))
            $expectedAfterArmor *= 1-$effective/25
        }
        $expectedArmorReduction = $preArmor-$expectedAfterArmor
        $preEnchant = [Math]::Max([double]0,$expectedAfterArmor-$reduction['MOB_EFFECTS']-$reduction['INNATE_RESISTANCE'])
        $expectedAfterEnchant = $preEnchant
        if (!$entry.bypassesEnchantments) { $expectedAfterEnchant *= 1-[Math]::Min([double]20,[double]$entry.protectionEPF)/25 }
        $expectedEnchantReduction = $preEnchant-$expectedAfterEnchant
        $expectedLoss = [Math]::Max([double]0,$expectedAfterEnchant-$reduction['ABSORPTION'])
        foreach ($computed in @($ledgerRaw,$expectedLoss,$expectedArmorReduction,$expectedEnchantReduction)) {
            Assert-EvidenceNumber $computed 'calculated damage' "$($file.FullName):$number"
        }
        if ($blockedKnown) { Assert-EvidenceNumber $calibratedRaw 'calibratedRaw' "$($file.FullName):$number" }
        $profiles = @($entry.profiles)
        $ceiling = $null; $reference = $null; $profileMode='unprofiled'
        if ($profiles.Count -eq 1) {
            $key = $profiles[0] -replace '\.cap$',''
            $profileMode = if ($profiles[0] -match '\.cap$') { 'cap' } else { 'calibrated' }
            if ($key -eq 'rise_sandworm.contact') { $key='rise_sandworm.bite'; $profileMode='scaled-with-bite-cap' }
            if ($targets.ContainsKey($key)) {
                $reference=[double]$targets[$key]
                $ceiling=if($entry.bypassesArmor){$reference*2}else{[Math]::Sqrt(100+200*$reference)-10}
            }
        } elseif ($profiles.Count -gt 1) { $profileMode='multiple-profile-deltas' }
        $matches = @(if ($orderedAssociationValid) { $events[$ordinal] } else {
            $events | Where-Object { ($_.tick -eq $entry.tick-1 -or $_.tick -eq $entry.tick) -and $_.damageType -eq $entry.damageType -and [Math]::Abs([double]$_.damage-$loss) -lt 0.00001 }
        })
        $association = if ($matches.Count -eq 1) { $matches[0] } else { $null }
        $directMetadata=$null-ne$entry.PSObject.Properties['directEntity']-and$null-ne$entry.PSObject.Properties['ownerEntity']
        $sourceKnown=$directMetadata-or$null-ne$association
        $sourceDirect=if($directMetadata){$entry.directEntity}elseif($association){$association.direct}else{$null}
        $sourceOwner=if($directMetadata){$entry.ownerEntity}elseif($association){$association.owner}else{$null}
        $postEquipmentEpf=$null; $postEquipmentExpected=$null; $postEquipmentMatches=$null; $equipmentExplanation=''
        # The incoming snapshot precedes armor durability processing. A helmet
        # may break on the same hit, before Minecraft applies enchantments.
        # Infer EPF only from the separately recorded, fixed P4 test loadout and
        # surviving armor inventory. Never infer it by fitting damage values.
        if($association-and$association.gear-eq'netherite_p4'){
            $postEquipmentEpf=4*@($association.inventory|Where-Object{$_.slot-ge36-and$_.slot-le39-and$_.item-like'minecraft:netherite_*'-and$_.count-gt0}).Count
            $postEquipmentExpected=[Math]::Max([double]0,$preEnchant*(1-[Math]::Min([double]20,[double]$postEquipmentEpf)/25)-$reduction['ABSORPTION'])
            if($entry.bypassesEnchantments){$postEquipmentExpected=[Math]::Max([double]0,$preEnchant-$reduction['ABSORPTION'])}
            $postEquipmentMatches=[Math]::Abs($postEquipmentExpected-$loss)-lt0.002
            if($postEquipmentEpf-ne$entry.protectionEPF){$equipmentExplanation='Incoming EPF differs from surviving fixed-P4 armor slots in the same Post-event inventory; armor broke during this hit.'}
        }
        $classificationEvidence='Applied profile counter delta observed for this incoming event.'
        $classification = if ($profiles.Count) { 'balanced-boss-attack' }
            elseif ($entry.damageType -in @('minecraft:in_fire','minecraft:on_fire','minecraft:fall','minecraft:starve','minecraft:in_wall','minecraft:drown')-and$sourceKnown-and!$sourceDirect-and!$sourceOwner) { 'native-environment-or-status' }
            elseif ($entry.damageType-eq'minecraft:freeze'-and[Math]::Abs([double]$entry.nativeRawHP-1)-lt0.00001-and$entry.tick%40-eq0-and$sourceKnown-and!$sourceDirect-and!$sourceOwner) { 'matches-vanilla-freezing-status' }
            elseif ($entry.damageType-in@('minecraft:magic','neoforge:poison')-and[Math]::Abs([double]$entry.nativeRawHP-1)-lt0.00001-and$sourceKnown-and!$sourceDirect-and!$sourceOwner-and@($entry.activeEffects|Where-Object{$_.id-eq'minecraft:poison'}).Count-gt0) { 'native-poison-status' }
            elseif ($entry.damageType -eq 'minecraft:magic') { 'unprofiled-magic-review-source-and-effects' }
            else { 'unprofiled-review' }
        if($classification-eq'native-environment-or-status'){$classificationEvidence='Standard native damage type and separately associated event has no direct actor or owner.'}
        if($classification-eq'matches-vanilla-freezing-status'){$classificationEvidence='Source-less freeze1HP at a player tick divisible by40 matches local Minecraft LivingEntity fully-frozen damage path. Yeti native attacks set frozen ticks; no profile is applied to this later generic status tick.'}
        if($classification-eq'native-poison-status'){$classificationEvidence='Source-less poison/magic1HP with an explicitly recorded active minecraft:poison effect matches native poison status damage (NeoForge exposes neoforge:poison). This later generic status tick is not assigned a boss attack profile.'}
        if($classification-like'unprofiled*'){$classificationEvidence='No balance profile delta; attribution or status origin needs review and is not assumed.'}
        $ceilingCheckRaw=if($blockedKnown){$calibratedRaw}else{$ledgerRaw}
        $rows.Add([pscustomobject][ordered]@{
            sourceFile=$file.FullName; sourceLine=$number; sourceSnapshotSha256=$hash
            tick=$entry.tick; damageType=$entry.damageType; profiles=($profiles -join '|'); profileMode=$profileMode; classification=$classification; classificationEvidence=$classificationEvidence
            nativeRawHP=[double]$entry.nativeRawHP; originalRecordedBalancedRawHP=[double]$entry.balancedRawHP
            blockedHP=$blocked; blockedHPKnown=$blockedKnown; reconstructedPostBlockingRawHP=$ledgerRaw; reconstructedCalibratedRawHP=$calibratedRaw
            calibratedRawLowerBoundHP=$ledgerRaw; armor=[double]$entry.armor; toughness=[double]$entry.toughness; protectionEPF=[double]$entry.protectionEPF
            bypassesArmor=$entry.bypassesArmor; bypassesEnchantments=$entry.bypassesEnchantments
            invulnerabilityReductionHP=$reduction['INVULNERABILITY']; nativeArmorReductionHP=$reduction['ARMOR']; expectedArmorReductionHP=$expectedArmorReduction
            nativeEnchantReductionHP=$reduction['ENCHANTMENTS']; expectedEnchantReductionHP=$expectedEnchantReduction
            nativeEffectReductionHP=$reduction['MOB_EFFECTS']; nativeInnateReductionHP=$reduction['INNATE_RESISTANCE']; nativeAbsorptionReductionHP=$reduction['ABSORPTION']
            observedDamageHP=$loss; observedHearts=$loss/2; independentlyExpectedDamageHP=$expectedLoss
            formulaAbsoluteErrorHP=[Math]::Abs($expectedLoss-$loss); formulaMatches=[Math]::Abs($expectedLoss-$loss)-lt0.002
            armorReductionMatches=[Math]::Abs($expectedArmorReduction-$reduction['ARMOR'])-lt0.002
            enchantReductionMatches=[Math]::Abs($expectedEnchantReduction-$reduction['ENCHANTMENTS'])-lt0.002
            approvedDiamondHeartsReference=$reference; approvedRawCeilingHP=$ceiling
            exceedsCeilingEvenWithoutUnknownBlocking=($null-ne$ceiling-and$ceilingCheckRaw-gt$ceiling+0.002)
            ceilingCheckBasis=if($blockedKnown){'Full calibrated raw reconstructed including recorded blocking'}else{'Post-block raw lower bound; omitted blocking prevents full ceiling proof'}
            absoluteRawCeilingProven=($null-ne$ceiling-and$blockedKnown-and$calibratedRaw-le$ceiling+0.002)
            postBlockingRawEqualsReference=($null-ne$ceiling-and[Math]::Abs($ledgerRaw-$ceiling)-lt0.002)
            sourceAssociationCount=$matches.Count; associatedDirect=if($association){$association.direct}else{$null}
            associatedOwner=if($association){$association.owner}else{$null}; associatedBlocking=if($association){$association.blocking}else{$null}
            sourceAssociationMethod=if($orderedAssociationValid){'Equal complete row counts; every ordered damage-type/damage-amount/HP-after triple matches'}else{'Unique adjacent tick and damage-type/amount match, if available'}
            directEntity=$sourceDirect; ownerEntity=$sourceOwner; activeEffects=$entry.activeEffects
            associatedFightTick=if($association){$association.tick}else{$null}
            postEquipmentEPFFromFixedP4Loadout=$postEquipmentEpf; expectedDamageUsingPostEquipmentHP=$postEquipmentExpected
            postEquipmentFormulaMatches=$postEquipmentMatches; equipmentExplanation=$equipmentExplanation
            unresolvedFormulaMismatch=([Math]::Abs($expectedLoss-$loss)-ge0.002-and$postEquipmentMatches-ne$true)
        })
    }
}
if (!$rows.Count) { throw "No complete damage records found under $RunRoot" }
$groups = @()
foreach ($group in $rows | Group-Object profiles,damageType) {
    $values=@($group.Group)
    $groups += [ordered]@{
        profiles=$values[0].profiles; damageType=$values[0].damageType; count=$values.Count
        classifications=@($values.classification | Select-Object -Unique)
        rawPostBlockingMinHP=($values.reconstructedPostBlockingRawHP|Measure-Object -Minimum).Minimum
        rawPostBlockingMaxHP=($values.reconstructedPostBlockingRawHP|Measure-Object -Maximum).Maximum
        observedMinHearts=($values.observedHearts|Measure-Object -Minimum).Minimum
        observedMaxHearts=($values.observedHearts|Measure-Object -Maximum).Maximum
        formulaMismatches=@($values|Where-Object{!$_.formulaMatches}).Count
        equipmentBreakExplainedMismatches=@($values|Where-Object{!$_.formulaMatches-and$_.postEquipmentFormulaMatches-eq$true}).Count
        unresolvedFormulaMismatches=@($values|Where-Object{$_.unresolvedFormulaMismatch}).Count
        possibleCeilingFailures=@($values|Where-Object{$_.exceedsCeilingEvenWithoutUnknownBlocking}).Count
        blockedUnknown=@($values|Where-Object{!$_.blockedHPKnown}).Count
        associatedDirect=@($values.associatedDirect|Select-Object -Unique)
        associatedOwner=@($values.associatedOwner|Select-Object -Unique)
    }
}
$summary=[ordered]@{
    generatedAt=$created; inputRoot=$RunRoot; snapshotInputs=$inputs; skippedSnapshotLines=$incompleteLines
    method='Independent armor/toughness and Protection EPF formula evaluated against immutable Post reduction ledger; original mutable-event balancedRawHP and booleans ignored'
    limitations=@('Old audit rows omit blockedHP: pre-block calibrated raw is a lower bound, not an exact reconstructed value. Formula uses independently identifiable post-block/pre-armor damage.', 'Fully blocked/cancelled hits absent from Post-event audit cannot be counted or assessed.', 'When complete counts and ALL ordered damage-type/damage/HP-after triples match, source attribution uses matching Post-event order. Otherwise unique adjacent tick/type/amount joins are attempted; unresolved rows remain unassociated. Simulated player ticks can drift from encounter ticks.', 'Live input snapshot may cover only the current portion of the fight; rerun after completion.', 'Natural fight coverage does not guarantee every attack was selected. Profile counter deltas classify applied balance rules, not all underlying animations.', 'Equipment-break correction independently uses known fixed P4 loadout and same-event surviving inventory slots. It preserves the original incoming-EPF formula mismatch and does not fit EPF to observed damage.')
    rows=$rows.Count; balancedRows=@($rows|Where-Object{$_.profiles}).Count
    formulaMismatches=@($rows|Where-Object{!$_.formulaMatches}).Count
    equipmentBreakExplainedMismatches=@($rows|Where-Object{!$_.formulaMatches-and$_.postEquipmentFormulaMatches-eq$true}).Count
    unresolvedFormulaMismatches=@($rows|Where-Object{$_.unresolvedFormulaMismatch}).Count
    armorReductionMismatches=@($rows|Where-Object{!$_.armorReductionMatches}).Count
    enchantReductionMismatches=@($rows|Where-Object{!$_.enchantReductionMatches}).Count
    possibleCeilingFailures=@($rows|Where-Object{$_.exceedsCeilingEvenWithoutUnknownBlocking}).Count
    unknownBlockedRows=@($rows|Where-Object{!$_.blockedHPKnown}).Count
    unclassified=@($rows|Where-Object{$_.classification-like'unprofiled*'})
    profiles=$groups
}
if (!$Preview) {
    New-Item -ItemType Directory -Path $directory -Force | Out-Null
    [System.IO.File]::WriteAllText((Join-Path $directory 'summary.json'),($summary|ConvertTo-Json -Depth 12),$utf8)
    $rows|ForEach-Object{[pscustomobject]$_}|Export-Csv -LiteralPath (Join-Path $directory 'corrected-analysis.csv') -NoTypeInformation -Encoding UTF8
    [System.IO.File]::WriteAllLines((Join-Path $directory 'corrected-analysis.jsonl'),@($rows|ForEach-Object{$_|ConvertTo-Json -Depth 6 -Compress}),$utf8)
} else { $directory = 'Preview only; no files written' }
[ordered]@{output=$directory;rows=$summary.rows;balancedRows=$summary.balancedRows;formulaMismatches=$summary.formulaMismatches;equipmentBreakExplained=$summary.equipmentBreakExplainedMismatches;unresolvedFormulaMismatches=$summary.unresolvedFormulaMismatches;ceilingFailures=$summary.possibleCeilingFailures;unclassified=$summary.unclassified.Count;profiles=$groups}|ConvertTo-Json -Depth 7
