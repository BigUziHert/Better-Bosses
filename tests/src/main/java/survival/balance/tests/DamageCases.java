package survival.balance.tests;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** Inputs are captured installed-version attack amounts; expected damage comes from the agreed design. */
final class DamageCases {
    record Case(String name,String boss,String type,String direct,float oldHard,double hearts,int state,int rage,String animation,boolean owner) {}
    private static final List<Case> CASES=new ArrayList<>();
    static {
        add("naga_head","twilightforest:naga","minecraft:mob_attack","",7.5f,BalanceExpectations.target("naga.head"));
        add("naga_body","twilightforest:naga","minecraft:mob_attack","",3f,BalanceExpectations.target("naga.body"));
        add("lich_bolt","twilightforest:lich","twilightforest:lich_bolt","",9f,BalanceExpectations.target("twilight_lich.bolt"));
        add("lich_bomb_cap","twilightforest:lich","twilightforest:lich_bomb","",100f,BalanceExpectations.target("twilight_lich.bomb"));
        add("minoshroom_axe","twilightforest:minoshroom","minecraft:mob_attack","",16.5f,BalanceExpectations.target("minoshroom.axe"));
        add("minoshroom_slam","twilightforest:minoshroom","twilightforest:slam","",8.25f,BalanceExpectations.target("minoshroom.slam"));
        add("knight_charge","twilightforest:knight_phantom","twilightforest:haunt","",21f,BalanceExpectations.target("knight_phantom.charge"));
        add("knight_normal","twilightforest:knight_phantom","twilightforest:haunt","",10.5f,BalanceExpectations.target("knight_phantom.ordinary"));
        add("yeti_stomp","twilightforest:alpha_yeti","minecraft:mob_attack","",7.5f,BalanceExpectations.target("alpha_yeti.stomp"));
        CASES.add(new Case("yeti_falling_ice_cap","twilightforest:alpha_yeti","twilightforest:falling_ice","",100f,BalanceExpectations.target("alpha_yeti.falling_ice"),-1,0,"",false));
        add("hydra_flame","twilightforest:hydra","twilightforest:hydra_fire","",28.5f,BalanceExpectations.target("hydra.flame"));
        add("hydra_bite","twilightforest:hydra","twilightforest:hydra_bite","",72f,BalanceExpectations.target("hydra.bite"));
        add("hydra_mortar_cap","twilightforest:hydra","twilightforest:hydra_mortar","",100f,BalanceExpectations.target("hydra.mortar"));
        add("urghast_tear","twilightforest:ur_ghast","twilightforest:ghast_tear","",4.5f,BalanceExpectations.target("ur_ghast.tantrum"));
        add("urghast_fireball","twilightforest:ur_ghast","minecraft:fireball","",24f,BalanceExpectations.target("ur_ghast.fireball"));
        add("urghast_explosion_cap","twilightforest:ur_ghast","minecraft:explosion","",100f,BalanceExpectations.target("ur_ghast.explosion"));
        add("snowqueen_beam","twilightforest:snow_queen","twilightforest:chilling_breath","",6f,BalanceExpectations.target("snow_queen.beam"));
        add("snowqueen_contact","twilightforest:snow_queen","minecraft:mob_attack","",10.5f,BalanceExpectations.target("snow_queen.contact"));
        add("nightlich_missile","bosses_of_mass_destruction:lich","minecraft:thrown","bosses_of_mass_destruction:blue_fireball",13.5f,BalanceExpectations.target("night_lich.missile"));
        add("nightlich_comet_cap","bosses_of_mass_destruction:lich","minecraft:explosion","",100f,BalanceExpectations.target("night_lich.comet"));
        CASES.add(new Case("obsidilith_wave","bosses_of_mass_destruction:obsidilith","bosses_of_mass_destruction:shield_piercing","",24f,BalanceExpectations.target("obsidilith.wave"),6,0,"",true));
        CASES.add(new Case("obsidilith_burst","bosses_of_mass_destruction:obsidilith","bosses_of_mass_destruction:shield_piercing","",24f,BalanceExpectations.target("obsidilith.burst"),5,0,"",true));
        CASES.add(new Case("obsidilith_spikes","bosses_of_mass_destruction:obsidilith","bosses_of_mass_destruction:shield_piercing","",24f,BalanceExpectations.target("obsidilith.spikes"),7,0,"",true));
        add("obsidilith_anvil_cap","bosses_of_mass_destruction:obsidilith","minecraft:explosion","",100f,BalanceExpectations.target("obsidilith.anvil"));
        add("gauntlet_punch","bosses_of_mass_destruction:gauntlet","minecraft:mob_attack","",24f,BalanceExpectations.target("nether_gauntlet.punch"));
        add("gauntlet_laser","bosses_of_mass_destruction:gauntlet","minecraft:mob_attack","",18f,BalanceExpectations.target("nether_gauntlet.laser"));
        add("gauntlet_explosion_cap","bosses_of_mass_destruction:gauntlet","minecraft:explosion","",100f,BalanceExpectations.target("nether_gauntlet.explosion"));
        add("blossom_spikes","bosses_of_mass_destruction:void_blossom","bosses_of_mass_destruction:shield_piercing","",18f,BalanceExpectations.target("void_blossom.spikes"));
        add("blossom_blade","bosses_of_mass_destruction:void_blossom","minecraft:thrown","bosses_of_mass_destruction:petal_blade",18f,BalanceExpectations.target("void_blossom.blade"));
        add("blossom_spore","bosses_of_mass_destruction:void_blossom","minecraft:thrown","bosses_of_mass_destruction:spore_ball",18f,BalanceExpectations.target("void_blossom.spore"));
        add("monstrosity_smash","cataclysm:netherite_monstrosity","minecraft:mob_attack","",39.9f,BalanceExpectations.target("netherite_monstrosity.smash"));
        add("monstrosity_heavy_cap","cataclysm:netherite_monstrosity","minecraft:mob_attack","",100f,BalanceExpectations.target("netherite_monstrosity.heavy"));
        add("monstrosity_flame_jet","cataclysm:netherite_monstrosity","minecraft:mob_attack","cataclysm:flame_jet",10.5f,BalanceExpectations.target("netherite_monstrosity.flame_jet"));
        add("guardian_punch","cataclysm:ender_guardian","minecraft:mob_attack","",25.5f,BalanceExpectations.target("ender_guardian.punch"));
        CASES.add(new Case("guardian_uppercut","cataclysm:ender_guardian","minecraft:mob_attack","",36.6f,BalanceExpectations.target("ender_guardian.uppercut"),-1,0,"UPPERCUT",true));
        add("guardian_rune","cataclysm:ender_guardian","minecraft:indirect_magic","cataclysm:void_rune",9f,BalanceExpectations.target("ender_guardian.rune"));
        add("harbinger_charge","cataclysm:the_harbinger","minecraft:mob_attack","",18.3f,BalanceExpectations.target("harbinger.charge"));
        add("harbinger_missile","cataclysm:the_harbinger","minecraft:mob_projectile","cataclysm:wither_missile",12f,BalanceExpectations.target("harbinger.missile"));
        add("harbinger_laser","cataclysm:the_harbinger","cataclysm:deathlaser","cataclysm:death_laser_beam",9f,BalanceExpectations.target("harbinger.laser"));
        add("harbinger_explosion_cap","cataclysm:the_harbinger","minecraft:explosion","",100f,BalanceExpectations.target("harbinger.explosion"));
        add("remnant_bite","cataclysm:ancient_remnant","minecraft:mob_attack","",52.125f,BalanceExpectations.target("ancient_remnant.bite"));
        CASES.add(new Case("remnant_charge","cataclysm:ancient_remnant","minecraft:mob_attack","",78f,BalanceExpectations.target("ancient_remnant.charge"),11,0,"",true));
        add("remnant_earthquake","cataclysm:ancient_remnant","minecraft:mob_attack","cataclysm:earthquake",16.5f,BalanceExpectations.target("ancient_remnant.stomp"));
        add("leviathan_tail","cataclysm:the_leviathan","minecraft:mob_attack","",24.3f,BalanceExpectations.target("leviathan.tail"));
        CASES.add(new Case("leviathan_bite","cataclysm:the_leviathan","minecraft:mob_attack","",48f,BalanceExpectations.target("leviathan.bite"),-1,0,"BITE",true));
        add("leviathan_beam","cataclysm:the_leviathan","cataclysm:deathlaser","",18f,BalanceExpectations.target("leviathan.beam"));
        add("leviathan_orb","cataclysm:the_leviathan","minecraft:mob_projectile","cataclysm:abyss_orb",6f,BalanceExpectations.target("leviathan.orb"));
        add("scylla_melee","cataclysm:scylla","minecraft:mob_attack","",28.5f,BalanceExpectations.target("scylla.melee"));
        add("scylla_lightning","cataclysm:scylla","cataclysm:lightning","",21f,BalanceExpectations.target("scylla.lightning"));
        add("scylla_lightning_pulse","cataclysm:scylla","cataclysm:lightning","",6f,BalanceExpectations.target("scylla.lightning_pulse"));
        CASES.add(new Case("maledictus_zero_rage","cataclysm:maledictus","minecraft:mob_attack","",21.9f,BalanceExpectations.target("maledictus.mace_min"),1,0,"",true));
        CASES.add(new Case("maledictus_max_rage","cataclysm:maledictus","minecraft:mob_attack","",41.4f,BalanceExpectations.target("maledictus.mace_max"),1,5,"",true));
        CASES.add(new Case("maledictus_heavy_cap","cataclysm:maledictus","cataclysm:maledictio_anima","",100f,BalanceExpectations.target("maledictus.anima"),33,5,"",true));
        add("maledictus_arrow","cataclysm:maledictus","cataclysm:maledictio_sagitta","cataclysm:phantom_arrow",7.5f,BalanceExpectations.target("maledictus.arrow"));
        add("ignis_sword","cataclysm:ignis","minecraft:mob_attack","",22.5f,BalanceExpectations.target("ignis.sword"));
        add("ignis_heavy_cap","cataclysm:ignis","minecraft:mob_attack","",100f,BalanceExpectations.target("ignis.heavy"));
        add("ignis_fireball_cap","cataclysm:ignis","minecraft:fireball","cataclysm:ignis_fireball",100f,BalanceExpectations.target("ignis.fireball"));
        add("ignis_flame_cap","cataclysm:ignis","cataclysm:flame_strike","",100f,BalanceExpectations.target("ignis.flame_pulse"));
        add("lich_melee","twilightforest:lich","minecraft:mob_attack","",12f,BalanceExpectations.target("twilight_lich.melee"));
        add("yeti_ice_bomb_cap","twilightforest:alpha_yeti","twilightforest:frozen","",100f,BalanceExpectations.target("alpha_yeti.ice_bomb"));
        CASES.add(new Case("maledictus_ordinary_heavy_cap","cataclysm:maledictus","minecraft:mob_attack","",100f,BalanceExpectations.target("maledictus.heavy"),1,5,"",true));
    }
    private static void add(String name,String boss,String type,String direct,float raw,double hearts){CASES.add(new Case(name,boss,type,direct,raw,hearts,-1,0,"",true));}

    static void run(ServerLevel level,List<Map<String,Object>> checks) throws Exception {
        BossBalanceTests.TestPlayer victim=BossBalanceTests.damagePlayer(level);
        BossBalanceTests.result("armor_value","player",20,victim.getAttributeValue(Attributes.ARMOR));
        BossBalanceTests.result("toughness_value","player",8,victim.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        BalanceExpectations.defaults();
        for(Case test:CASES) {
            LivingEntity boss=null;
            try {
                BossBalanceTests.resetDamagePlayer(victim);
                boss=BossBalanceTests.damageBoss(level,test.boss);
                if(test.state>=0) {
                    if(test.boss.endsWith(":obsidilith")) setField(boss,"currentAttack",(byte)test.state);
                    else call(boss,"setAttackState",int.class,test.state);
                }
                if(test.boss.endsWith(":maledictus"))call(boss,"setRageMeter",int.class,test.rage);
                if(!test.animation.isEmpty())setAnimation(boss,test.animation);
                Entity direct=test.direct.isEmpty()?boss:createDirect(level,test.direct,boss);
                var holder=level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE,ResourceLocation.parse(test.type)));
                DamageSource source=new DamageSource(holder,direct,test.owner?boss:null);
                float input=source.scalesWithDifficulty()?test.oldHard/1.5f:test.oldHard;
                float before=victim.getHealth();
                boolean accepted=victim.hurt(source,input);
                BossBalanceTests.result(test.name+"_accepted",test.boss,1,accepted?1:0);
                BossBalanceTests.result(test.name+"_hearts",test.boss,test.hearts,(before-victim.getHealth())/2d);
                if(direct!=boss)direct.discard();
            }catch(Throwable ex){BossBalanceTests.error(test.name,test.boss,ex);}finally{if(boss!=null)boss.discard();}
        }
        actualAttacks(level,victim);
        actualCallsites(level,victim);
        controls(level,victim);
        reviewedIntegrationCases(level,victim);
        effects(level,victim);
    }

    public static final class TransientAccessor {
        private boolean ready;
        public int readValue() {
            if (!ready) throw new IllegalStateException("fixture not ready");
            return 42;
        }
    }

    private static void reviewedIntegrationCases(ServerLevel level,BossBalanceTests.TestPlayer victim) throws Exception {
        Class<?> damage = Class.forName("survival.balance.BossDamageBalance");
        Method invoke = damage.getDeclaredMethod("invoke",Object.class,String.class);
        invoke.setAccessible(true);
        TransientAccessor transientAccessor = new TransientAccessor();
        BossBalanceTests.result("reflective_first_call_failed","all",1,invoke.invoke(null,transientAccessor,"readValue") == null ? 1 : 0);
        transientAccessor.ready = true;
        BossBalanceTests.result("reflective_transient_failure_recovers","all",42,((Number)invoke.invoke(null,transientAccessor,"readValue")).intValue());

        class EarlierModifier implements Consumer<LivingIncomingDamageEvent> {
            float multiplier = 0.5F;
            public void accept(LivingIncomingDamageEvent event) {
                if (event.getEntity() == victim) event.setAmount(event.getAmount() * multiplier);
            }
        }
        var modifier = new EarlierModifier();
        LivingEntity gauntlet = BossBalanceTests.damageBoss(level,"bosses_of_mass_destruction:gauntlet");
        LivingEntity remnant = BossBalanceTests.damageBoss(level,"cataclysm:ancient_remnant");
        LivingEntity hydra = BossBalanceTests.damageBoss(level,"twilightforest:hydra");
        LivingEntity knight = BossBalanceTests.damageBoss(level,"twilightforest:knight_phantom");
        try {
            NeoForge.EVENT_BUS.addListener(EventPriority.LOW,LivingIncomingDamageEvent.class,modifier);
            // A raw Hard punch of 24 crosses the 20-point classification boundary at half damage.
            measureHit(victim,"earlier_modifier_keeps_gauntlet_punch",level.damageSources().mobAttack(gauntlet),
                16F,BalanceExpectations.diamondHearts(BalanceExpectations.rawForDiamond(4.5) / 2));
            measureHit(victim,"earlier_modifier_scales_proportional_hit_once",level.damageSources().mobAttack(remnant),
                34.75F,BalanceExpectations.diamondHearts(BalanceExpectations.rawForDiamond(4.5) / 2));
            var mortarType = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE,ResourceLocation.parse("twilightforest:hydra_mortar")));
            DamageSource mortar = new DamageSource(mortarType,hydra,hydra);
            measureHit(victim,"earlier_modifier_scales_capped_hit_once",mortar,
                mortar.scalesWithDifficulty() ? 8F : 12F,BalanceExpectations.diamondHearts(6));
            modifier.multiplier = 2;
            measureHit(victim,"earlier_increase_keeps_fixed_punch_profile",level.damageSources().mobAttack(gauntlet),
                16F,BalanceExpectations.diamondHearts(BalanceExpectations.rawForDiamond(4.5) * 2));
            measureHit(victim,"earlier_increase_stops_at_mortar_cap",mortar,
                mortar.scalesWithDifficulty() ? 32F : 48F,BalanceExpectations.target("hydra.mortar"));
            var hauntType = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE,ResourceLocation.parse("twilightforest:haunt")));
            var haunt = new DamageSource(hauntType,knight,knight);
            measureHit(victim,"earlier_increase_above_knightmetal_native_baseline",haunt,
                haunt.scalesWithDifficulty() ? 7F : 10.5F,BalanceExpectations.diamondHearts(BalanceExpectations.rawForDiamond(2) * 2));
        } finally {
            NeoForge.EVENT_BUS.unregister(modifier);
            gauntlet.discard();
            remnant.discard();
            hydra.discard();
            knight.discard();
        }
        for (String id : List.of("twilightforest:naga","twilightforest:minoshroom","twilightforest:knight_phantom",
                "twilightforest:snow_queen","bosses_of_mass_destruction:gauntlet","bosses_of_mass_destruction:obsidilith","cataclysm:maledictus")) {
            LivingEntity boss = BossBalanceTests.damageBoss(level,id);
            LivingEntity control = BossBalanceTests.damageBoss(level,"minecraft:zombie");
            try {
                var holder = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                    .getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE,ResourceLocation.parse("minecraft:cactus")));
                DamageSource cactus = new DamageSource(holder,boss,boss);
                // Twilight also applies a held Knightmetal weapon's bonus to an attributed
                // cactus source. Use an unmanaged attacker with the same weapon as a control.
                control.setItemSlot(EquipmentSlot.MAINHAND,boss.getMainHandItem().copy());
                DamageSource controlSource = new DamageSource(holder,control,control);
                BossBalanceTests.resetDamagePlayer(victim);
                double before = victim.getHealth();
                victim.hurt(controlSource,controlSource.scalesWithDifficulty() ? 2F/1.5F : 2F);
                double nativeHearts = (before - victim.getHealth()) / 2;
                measureHit(victim,"unknown_boss_damage_passes_through_" + id,cactus,cactus.scalesWithDifficulty() ? 2F/1.5F : 2F,nativeHearts);
            } finally { boss.discard(); control.discard(); }
        }
        rollbackCommands(level);
        limitedHealthAttribute(level);
    }

    private static void limitedHealthAttribute(ServerLevel level) throws Exception {
        LivingEntity boss = BossBalanceTests.damageBoss(level,"minecraft:warden");
        try {
            // Give only this fixture a vanilla-range health attribute. The registry and all
            // other entities keep the pack's actual AttributeFix settings.
            var narrow = new net.minecraft.world.entity.ai.attributes.RangedAttribute("fixture.max_health",500,1,1024);
            var health = new net.minecraft.world.entity.ai.attributes.AttributeInstance(net.minecraft.core.Holder.direct(narrow),unused -> {});
            Field field = net.minecraft.world.entity.ai.attributes.AttributeMap.class.getDeclaredField("attributes");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            var attributes = (Map<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>,
                net.minecraft.world.entity.ai.attributes.AttributeInstance>)field.get(boss.getAttributes());
            attributes.put(Attributes.MAX_HEALTH,health);
            boss.setHealth(250);
            Method apply = Class.forName("survival.balance.BossHealthBalance").getMethod("applyInitialProfile",LivingEntity.class);
            apply.invoke(null,boss);
            BossBalanceTests.result("limited_realized_maximum","minecraft:warden",1024,boss.getMaxHealth());
            BossBalanceTests.result("limited_saved_target_is_reachable","minecraft:warden",1024,
                boss.getPersistentData().getCompound("survival_boss_balance_health").getDouble("target_hp"));
            apply.invoke(null,boss);
            BossBalanceTests.result("limited_wounded_fraction_survives_second_join","minecraft:warden",512,boss.getHealth());
        } finally { boss.discard(); }
    }

    private static void measureHit(BossBalanceTests.TestPlayer victim,String label,DamageSource source,float input,double expected) throws Exception {
        BossBalanceTests.resetDamagePlayer(victim);
        double before = victim.getHealth();
        victim.hurt(source,input);
        BossBalanceTests.result(label,"all",expected,(before - victim.getHealth()) / 2);
    }

    private static void rollbackCommands(ServerLevel level) throws Exception {
        LivingEntity boss = BossBalanceTests.damageBoss(level,"minecraft:warden");
        try {
            if (!level.addFreshEntity(boss)) throw new IllegalStateException("Rollback fixture could not join");
            var dispatch = level.getServer().getCommands().getDispatcher();
            var console = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput();
            String uuid = boss.getUUID().toString();
            String attribute = "attribute " + uuid + " minecraft:generic.max_health ";
            dispatch.execute(attribute + "modifier add bbtest:other 8 add_value",console);
            dispatch.execute(attribute + "modifier add survival_tweaks:twilight_boss_health_3x 0.25 add_multiplied_total",console);
            boss.setHealth(boss.getMaxHealth() * 0.25F);
            float fraction = boss.getHealth() / boss.getMaxHealth();
            dispatch.execute("data get entity " + uuid + " Health",console);
            dispatch.execute(attribute + "get",console);
            dispatch.execute(attribute + "modifier remove survival_boss_balance:health",console);
            dispatch.execute(attribute + "modifier remove survival_tweaks:twilight_boss_health_3x",console);
            dispatch.execute(attribute + "get",console);
            dispatch.execute("data modify entity " + uuid + " Health set value " + Float.toString(boss.getMaxHealth() * fraction) + "f",console);
            BossBalanceTests.result("rollback_unrelated_modifier_preserved","minecraft:warden",508,boss.getMaxHealth());
            BossBalanceTests.result("rollback_health_fraction_preserved","minecraft:warden",127,boss.getHealth());
        } finally { boss.discard(); }
    }

    private static void actualAttacks(ServerLevel level,BossBalanceTests.TestPlayer victim) {
        for(String id:List.of("twilightforest:naga","twilightforest:minoshroom","bosses_of_mass_destruction:gauntlet"))try{
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity boss=BossBalanceTests.damageBoss(level,id);
            double expected=id.endsWith(":naga")?4.5:id.endsWith(":minoshroom")?3.5:4.5;
            double before=victim.getHealth();((Mob)boss).doHurtTarget(victim);
            BossBalanceTests.result("actual_doHurtTarget",id,expected,(before-victim.getHealth())/2);boss.discard();
        }catch(Throwable ex){BossBalanceTests.error("actual_doHurtTarget",id,ex);}
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity queen=BossBalanceTests.damageBoss(level,"twilightforest:snow_queen");
            double before=victim.getHealth();queen.getClass().getMethod("doBreathAttack",Entity.class).invoke(queen,victim);
            BossBalanceTests.result("actual_breath_method","twilightforest:snow_queen",.75,(before-victim.getHealth())/2);queen.discard();
        }catch(Throwable ex){BossBalanceTests.error("actual_breath_method","twilightforest:snow_queen",ex);}
        for(String[] row:new String[][]{
            {"bosses_of_mass_destruction:lich","bosses_of_mass_destruction:blue_fireball","2.5"},
            {"bosses_of_mass_destruction:void_blossom","bosses_of_mass_destruction:petal_blade","4.5"},
            {"bosses_of_mass_destruction:void_blossom","bosses_of_mass_destruction:spore_ball","1.125"}
        })try{
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity boss=BossBalanceTests.damageBoss(level,row[0]);Entity projectile=createDirect(level,row[1],boss);
            Method method=findMethod(projectile.getClass(),"entityHit",EntityHitResult.class);
            if(method==null)method=findMethod(projectile.getClass(),"onHitEntity",EntityHitResult.class);
            if(method==null)throw new NoSuchMethodException("Projectile hit method "+row[1]);
            method.setAccessible(true);double before=victim.getHealth();method.invoke(projectile,new EntityHitResult(victim));
            BossBalanceTests.result("actual_projectile_hit",row[1],Double.parseDouble(row[2]),(before-victim.getHealth())/2);projectile.discard();boss.discard();
        }catch(Throwable ex){BossBalanceTests.error("actual_projectile_hit",row[1],ex);}
    }

    /** Runs installed mod damage methods, including the precise frames used to distinguish shared sources. */
    private static void actualCallsites(ServerLevel level,BossBalanceTests.TestPlayer victim) {
        for(String action:List.of("WaveAction","BurstAction","SpikeAction"))try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity boss=BossBalanceTests.damageBoss(level,"bosses_of_mass_destruction:obsidilith");
            // Wave/burst retain default state; delayed spikes deliberately conflict with a later wave state.
            if(action.equals("SpikeAction"))setField(boss,"currentAttack",(byte)6);
            Class<?> clazz=Class.forName("com.cerbon.bosses_of_mass_destruction.entity.custom.obsidilith."+action);
            Object instance=clazz.getConstructor(action.equals("BurstAction")?LivingEntity.class:Mob.class).newInstance(boss);
            Method method=clazz.getDeclaredMethod("damageEntity",LivingEntity.class);method.setAccessible(true);
            double before=victim.getHealth();method.invoke(instance,victim);
            BossBalanceTests.result("actual_callsite_"+action,"bosses_of_mass_destruction:obsidilith",action.equals("SpikeAction")?4:2,(before-victim.getHealth())/2);boss.discard();
        }catch(Throwable ex){BossBalanceTests.error("actual_callsite_"+action,"obsidilith",ex);}
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity boss=BossBalanceTests.damageBoss(level,"bosses_of_mass_destruction:void_blossom");
            Entity projectile=createDirect(level,"bosses_of_mass_destruction:spore_ball",boss);
            Method method=projectile.getClass().getDeclaredMethod("lambda$doExplosion$2",LivingEntity.class,LivingEntity.class);method.setAccessible(true);
            double before=victim.getHealth();method.invoke(projectile,boss,victim);
            BossBalanceTests.result("actual_callsite_spore_burst","bosses_of_mass_destruction:void_blossom",1.125,(before-victim.getHealth())/2);projectile.discard();boss.discard();
        }catch(Throwable ex){BossBalanceTests.error("actual_callsite_spore_burst","void_blossom",ex);}
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity boss=BossBalanceTests.damageBoss(level,"bosses_of_mass_destruction:gauntlet");
            Class<?> clazz=Class.forName("com.cerbon.bosses_of_mass_destruction.entity.custom.gauntlet.LaserAction");
            Class<?> scheduler=Class.forName("com.cerbon.cerbons_api.api.general.event.EventScheduler");
            Object instance=clazz.getConstructor(boss.getClass(),scheduler,java.util.function.Supplier.class,ServerLevel.class)
                .newInstance(boss,null,(java.util.function.Supplier<Boolean>)()->false,level);
            Method method=clazz.getDeclaredMethod("applyLaserToEntities",Vec3.class);method.setAccessible(true);
            // A straight ray through the actual registered player ensures the real laser geometry/hit loop runs.
            Vec3 end=boss.getEyePosition().add(victim.getEyePosition().subtract(boss.getEyePosition()).scale(2));
            double before=victim.getHealth();method.invoke(instance,end);
            BossBalanceTests.result("actual_callsite_laser","bosses_of_mass_destruction:gauntlet",.5,(before-victim.getHealth())/2);boss.discard();
        }catch(Throwable ex){BossBalanceTests.error("actual_callsite_laser","gauntlet",ex);}
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity boss=BossBalanceTests.damageBoss(level,"twilightforest:naga");
            Class<?> clazz=Class.forName("twilightforest.entity.boss.NagaSegment");
            Object segment=clazz.getConstructor(boss.getClass()).newInstance(boss);
            Method method=clazz.getDeclaredMethod("collideWithEntity",Entity.class);method.setAccessible(true);
            double before=victim.getHealth();method.invoke(segment,victim);
            BossBalanceTests.result("actual_callsite_body_collision","twilightforest:naga",1.5,(before-victim.getHealth())/2);boss.discard();
        }catch(Throwable ex){BossBalanceTests.error("actual_callsite_body_collision","naga",ex);}
    }

    private static void controls(ServerLevel level,BossBalanceTests.TestPlayer victim) {
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity zombie=BossBalanceTests.damageBoss(level,"minecraft:zombie");
            double before=victim.getHealth();victim.hurt(level.damageSources().mobAttack(zombie),5f);
            BossBalanceTests.result("nonboss_damage_unchanged","minecraft:zombie",BalanceExpectations.diamondHearts(7.5),(before-victim.getHealth())/2);zombie.discard();
        }catch(Throwable ex){BossBalanceTests.error("nonboss_damage_unchanged","minecraft:zombie",ex);}
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity lich=BossBalanceTests.damageBoss(level,"bosses_of_mass_destruction:lich");
            Entity projectile=createDirect(level,"bosses_of_mass_destruction:blue_fireball",victim);
            DamageSource reflected=level.damageSources().thrown(projectile,victim);
            double before=victim.getHealth();victim.hurt(reflected,9f);
            BossBalanceTests.result("player_reflected_projectile_unchanged","bosses_of_mass_destruction:blue_fireball",BalanceExpectations.diamondHearts(9),(before-victim.getHealth())/2);projectile.discard();lich.discard();
        }catch(Throwable ex){BossBalanceTests.error("reflected_projectile","player",ex);}
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity lich=BossBalanceTests.damageBoss(level,"bosses_of_mass_destruction:lich");
            DamageSource explosion=level.damageSources().explosion(lich,lich);double before=victim.getHealth();victim.hurt(explosion,2f);
            BossBalanceTests.result("weak_explosion_not_inflated","bosses_of_mass_destruction:lich",BalanceExpectations.diamondHearts(3),(before-victim.getHealth())/2);lich.discard();
        }catch(Throwable ex){BossBalanceTests.error("weak_explosion","lich",ex);}
        try {
            LivingEntity naga=BossBalanceTests.damageBoss(level,"twilightforest:naga");LivingEntity cow=BossBalanceTests.damageBoss(level,"minecraft:cow");cow.setInvulnerable(false);
            double before=cow.getHealth();cow.hurt(level.damageSources().mobAttack(naga),5f);
            BossBalanceTests.result("nonplayer_victim_unchanged","minecraft:cow",5,before-cow.getHealth());cow.discard();naga.discard();
        }catch(Throwable ex){BossBalanceTests.error("nonplayer_victim","cow",ex);}
    }
    private static void effects(ServerLevel level,BossBalanceTests.TestPlayer victim) {
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity naga=BossBalanceTests.damageBoss(level,"twilightforest:naga");
            victim.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,100,0));
            double before=victim.getHealth();victim.hurt(level.damageSources().mobAttack(naga),5f);
            BossBalanceTests.result("resistance_preserved","twilightforest:naga",3.6,(before-victim.getHealth())/2);naga.discard();
        }catch(Throwable ex){BossBalanceTests.error("resistance_preserved","naga",ex);}
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity hydra=BossBalanceTests.damageBoss(level,"twilightforest:hydra");
            victim.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,100,0));
            var type=level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE,ResourceLocation.parse("twilightforest:hydra_fire")));
            double before=victim.getHealth();victim.hurt(new DamageSource(type,hydra),19f);
            BossBalanceTests.result("fire_resistance_preserved","twilightforest:hydra",0,(before-victim.getHealth())/2);hydra.discard();
        }catch(Throwable ex){BossBalanceTests.error("fire_resistance_preserved","hydra",ex);}
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity ignis=BossBalanceTests.damageBoss(level,"cataclysm:ignis");
            var brand=level.registryAccess().registryOrThrow(Registries.MOB_EFFECT).getHolderOrThrow(ResourceKey.create(Registries.MOB_EFFECT,ResourceLocation.parse("cataclysm:blazing_brand")));
            victim.addEffect(new MobEffectInstance(brand,100,4));
            BossBalanceTests.result("brand_v_armor","player",0,victim.getAttributeValue(Attributes.ARMOR));
            BossBalanceTests.result("brand_v_toughness","player",0,victim.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
            double before=victim.getHealth();victim.hurt(level.damageSources().mobAttack(ignis),100/1.5f);
            BossBalanceTests.result("brand_v_heavy_eight_heart_limit","cataclysm:ignis",8,(before-victim.getHealth())/2);ignis.discard();
        }catch(Throwable ex){BossBalanceTests.error("brand_v","ignis",ex);}
        try {
            BossBalanceTests.resetDamagePlayer(victim);LivingEntity naga=BossBalanceTests.damageBoss(level,"twilightforest:naga");
            for(EquipmentSlot slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET))victim.setItemSlot(slot,ItemStack.EMPTY);
            BossBalanceTests.updateEquipment(victim);double before=victim.getHealth();victim.hurt(level.damageSources().mobAttack(naga),5f);
            BossBalanceTests.result("unarmored_not_globally_capped","twilightforest:naga",1,(before-victim.getHealth())/2>6?1:0);naga.discard();
        }catch(Throwable ex){BossBalanceTests.error("unarmored","naga",ex);}
    }
    private static Entity createDirect(ServerLevel level,String id,Entity owner) throws Exception {
        ResourceLocation key=ResourceLocation.parse(id);
        if(!BuiltInRegistries.ENTITY_TYPE.containsKey(key))throw new IllegalArgumentException("Missing projectile type "+id);
        Entity entity=BuiltInRegistries.ENTITY_TYPE.get(key).create(level);if(entity==null)throw new IllegalStateException("Null projectile "+id);
        entity.moveTo(8,220,6,0,0);if(entity instanceof Projectile projectile)projectile.setOwner(owner);
        return entity;
    }
    private static void setField(Object object,String name,Object value) throws Exception {
        for(Class<?> c=object.getClass();c!=null;c=c.getSuperclass())try{Field f=c.getDeclaredField(name);f.setAccessible(true);f.set(object,value);return;}catch(NoSuchFieldException ignored){}
        throw new NoSuchFieldException(name);
    }
    private static void call(Object object,String name,Class<?> type,Object value) throws Exception {object.getClass().getMethod(name,type).invoke(object,value);}
    private static Method findMethod(Class<?> c,String name,Class<?>...args){for(;c!=null;c=c.getSuperclass())try{return c.getDeclaredMethod(name,args);}catch(NoSuchMethodException ignored){}return null;}
    private static void setAnimation(Entity entity,String contains) throws Exception {
        for(Field field:entity.getClass().getFields())if(java.lang.reflect.Modifier.isStatic(field.getModifiers())&&field.getType().getSimpleName().equals("Animation")&&field.getName().contains(contains)){
            Object animation=field.get(null);entity.getClass().getMethod("setAnimation",field.getType()).invoke(entity,animation);return;
        }
        throw new IllegalArgumentException("No animation containing "+contains+" on "+entity.getClass().getName());
    }
}
