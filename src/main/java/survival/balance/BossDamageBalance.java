package survival.balance;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.alchemy.PotionContents;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** Attack-specific outgoing damage. Reference targets are hearts lost on Hard
 * through plain diamond armor: 20 armor, 8 toughness, no enchantments.
 * The real damage pipeline still handles actual armor, effects and shielding.
 * This class does not change entity attack attributes or non-player victims. */
public final class BossDamageBalance {
    private BossDamageBalance() {}

    public static final Set<String> BOSS_IDS = Set.of(
        "minecraft:wither", "minecraft:ender_dragon", "minecraft:warden",
        "twilightforest:naga", "twilightforest:lich", "twilightforest:minoshroom",
        "twilightforest:hydra", "twilightforest:knight_phantom", "twilightforest:ur_ghast",
        "twilightforest:alpha_yeti", "twilightforest:snow_queen",
        "cataclysm:ender_guardian", "cataclysm:netherite_monstrosity", "cataclysm:ignis",
        "cataclysm:the_harbinger", "cataclysm:the_leviathan", "cataclysm:ancient_remnant",
        "cataclysm:maledictus", "cataclysm:scylla",
        "bosses_of_mass_destruction:lich", "bosses_of_mass_destruction:obsidilith",
        "bosses_of_mass_destruction:gauntlet", "bosses_of_mass_destruction:void_blossom",
        "block_factorys_bosses:infernal_dragon", "block_factorys_bosses:underworld_knight",
        "block_factorys_bosses:yeti", "block_factorys_bosses:sandworm", "block_factorys_bosses:kraken");

    private static final Map<String, Double> DEFAULTS = new LinkedHashMap<>();
    static {
        defaults("naga", "head",4.5, "body",1.5);
        defaults("twilight_lich", "bolt",3.75, "bomb",6, "melee",3.75);
        defaults("minoshroom", "axe",3.5, "slam",5.5);
        defaults("knight_phantom", "ordinary",2, "charge",3.5);
        defaults("alpha_yeti", "stomp",4.5, "falling_ice",5.25, "ice_bomb",1.5);
        defaults("hydra", "flame",0.75, "bite",7, "mortar",5.5);
        defaults("ur_ghast", "fireball",4.5, "explosion",6, "tantrum",0.75, "combined",8);
        defaults("snow_queen", "contact",6, "beam",0.75);
        defaults("night_lich", "missile",2.5, "comet",6);
        defaults("void_blossom", "spikes",4.5, "blade",4.5, "spore",1.125);
        defaults("nether_gauntlet", "punch",4.5, "laser",0.5, "explosion",7);
        defaults("obsidilith", "spikes",4, "wave",2, "burst",2, "anvil",7.5);
        defaults("netherite_monstrosity", "smash",4.5, "heavy",7.5, "flame_jet",0.75);
        defaults("ender_guardian", "punch",4, "uppercut",6.5, "rune",1);
        defaults("harbinger", "charge",6, "missile",2.25, "laser",0.75, "explosion",6.75, "combined",8);
        defaults("ancient_remnant", "bite",4.5, "charge",7, "stomp",3);
        defaults("leviathan", "tail",4.5, "bite",8, "beam",0.5, "orb",1.5);
        defaults("scylla", "melee",4.5, "lightning",7.5, "lightning_pulse",0.75);
        defaults("maledictus", "mace_min",3, "mace_max",5, "heavy",8, "arrow",1.5, "anima",6.7950737127437675);
        defaults("ignis", "sword",3.5, "heavy",8, "ultimate",9.5, "fireball",4, "flame_pulse",0.75);
        defaults("wither", "skull",2.5, "splash",2, "spawn_explosion",7);
        defaults("ender_dragon", "head",6, "wing",2, "perched_breath",0.75, "fireball_cloud",1.25);
        defaults("warden", "melee",8, "sonic_boom",5.5);
        defaults("rise_dragon", "claw",4.5, "bite",4, "tail",6, "fireball",3.5, "blast",5, "breath",0.75);
        defaults("rise_knight", "melee",4, "heavy",6, "shockwave",3, "soul_blast",2, "rift",1.25, "ground_wave",2.5, "repel",0.75);
        defaults("rise_yeti", "melee",4, "smash",6, "ice_spike",2.5, "ice_cluster",4.5, "ice_projectile",2.5, "frost",0.75);
        defaults("rise_sandworm", "contact",4.5, "bite",6, "slam",7, "poison_spit",2.5, "sand_column",2.5);
        defaults("rise_kraken", "tentacle",5, "cannonball",3, "crate",1.5, "blast",5, "minion",1.5, "trident",2.5);
    }
    private static void defaults(String boss, Object... pairs) {
        for (int i=0;i<pairs.length;i+=2) DEFAULTS.put(boss+"."+pairs[i], ((Number)pairs[i+1]).doubleValue());
    }
    public static Map<String, Double> defaultTargets() { return new LinkedHashMap<>(DEFAULTS); }
    private static double target(String key) { return BalanceSettings.damageTarget(key, DEFAULTS.getOrDefault(key, 1.0)); }

    public record Decision(String profile, float rawHardDamage, boolean changed) {}
    private record Context(String boss, String type, String direct, String animation, int state,
                           int rage, float input, double fixedMultiplier, boolean armorBypass, boolean enchantBypass,
                           boolean helmet, String trace) {}
    private static final ConcurrentHashMap<String, Long> PROFILE_COUNTS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, String> UNCLASSIFIED = new ConcurrentHashMap<>();
    public static Map<String, Long> profileCounts() { return Map.copyOf(PROFILE_COUNTS); }
    public static Map<String, String> unclassified() { return Map.copyOf(UNCLASSIFIED); }

    public static void apply(LivingIncomingDamageEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof Player victim) || victim.level().isClientSide || event.getAmount()<=0) return;
        DamageSource source=event.getSource();
        Entity direct = source.getDirectEntity();
        if (direct == null && source.is(DamageTypeTags.IS_EXPLOSION)) direct = ProjectileDamageBudget.explosionProjectile(source);
        Entity riseActor = BossesRiseDamageContext.current();
        // Player-reflected attacks, player-owned weapons and PVP remain untouched.
        if (ownedByPlayer(source.getEntity(),0) || ownedByPlayer(direct,0) || ownedByPlayer(riseActor,0)) return;
        Entity boss=findBoss(source);
        if (boss == null) boss = walkOwner(direct, 0);
        if (boss == null) boss = walkOwner(riseActor, 0);
        // Several Rise attacks intentionally use an entity-less magic/freeze
        // source. The scoped actor preserves attribution without changing that
        // source, its bypass flags, retaliation, or player-owned weapon damage.
        if (direct == null && riseActor != null) direct = riseActor;
        String type=source.typeHolder().unwrapKey().map(k->k.location().toString()).orElse("");
        String bossId=boss==null ? exclusiveBossType(type) : entityId(boss);
        // Native reinforcements can outlive their Kraken. Their persisted exact
        // spawn provenance keeps damage stable after owner removal or unload.
        // Player ownership was excluded above; unmarked/pre-gate pirates do not
        // enter this path and no boss is guessed from type or proximity.
        if (bossId.isEmpty() && (hasKrakenSummonOrigin(source.getEntity(),0)
                || hasKrakenSummonOrigin(direct,0) || hasKrakenSummonOrigin(riseActor,0))) {
            bossId = BossesRiseSummonOwnership.KRAKEN_ID;
        }
        if (bossId.isEmpty() && isGauntletDeathExplosion(source, type)) {
            bossId = "bosses_of_mass_destruction:gauntlet";
        }
        if (bossId.isEmpty()) return;
        // Never turn ambient status/environmental damage into a boss strike.
        if (type.equals("minecraft:thorns") || type.equals("minecraft:fall") || type.equals("minecraft:on_fire")
                || type.equals("minecraft:in_fire") || type.equals("minecraft:lava")
                || type.equals("minecraft:wither") || type.equals("neoforge:poison")
                || type.equals("cataclysm:abyssal_burn")) return;
        Difficulty difficulty = victim.level().getDifficulty();
        float original = event.getContainer().getOriginalDamage();
        if (original <= 0 || !Float.isFinite(original) || !Float.isFinite(event.getAmount())) return;
        float nativeHard = (float)toHard(source, difficulty, original);
        float currentHard = (float)toHard(source, difficulty, event.getAmount());
        double fixedBaseline = nativeHard;
        if (bossId.equals("twilightforest:knight_phantom") && direct == boss && boss instanceof LivingEntity knight) {
            fixedBaseline = toHard(source,difficulty,original + knightmetalBonus(knight,victim));
        }
        String animation=animationName(boss);
        if (bossId.startsWith("block_factorys_bosses:")) animation += " " + riseStateName(boss);
        if (bossId.equals("minecraft:ender_dragon") && source.getDirectEntity() instanceof AreaEffectCloud cloud) {
            animation += dragonCloudKind(cloud);
        }
        if (boolMethod(boss,"isChargingAtPlayer")) animation += " CHARGING";
        int state=intMethod(boss,"getAttackState",-1);
        if (bossId.equals("cataclysm:ignis")) state=intMethod(boss,"getAnimationTick",-1);
        if (bossId.equals("bosses_of_mass_destruction:obsidilith")) state=intField(boss,"currentAttack",state);
        int rage=intMethod(boss,"getRageMeter",0);
        Decision decision=evaluate(bossId,type,entityId(direct),animation,state,rage,nativeHard,currentHard,currentHard / fixedBaseline,
            source.is(DamageTypeTags.BYPASSES_ARMOR),source.is(DamageTypeTags.BYPASSES_ENCHANTMENTS),
            source.is(DamageTypeTags.DAMAGES_HELMET),attackTrace());
        if (!decision.changed()) {
            UNCLASSIFIED.putIfAbsent(bossId+"|"+type+"|"+entityId(source.getDirectEntity()),decision.profile());
            return;
        }
        float raw=decision.rawHardDamage();
        // Brand is applied by Ignis after hurt(), so this reads the stacks that affect this hit.
        // Cap only the reference-geared target, never universally cap an unarmored player's HP loss.
        if (bossId.equals("cataclysm:ignis")) {
            int brand=brandLevel(victim);
            if (brand>0) {
                double armorMultiplier=Math.max(0,1-0.2*brand);
                // Vanilla floors the resulting armor attribute before computing damage reduction.
                int referenceArmor=(int)(20*armorMultiplier);
                String ceiling = decision.profile().equals("ignis.ultimate") ? "ignis.ultimate":"ignis.heavy";
                double referenceToughness = BalanceSettings.usesLegacyDamageReference(ceiling) ? 12:8;
                raw=(float)Math.min(raw,rawForTarget(ceiling,target(ceiling),
                    source.is(DamageTypeTags.BYPASSES_ARMOR),source.is(DamageTypeTags.BYPASSES_ENCHANTMENTS),
                    source.is(DamageTypeTags.DAMAGES_HELMET),referenceArmor,referenceToughness*armorMultiplier));
            }
        }
        raw = ProjectileDamageBudget.limit(event, direct, bossId, raw);
        event.setAmount((float)Math.max(0,fromHard(source,victim.level().getDifficulty(),raw)));
        ProjectileDamageBudget.observeIncoming(event, direct, bossId, raw);
        PROFILE_COUNTS.merge(decision.profile(),1L,Long::sum);
    }

    /** Public deterministic surface used by test tooling; input amount is raw HP on Hard. */
    public static Decision evaluate(String bossId,String damageType,String directType,String animation,
            int state,int rage,float rawHard,boolean bypassArmor,boolean bypassEnchantments,boolean helmetDamage) {
        return evaluate(bossId,damageType,directType,animation,state,rage,rawHard,bypassArmor,bypassEnchantments,helmetDamage,"");
    }
    public static Decision evaluate(String bossId,String damageType,String directType,String animation,
            int state,int rage,float rawHard,boolean bypassArmor,boolean bypassEnchantments,boolean helmetDamage,String trace) {
        return evaluate(bossId,damageType,directType,animation,state,rage,rawHard,rawHard,1,bypassArmor,bypassEnchantments,helmetDamage,trace);
    }
    private static Decision evaluate(String bossId,String damageType,String directType,String animation,
            int state,int rage,float rawHard,float currentHard,double fixedMultiplier,boolean bypassArmor,boolean bypassEnchantments,boolean helmetDamage,String trace) {
        // Classification uses the original hit. A fixed target preserves prior modifiers once;
        // cap and proportional rules already use the adjusted input directly.
        Context c=new Context(bossId,damageType,directType,animation.toLowerCase(Locale.ROOT),state,rage,currentHard,fixedMultiplier,
            bypassArmor,bypassEnchantments,helmetDamage,trace.toLowerCase(Locale.ROOT));
        if (rawHard<=0) return unchanged(c,"zero");
        boolean explosion=c.type.contains("explosion") || c.type.equals("twilightforest:lich_bomb");
        switch (bossId) {
            case "block_factorys_bosses:infernal_dragon":
                if (explosion) return cap(c,"rise_dragon.blast");
                if (c.direct.equals("block_factorys_bosses:blazing_fire_ball")) return set(c,"rise_dragon.fireball");
                if (c.type.equals("minecraft:magic")) return set(c,"rise_dragon.breath");
                if (melee(c)) {
                    if (c.animation.contains("tail") || c.animation.contains("flight_dash")) return set(c,"rise_dragon.tail");
                    if (c.animation.contains("bite")) return set(c,"rise_dragon.bite");
                    return set(c,"rise_dragon.claw");
                }
                return unchanged(c,"unmatched Rise dragon attack");
            case "block_factorys_bosses:underworld_knight":
                if (c.type.equals("minecraft:in_wall") && c.trace.contains("attackcombo1")) return set(c,"rise_knight.ground_wave");
                if (explosion && c.direct.equals("block_factorys_bosses:soul_shockwave")) return cap(c,"rise_knight.soul_blast");
                if (c.direct.equals("block_factorys_bosses:soul_shockwave") || c.direct.equals("block_factorys_bosses:sword_wave")) return set(c,"rise_knight.shockwave");
                if (c.direct.equals("block_factorys_bosses:rift_projectile") || c.direct.equals("block_factorys_bosses:big_rift_projectile")) return set(c,"rise_knight.rift");
                if (melee(c)) {
                    if (rawHard < 4) return cap(c,"rise_knight.repel");
                    if (c.animation.contains("heavy") || c.animation.contains("jump_attack") || c.animation.contains("revenge")) return set(c,"rise_knight.heavy");
                    return set(c,"rise_knight.melee");
                }
                return unchanged(c,"unmatched Rise knight attack");
            case "block_factorys_bosses:yeti":
                if (c.direct.equals("block_factorys_bosses:ice_spike")) return set(c,"rise_yeti.ice_spike");
                if (c.direct.equals("block_factorys_bosses:ice_spike_cluster")) return set(c,"rise_yeti.ice_cluster");
                if (c.direct.equals("block_factorys_bosses:ice_spike_pr")) return set(c,"rise_yeti.ice_projectile");
                if (c.type.equals("minecraft:freeze")) return set(c,"rise_yeti.frost");
                if (melee(c)) return set(c,c.animation.contains("smash") || c.animation.contains("punch") ? "rise_yeti.smash":"rise_yeti.melee");
                return unchanged(c,"unmatched Rise yeti attack");
            case "block_factorys_bosses:sandworm":
                if (c.direct.equals("block_factorys_bosses:poison_spit_pr")) return set(c,"rise_sandworm.poison_spit");
                if (c.direct.equals("block_factorys_bosses:sand_column")) return set(c,"rise_sandworm.sand_column");
                // Native collisions scale down with distance. Keep that gradient
                // instead of raising every glancing contact to the same damage.
                if (melee(c)) {
                    if (c.animation.contains("earthquake")) return scaleCap(c,"rise_sandworm.slam",15,"rise_sandworm.slam");
                    if (c.animation.contains("bite")) return scaleCap(c,"rise_sandworm.bite",15,"rise_sandworm.bite");
                    return scaleCap(c,"rise_sandworm.contact",15,"rise_sandworm.bite");
                }
                return unchanged(c,"unmatched Rise sandworm attack");
            case "block_factorys_bosses:kraken":
                if (explosion) return cap(c,"rise_kraken.blast");
                if (c.direct.equals("block_factorys_bosses:cannonball")) return set(c,"rise_kraken.cannonball");
                if (c.direct.equals("block_factorys_bosses:thrown_crate")) return set(c,"rise_kraken.crate");
                if (c.direct.equals("block_factorys_bosses:kraken_trident")) return set(c,"rise_kraken.trident");
                if (c.type.equals("block_factorys_bosses:kraken_tentacle_smash")) return scaleCap(c,"rise_kraken.tentacle",15,"rise_kraken.tentacle");
                if (melee(c) || c.type.equals("minecraft:arrow")) return set(c,"rise_kraken.minion");
                return unchanged(c,"unmatched Rise kraken attack");
            case "minecraft:wither":
                if (explosion) return cap(c,c.direct.equals("minecraft:wither") ? "wither.spawn_explosion":"wither.splash");
                if (c.type.equals("minecraft:wither_skull") || c.direct.equals("minecraft:wither_skull")) return set(c,"wither.skull");
                return unchanged(c,"unmatched wither attack");
            case "minecraft:ender_dragon":
                if (c.direct.equals("minecraft:area_effect_cloud") && c.type.equals("minecraft:indirect_magic")) {
                    if (c.animation.contains("dragon_fireball_cloud")) return set(c,"ender_dragon.fireball_cloud");
                    if (c.animation.contains("dragon_perched_breath")) return set(c,"ender_dragon.perched_breath");
                    return unchanged(c,"unrecognized dragon cloud effect");
                }
                if (melee(c)) {
                    if (c.trace.contains("enderdragon.knockback(")) return set(c,"ender_dragon.wing");
                    if (c.trace.contains("enderdragon.hurt(")) return set(c,"ender_dragon.head");
                    return set(c,rawHard <= 7.5F ? "ender_dragon.wing":"ender_dragon.head");
                }
                return unchanged(c,"unmatched dragon attack");
            case "minecraft:warden":
                if (c.type.equals("minecraft:sonic_boom")) return set(c,"warden.sonic_boom");
                if (melee(c)) return set(c,"warden.melee");
                return unchanged(c,"unmatched warden attack");
            case "twilightforest:naga":
                if (!melee(c)) return unchanged(c,"unmatched naga attack");
                if(c.trace.contains("nagasegment")) return set(c,"naga.body");
                if(c.trace.contains("naga.dohurttarget")) return set(c,"naga.head");
                return set(c,rawHard<=3.05 ? "naga.body":"naga.head");
            case "twilightforest:lich":
                if (c.type.equals("twilightforest:lich_bolt")) return set(c,"twilight_lich.bolt");
                if (explosion) return cap(c,"twilight_lich.bomb");
                if (melee(c)) return set(c,"twilight_lich.melee");
                return unchanged(c,"unmatched lich attack");
            case "twilightforest:minoshroom":
                if (c.type.equals("twilightforest:slam")) return set(c,"minoshroom.slam");
                if (melee(c) || c.type.equals("twilightforest:axing")) return set(c,"minoshroom.axe");
                return unchanged(c,"unmatched minoshroom attack");
            case "twilightforest:knight_phantom":
                if (c.type.equals("twilightforest:thrown_axe") || c.type.equals("twilightforest:thrown_pickaxe")) return set(c,"knight_phantom.ordinary");
                if (!melee(c)) return unchanged(c,"unmatched knight phantom attack");
                return set(c,c.animation.contains("charging") || (melee(c)&&rawHard>=17.9) ? "knight_phantom.charge":"knight_phantom.ordinary");
            case "twilightforest:alpha_yeti":
                if (c.type.equals("twilightforest:falling_ice")) return cap(c,"alpha_yeti.falling_ice");
                if (c.type.equals("twilightforest:frozen") || c.direct.contains("ice_bomb")) return cap(c,"alpha_yeti.ice_bomb");
                if (melee(c)&&rawHard>=6) return set(c,"alpha_yeti.stomp");
                return unchanged(c,"yeti ordinary melee unchanged");
            case "twilightforest:hydra":
                if (c.type.equals("twilightforest:hydra_bite")) return set(c,"hydra.bite");
                if (c.type.equals("twilightforest:hydra_fire")) return set(c,"hydra.flame");
                if (c.type.equals("twilightforest:hydra_mortar") || explosion) return cap(c,"hydra.mortar");
                return unchanged(c,"unmatched hydra attack");
            case "twilightforest:ur_ghast":
                if (c.type.equals("twilightforest:ghast_tear")) return set(c,"ur_ghast.tantrum");
                if (explosion) return cap(c,"ur_ghast.explosion");
                if (c.type.equals("minecraft:fireball") || c.direct.contains("fireball")) return set(c,"ur_ghast.fireball");
                return unchanged(c,"unmatched ur-ghast attack");
            case "twilightforest:snow_queen":
                if (c.type.equals("twilightforest:chilling_breath")) return set(c,"snow_queen.beam");
                if (melee(c) || c.type.equals("twilightforest:squish")) return set(c,"snow_queen.contact");
                return unchanged(c,"unmatched snow queen attack");
            case "bosses_of_mass_destruction:lich":
                if (explosion) return cap(c,"night_lich.comet");
                if (c.type.equals("minecraft:thrown") || c.direct.contains("magic_missile")) return set(c,"night_lich.missile");
                return unchanged(c,"unmatched night lich attack");
            case "bosses_of_mass_destruction:obsidilith":
                if (explosion) return cap(c,"obsidilith.anvil");
                if (c.trace.contains("waveaction")) return set(c,"obsidilith.wave");
                if (c.trace.contains("burstaction")) return set(c,"obsidilith.burst");
                if (c.trace.contains("spikeaction")) return set(c,"obsidilith.spikes");
                if (!c.type.equals("bosses_of_mass_destruction:shield_piercing")) return unchanged(c,"unmatched obsidilith attack");
                if (state==6) return set(c,"obsidilith.wave");
                if (state==5) return set(c,"obsidilith.burst");
                return set(c,"obsidilith.spikes");
            case "bosses_of_mass_destruction:gauntlet":
                if (explosion) return cap(c,"nether_gauntlet.explosion");
                if (c.trace.contains("laseraction")) return set(c,"nether_gauntlet.laser");
                if (c.trace.contains("punchaction")) return set(c,"nether_gauntlet.punch");
                if (!melee(c)) return unchanged(c,"unmatched gauntlet attack");
                if (rawHard<20) return set(c,"nether_gauntlet.laser");
                return set(c,"nether_gauntlet.punch");
            case "bosses_of_mass_destruction:void_blossom":
                if (c.direct.contains("spore") || c.trace.contains("sporeball")) return set(c,"void_blossom.spore");
                if (c.direct.contains("petal") || c.trace.contains("petalblade")) return set(c,"void_blossom.blade");
                if (c.type.equals("bosses_of_mass_destruction:shield_piercing")) return set(c,"void_blossom.spikes");
                return unchanged(c,"unmatched blossom attack");
            case "cataclysm:netherite_monstrosity":
                if (c.direct.contains("flame_jet")) return set(c,"netherite_monstrosity.flame_jet");
                if (explosion || c.direct.contains("bomb")) return cap(c,"netherite_monstrosity.heavy");
                if (melee(c)) return scaleCap(c,"netherite_monstrosity.smash",39.9,"netherite_monstrosity.heavy");
                return cap(c,"netherite_monstrosity.heavy");
            case "cataclysm:ender_guardian":
                if (c.direct.contains("rune") || c.direct.contains("bullet")) return set(c,"ender_guardian.rune");
                if (melee(c) && (c.animation.contains("uppercut") || c.animation.contains("rocketpunch"))) return set(c,"ender_guardian.uppercut");
                if (melee(c)) return scaleCap(c,"ender_guardian.punch",25.5,"ender_guardian.uppercut");
                return cap(c,"ender_guardian.uppercut");
            case "cataclysm:the_harbinger":
                if (c.type.equals("cataclysm:deathlaser") || c.direct.contains("laser")) return set(c,"harbinger.laser");
                if (explosion) return cap(c,"harbinger.explosion");
                if (c.direct.contains("missile")) return set(c,"harbinger.missile");
                if (melee(c)) return set(c,"harbinger.charge");
                return cap(c,"harbinger.explosion");
            case "cataclysm:ancient_remnant":
                if (c.trace.contains("stompdamage") || c.direct.contains("earthquake")) return set(c,"ancient_remnant.stomp");
                if (melee(c) && (c.trace.contains("_entity.charge(") || c.animation.contains("charge") || state==11 || rawHard>=75)) return set(c,"ancient_remnant.charge");
                if (melee(c)) return scaleCap(c,"ancient_remnant.bite",52.125,"ancient_remnant.charge");
                return cap(c,"ancient_remnant.charge");
            case "cataclysm:the_leviathan":
                if (c.type.equals("cataclysm:deathlaser") || c.direct.contains("blast")) return set(c,"leviathan.beam");
                if (c.direct.contains("orb")) return set(c,"leviathan.orb");
                if (melee(c) && (c.trace.contains("biteattack") || c.animation.contains("bite"))) return set(c,"leviathan.bite");
                if (melee(c)) return scaleCap(c,"leviathan.tail",24.3,"leviathan.bite");
                return cap(c,"leviathan.bite");
            case "cataclysm:scylla":
                if (c.type.equals("cataclysm:lightning")) return set(c,rawHard<=8 ? "scylla.lightning_pulse":"scylla.lightning");
                if (melee(c)) return scaleCap(c,"scylla.melee",28.5,"scylla.lightning");
                return cap(c,"scylla.lightning");
            case "cataclysm:maledictus":
                if (c.direct.contains("arrow") || c.type.equals("cataclysm:maledictio_sagitta")) return set(c,"maledictus.arrow");
                if (c.type.equals("cataclysm:maledictio_anima")) return cap(c,"maledictus.anima");
                if (!melee(c) && !c.type.equals("cataclysm:maledictio") && !c.type.equals("cataclysm:maledictio_magicae")) {
                    return unchanged(c,"unmatched maledictus attack");
                }
                double r=Math.max(0,Math.min(5,rage));
                double desired=target("maledictus.mace_min")+(target("maledictus.mace_max")-target("maledictus.mace_min"))*r/5;
                double ordinaryRaw=(13*(1+0.2*r)+1.6)*1.5;
                double desiredRaw = BalanceSettings.usesLegacyDamageReference("maledictus.mace_min") == BalanceSettings.usesLegacyDamageReference("maledictus.mace_max")
                    ? raw(c,"maledictus.mace_min",desired)
                    : raw(c,"maledictus.mace_min") + (raw(c,"maledictus.mace_max")-raw(c,"maledictus.mace_min"))*r/5;
                return decision("maledictus.mace_rage",Math.min(c.input*desiredRaw/ordinaryRaw,raw(c,"maledictus.heavy")));
            case "cataclysm:ignis":
                if (c.type.equals("cataclysm:flame_strike")) return cap(c,"ignis.flame_pulse");
                if (explosion || c.direct.contains("fireball")) return cap(c,"ignis.fireball");
                if (melee(c) && c.animation.contains("ultimate_attack") && c.state == 74
                        && (c.trace.contains("ignis_entity.areaattack(") || c.trace.contains("ignis_entity.ultimateattack("))) {
                    return decision("ignis.ultimate",Math.min(c.input*raw(c,"ignis.sword")/22.5,raw(c,"ignis.ultimate")));
                }
                if (melee(c)) return scaleCap(c,"ignis.sword",22.5,"ignis.heavy");
                return cap(c,"ignis.heavy");
            default: return unchanged(c,"outside boss scope");
        }
    }

    /** Twilight Forest 4.8.3345 ToolEvents.doKnightmetalToolLogic adds local damage before
     * our listener. The approved Knight targets already include this native equipment bonus. */
    private static int knightmetalBonus(LivingEntity knight,Player victim) {
        String item = BuiltInRegistries.ITEM.getKey(knight.getMainHandItem().getItem()).toString();
        if (victim.getArmorValue() > 0 && (item.equals("twilightforest:knightmetal_sword") || item.equals("twilightforest:knightmetal_pickaxe"))) {
            float cover = victim.getArmorCoverPercentage();
            return cover > 0 ? (int)(2 * cover) : 2;
        }
        return victim.getArmorValue() == 0 && item.equals("twilightforest:knightmetal_axe") ? 2 : 0;
    }

    private static boolean melee(Context c) { return c.type.equals("minecraft:mob_attack") || c.type.equals("twilightforest:haunt"); }
    private static Decision unchanged(Context c,String reason) { return new Decision(reason,c.input,false); }
    private static Decision set(Context c,String key) { return decision(key,raw(c,key)*c.fixedMultiplier); }
    private static Decision cap(Context c,String key) { return decision(key+".cap",Math.min(c.input,raw(c,key))); }
    private static Decision scaleCap(Context c,String key,double baseline,String capKey) { return ratioCap(c,key,target(key),baseline,capKey); }
    private static Decision ratioCap(Context c,String key,double hearts,double baseline,String capKey) {
        return decision(key,Math.min(c.input*raw(c,key,hearts)/baseline,raw(c,capKey)));
    }
    private static Decision decision(String key,double raw) { return new Decision(key,(float)Math.max(0,raw),true); }
    private static double raw(Context c,String key) { return raw(c,key,target(key)); }
    private static double raw(Context c,String key,double hearts) {
        return rawForTarget(key,hearts,c.armorBypass,c.enchantBypass,c.helmet,20,BalanceSettings.usesLegacyDamageReference(key)?12:8);
    }
    private static double rawForTarget(String key,double hearts,boolean armorBypass,boolean enchantBypass,boolean helmet,double armor,double toughness) {
        return findRaw(hearts,armorBypass,enchantBypass,helmet,armor,toughness,BalanceSettings.usesLegacyDamageReference(key));
    }

    public static double rawForHearts(double hearts,boolean armorBypass,boolean enchantBypass,boolean helmet) {
        return rawForHearts(hearts,armorBypass,enchantBypass,helmet,20,8);
    }
    public static double rawForHearts(double hearts,boolean armorBypass,boolean enchantBypass,boolean helmet,double armor,double toughness) {
        return findRaw(hearts,armorBypass,enchantBypass,helmet,armor,toughness,false);
    }
    public static double legacyRawForHearts(double hearts,boolean armorBypass,boolean enchantBypass,boolean helmet) {
        return findRaw(hearts,armorBypass,enchantBypass,helmet,20,12,true);
    }
    private static double findRaw(double hearts,boolean armorBypass,boolean enchantBypass,boolean helmet,double armor,double toughness,boolean legacyProtection) {
        if (hearts<=0) return 0;
        double lo=0,hi=Math.max(100,hearts*100);
        for(int i=0;i<80;i++) {
            double mid=(lo+hi)/2;
            if(referenceHearts(mid,armorBypass,enchantBypass,helmet,armor,toughness,legacyProtection)<hearts) lo=mid; else hi=mid;
        }
        return (lo+hi)/2;
    }
    public static double referenceHearts(double raw,boolean armorBypass,boolean enchantBypass,boolean helmet,double armor,double toughness) {
        return referenceHearts(raw,armorBypass,enchantBypass,helmet,armor,toughness,false);
    }
    private static double referenceHearts(double raw,boolean armorBypass,boolean enchantBypass,boolean helmet,double armor,double toughness,boolean legacyProtection) {
        double d=raw*(helmet ? .75:1);
        if(!armorBypass) {
            double effective=Math.max(armor*.2,Math.min(20,armor-d/(2+toughness/4)));
            d*=1-effective/25;
        }
        if(legacyProtection && !enchantBypass) d*=.36;
        return d/2;
    }

    public static double combinedBudgetUsed(Entity projectile, Player victim) {
        return ProjectileDamageBudget.used(projectile, victim);
    }

    private static String exclusiveBossType(String type) {
        return switch(type) {
            case "twilightforest:falling_ice" -> "twilightforest:alpha_yeti";
            case "twilightforest:thrown_axe", "twilightforest:thrown_pickaxe" -> "twilightforest:knight_phantom";
            default -> "";
        };
    }

    private static boolean isGauntletDeathExplosion(DamageSource source, String type) {
        if (!type.equals("minecraft:explosion") || source.getEntity() != null || source.getDirectEntity() != null) {
            return false;
        }
        // The installed Gauntlet's death tick creates a blast without assigning an owner.
        return StackWalker.getInstance().walk(frames -> frames.anyMatch(frame ->
            frame.getClassName().equals("com.cerbon.bosses_of_mass_destruction.entity.custom.gauntlet.ServerGauntletDeathHandler")
                && frame.getMethodName().equals("tick")));
    }
    private static Entity findBoss(DamageSource source) {
        Entity sourceEntity=source.getEntity();
        if(sourceEntity instanceof Player) return null;
        Entity found=walkOwner(sourceEntity,0);
        return found!=null ? found:walkOwner(source.getDirectEntity(),0);
    }
    private static Entity walkOwner(Entity entity,int depth) {
        if(entity==null || depth>4 || entity instanceof Player) return null;
        if(BOSS_IDS.contains(entityId(entity))) return entity;
        Object owner=damageOwner(entity);
        return owner instanceof Entity e && e!=entity ? walkOwner(e,depth+1):null;
    }
    private static boolean ownedByPlayer(Entity entity,int depth) {
        if(entity==null || depth>4) return false;
        if(entity instanceof Player) return true;
        Object owner=damageOwner(entity);
        return owner instanceof Entity e && e!=entity && ownedByPlayer(e,depth+1);
    }
    private static boolean hasKrakenSummonOrigin(Entity entity,int depth) {
        if(entity==null || depth>4 || entity instanceof Player) return false;
        if(BossesRiseSummonOwnership.hasKrakenOrigin(entity)) return true;
        Object owner=damageOwner(entity);
        return owner instanceof Entity e && e!=entity && hasKrakenSummonOrigin(e,depth+1);
    }
    private static Object damageOwner(Entity entity) {
        Object owner=entity instanceof Projectile projectile ? projectile.getOwner():invoke(entity,"getOwner");
        if(!(owner instanceof Entity)) owner=invoke(entity,"getCaster");
        if(!(owner instanceof Entity)) owner=invoke(entity,"getShooter");
        if(!(owner instanceof Entity) && entityId(entity).startsWith("block_factorys_bosses:")) {
            owner=invoke(entity,"getOwnerKraken");
            // Tentacles cache the Kraken only during baseTick. Resolve their
            // persisted owner on the first tick too, using an exact UUID only.
            if(!(owner instanceof Entity) && entity.level() instanceof ServerLevel level
                    && invoke(entity,"getOwnerUUID") instanceof UUID uuid) owner=level.getEntity(uuid);
        }
        if(!(owner instanceof Entity)) owner=BossesRiseSummonOwnership.loadedOwner(entity);
        return owner;
    }
    private static String entityId(Entity entity) { return entity==null ? "":BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(); }
    static double toHard(DamageSource source,Difficulty difficulty,double amount) {
        if(!source.scalesWithDifficulty()) return amount;
        return switch(difficulty) {
            case NORMAL -> amount * 1.5;
            case EASY -> amount <= 2 ? amount * 1.5 : (amount - 1) * 3;
            default -> amount;
        };
    }
    private static double fromHard(DamageSource source,Difficulty difficulty,double hardDamage) {
        if(!source.scalesWithDifficulty()) return hardDamage;
        return switch(difficulty) {
            case HARD -> hardDamage;
            case NORMAL -> hardDamage/1.5;
            case EASY -> Math.min(hardDamage/3+1,hardDamage/1.5);
            default -> 0;
        };
    }
    private static int brandLevel(LivingEntity victim) {
        for(MobEffectInstance effect:victim.getActiveEffects()) {
            String id=effect.getEffect().unwrapKey().map(k->k.location().toString()).orElse("");
            if(id.equals("cataclysm:blazing_brand")) return Math.min(5,effect.getAmplifier()+1);
        }
        return 0;
    }
    private static final Map<String,Method> METHODS=new ConcurrentHashMap<>();
    private static final Set<String> MISSING_METHODS=ConcurrentHashMap.newKeySet();
    private static Object invoke(Object object,String name) {
        if(object==null) return null;
        String key=object.getClass().getName()+"#"+name;
        if(MISSING_METHODS.contains(key)) return null;
        try {
            Method method=METHODS.get(key);
            if(method==null) { method=object.getClass().getMethod(name); METHODS.put(key,method); }
            return method.invoke(object);
        } catch(NoSuchMethodException absent) {
            MISSING_METHODS.add(key);
            return null;
        } catch(ReflectiveOperationException | RuntimeException failedCall) {
            // The same accessor may succeed on another entity or after its state changes.
            return null;
        }
    }
    private static int intMethod(Object o,String name,int fallback) { Object v=invoke(o,name);return v instanceof Number n ? n.intValue():fallback; }
    private static boolean boolMethod(Object o,String name) { return Boolean.TRUE.equals(invoke(o,name)); }
    private static int intField(Object o,String name,int fallback) {
        if(o==null) return fallback;
        try { return ((Number)o.getClass().getField(name).get(o)).intValue(); } catch(ReflectiveOperationException|RuntimeException ignored) {return fallback;}
    }
    private static final Map<Class<?>,Field[]> ANIMATION_FIELDS=new ConcurrentHashMap<>();
    private static volatile Field cloudPotionContents;
    /** Read the cloud's saved effect, not the dragon's current phase: a fireball
     * cloud can still be active after the dragon lands. */
    private static String dragonCloudKind(AreaEffectCloud cloud) {
        try {
            Field field = cloudPotionContents;
            if (field == null) {
                field = AreaEffectCloud.class.getDeclaredField("potionContents");
                field.setAccessible(true);
                cloudPotionContents = field;
            }
            for (MobEffectInstance effect : ((PotionContents)field.get(cloud)).getAllEffects()) {
                if (effect.is(MobEffects.HARM)) {
                    if (effect.getAmplifier() == 0) return " dragon_perched_breath";
                    if (effect.getAmplifier() == 1) return " dragon_fireball_cloud";
                }
            }
            return "";
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot identify native dragon breath effects", error);
        }
    }
    private static String animationName(Entity boss) {
        Object active=invoke(boss,"getAnimation");
        if(active==null || boss==null) return "";
        for(Field f:ANIMATION_FIELDS.computeIfAbsent(boss.getClass(),type->java.util.Arrays.stream(type.getFields())
                .filter(x->Modifier.isStatic(x.getModifiers()) && x.getType().getSimpleName().equals("Animation")).toArray(Field[]::new))) {
            try { if(f.get(null)==active) return f.getName(); } catch(IllegalAccessException ignored) {}
        }
        return "";
    }
    private static String riseStateName(Entity boss) {
        Object state = invoke(boss,"getState");
        Object name = invoke(state,"name");
        if (name instanceof String value) return value;
        Object controller = invoke(boss,"getStateController");
        Object ref = invoke(controller,"getActiveStateRef");
        Object stateName = invoke(ref,"getName");
        return stateName instanceof String value ? value : "";
    }
    private static String attackTrace() {
        return StackWalker.getInstance().walk(s->s.filter(f->{String n=f.getClassName();return n.startsWith("twilightforest.")
            || n.startsWith("com.github.L_Ender.cataclysm.") || n.startsWith("com.cerbon.bosses_of_mass_destruction.")
            || n.startsWith("net.unusual.block_factorys_bosses.")
            || n.equals("net.minecraft.world.entity.boss.enderdragon.EnderDragon");})
            .limit(12).map(f->f.getClassName()+"."+f.getMethodName()+"(").collect(Collectors.joining(";")));
    }
}
