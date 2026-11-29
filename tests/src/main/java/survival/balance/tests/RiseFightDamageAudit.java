package survival.balance.tests;

import com.google.gson.GsonBuilder;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** Read-only observer of naturally selected attacks. Never changes a damage event. */
public final class RiseFightDamageAudit {
    private static boolean installed;
    private static Player player;
    private static Path output;
    private static FightEvidence evidence;
    private static final List<Map<String,Object>> rows=new ArrayList<>();
    private static final Map<DamageSource,Snapshot> pending=new IdentityHashMap<>();
    private record Snapshot(LivingIncomingDamageEvent incoming,Map<String,Long> counts,double armor,double toughness,int protection,float hp){}
    private RiseFightDamageAudit(){}
    public static void install(){
        if(installed)return;installed=true;
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,RiseFightDamageAudit::incoming);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,RiseFightDamageAudit::after);
    }
    static void begin(Player victim,Path directory,FightEvidence recording){
        evidence=recording;
        install();player=victim;output=directory;rows.clear();pending.clear();
    }
    @SuppressWarnings("unchecked") private static Map<String,Long> counts(){
        try{return (Map<String,Long>)Class.forName("survival.balance.BossDamageBalance").getMethod("profileCounts").invoke(null);}
        catch(Exception e){throw new RuntimeException(e);}
    }
    private static void incoming(LivingIncomingDamageEvent event){
        if(event.getEntity()!=player||evidence.error()!=null)return;
        try {
            pending.put(event.getSource(),new Snapshot(event,counts(),player.getArmorValue(),player.getAttributeValue(Attributes.ARMOR_TOUGHNESS),protection(),player.getHealth()));
        } catch(RuntimeException failure) {
            evidence.failed(output,failure);
        }
    }
    private static int protection(){
        int protection=0;
        var enchantment=player.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.PROTECTION);
        for(var item:player.getArmorSlots())protection+=item.getEnchantmentLevel(enchantment);
        return protection;
    }
    private static void after(LivingDamageEvent.Post event){
        if(event.getEntity()!=player||evidence.error()!=null)return;
        try {
            recordDamage(event);
        } catch(RuntimeException failure) {
            evidence.failed(output,failure);
        }
    }
    private static void recordDamage(LivingDamageEvent.Post event){
        Snapshot s=pending.remove(event.getSource());if(s==null)return;
        Map<String,Long> now=counts();List<String> profiles=new ArrayList<>();
        for(var count:now.entrySet())if(count.getValue()>s.counts.getOrDefault(count.getKey(),0L)&&count.getKey().startsWith("rise_"))profiles.add(count.getKey());
        DamageSource source=event.getSource();boolean bypassArmor=source.is(DamageTypeTags.BYPASSES_ARMOR),bypassEnchant=source.is(DamageTypeTags.BYPASSES_ENCHANTMENTS);
        // IncomingDamageEvent retains the mutable DamageContainer: reading its
        // amount here would return final HP loss. Reconstruct the calibrated
        // incoming amount from the immutable Post event's full reduction ledger.
        double raw=event.getNewDamage()+event.getBlockedDamage();
        for(Reduction reduction:Reduction.values())raw+=event.getReduction(reduction);
        double expected=Math.max(0,raw-event.getBlockedDamage()-event.getReduction(Reduction.INVULNERABILITY));
        if(!bypassArmor){double effective=Math.max(s.armor*.2,Math.min(20,s.armor-expected/(2+s.toughness/4)));expected*=1-effective/25;}
        expected=Math.max(0,expected-event.getReduction(Reduction.MOB_EFFECTS)-event.getReduction(Reduction.INNATE_RESISTANCE));
        // Armor can break during this hit, before enchantments are evaluated.
        int effectiveProtection=protection();
        if(!bypassEnchant)expected*=1-Math.min(20,effectiveProtection)/25.0;
        expected=Math.max(0,expected-event.getReduction(Reduction.ABSORPTION));
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("tick",player.tickCount);row.put("damageType",source.typeHolder().unwrapKey().map(k->k.location().toString()).orElse(""));
        row.put("directEntity",source.getDirectEntity()==null?"":BuiltInRegistries.ENTITY_TYPE.getKey(source.getDirectEntity().getType()).toString());
        row.put("ownerEntity",source.getEntity()==null?"":BuiltInRegistries.ENTITY_TYPE.getKey(source.getEntity().getType()).toString());
        row.put("activeEffects",player.getActiveEffects().stream().map(effect->Map.of(
            "id",effect.getEffect().unwrapKey().map(key->key.location().toString()).orElse(""),
            "amplifier",effect.getAmplifier(),"remainingTicks",effect.getDuration())).toList());
        row.put("profiles",profiles);row.put("nativeRawHP",event.getOriginalDamage());row.put("balancedRawHP",raw);row.put("blockedHP",event.getBlockedDamage());
        row.put("rawProvenance","Reconstructed from immutable Post damage plus its complete native reduction ledger");
        row.put("armor",s.armor);row.put("toughness",s.toughness);row.put("incomingProtectionEPF",s.protection);row.put("protectionEPF",effectiveProtection);
        row.put("bypassesArmor",bypassArmor);row.put("bypassesEnchantments",bypassEnchant);
        row.put("observedDamageHP",event.getNewDamage());row.put("observedHearts",event.getNewDamage()/2.0);
        row.put("expectedAfterArmorHP",expected);row.put("armorFormulaMatches",Math.abs(expected-event.getNewDamage())<.002);
        row.put("hpBefore",s.hp);row.put("hpAfter",player.getHealth());
        Map<String,Float> reductions=new LinkedHashMap<>();for(Reduction r:Reduction.values())reductions.put(r.name(),event.getReduction(r));row.put("nativeReductions",reductions);
        if(profiles.size()==1){
            String key=profiles.getFirst().replace(".cap","");
            if(key.equals("rise_sandworm.contact"))key="rise_sandworm.bite";
            Double reference=BalanceExpectations.TARGETS.get(key);
            if(reference!=null){double ceiling=bypassArmor?reference*2:BalanceExpectations.rawForDiamond(reference);row.put("approvedRawCeilingHP",ceiling);row.put("profileCeilingMatches",raw<=ceiling+.002);}
        }
        rows.add(row);
        if(output!=null)evidence.append(output.resolve("natural-damage-audit.jsonl"),new GsonBuilder().create().toJson(row));
    }
    public static Map<String,Object> end(){
        if(player==null)return Map.of("started",false);
        Map<String,Object> summary=new LinkedHashMap<>();summary.put("totalDamageEvents",rows.size());
        var bossRows=rows.stream().filter(r->!((List<?>)r.get("profiles")).isEmpty()).toList();
        summary.put("balancedBossDamageEvents",bossRows.size());
        summary.put("armorFormulaMismatches",bossRows.stream().filter(r->Boolean.FALSE.equals(r.get("armorFormulaMatches"))).count());
        summary.put("profileCeilingMismatches",bossRows.stream().filter(r->Boolean.FALSE.equals(r.get("profileCeilingMatches"))).count());
        summary.put("profiles",bossRows.stream().flatMap(r->((List<?>)r.get("profiles")).stream()).distinct().toList());
        summary.put("scope","Naturally selected incoming attacks, independent armor/protection formula and approved raw ceiling checks. Native status damage is recorded separately; every move is not guaranteed to be selected in a fight.");
        if(output!=null)evidence.writeReport(output.resolve("natural-damage-summary.json"),new GsonBuilder().setPrettyPrinting().create().toJson(summary));
        player=null;output=null;evidence=null;pending.clear();return summary;
    }
}
