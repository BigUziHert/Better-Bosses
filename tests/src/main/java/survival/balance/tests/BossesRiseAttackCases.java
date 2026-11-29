package survival.balance.tests;

import com.google.gson.GsonBuilder;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/** Native Rise methods and real Player.hurt; no mocked outgoing events. */
final class BossesRiseAttackCases {
    private static final String NS = "block_factorys_bosses:";
    private static final List<Map<String,Object>> MEASUREMENTS = new ArrayList<>();
    @FunctionalInterface private interface Attack {
        void perform(LivingEntity boss, BossBalanceTests.TestPlayer victim, List<Entity> effects) throws Exception;
    }

    static void run(ServerLevel level, BossBalanceTests.TestPlayer victim) {
        MEASUREMENTS.clear();
        for (boolean protectedArmor : new boolean[]{false,true}) {
            melee(level,victim,protectedArmor,"infernal_dragon","claw_attack",4.5,1);
            melee(level,victim,protectedArmor,"infernal_dragon","bite_attack",4,1);
            melee(level,victim,protectedArmor,"infernal_dragon","tail_swipe",6,1);
            projectile(level,victim,protectedArmor,"infernal_dragon","blazing_fire_ball",3.5,false);
            attack(level,victim,protectedArmor,"infernal_dragon","breath_magic_native",.75,true,false,(boss,p,effects)->{
                ((Mob)boss).setTarget(p);
                boss.moveTo(p.getX(),p.getY()-boss.getEyeHeight()+.3,p.getZ()-5,0,0);
                set(boss,"previousFireBreathTarget",p.position().add(0,.3,0));
                p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,200));
                invoke(boss,"spawnFireBreath",new Class<?>[0]);
            });
            blast(level,victim,protectedArmor,"infernal_dragon","blazing_fire_ball",5);

            melee(level,victim,protectedArmor,"underworld_knight","light_attack_1",4,1);
            melee(level,victim,protectedArmor,"underworld_knight","heavy_attack",6,1);
            attack(level,victim,protectedArmor,"underworld_knight","heavy_attack_phase2_native",6,false,false,(boss,p,effects)->{
                setPhase(boss,2);
                invoke(boss,"setState",new Class<?>[]{String.class},"heavy_attack");
                invoke(boss,"attackEntity",new Class<?>[]{Entity.class,float.class},p,1F);
                BossBalanceTests.result("rise_knight_phase2_retained_"+protectedArmor,NS+"underworld_knight",2,getPhase(boss));
            });
            attack(level,victim,protectedArmor,"underworld_knight","repel_native",BalanceExpectations.diamondHearts(1.95),false,false,(boss,p,effects)->{
                boss.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(13);
                invoke(boss,"setState",new Class<?>[]{String.class},"revenge_attack");
                invoke(boss,"attackEntity",new Class<?>[]{Entity.class,float.class},p,.1F);
            });
            projectile(level,victim,protectedArmor,"underworld_knight","sword_wave",3,true);
            projectile(level,victim,protectedArmor,"underworld_knight","soul_shockwave",3,false);
            projectile(level,victim,protectedArmor,"underworld_knight","rift_projectile",1.25,true);
            projectile(level,victim,protectedArmor,"underworld_knight","big_rift_projectile",1.25,true);
            attack(level,victim,protectedArmor,"underworld_knight","soul_blast_native",BalanceExpectations.diamondHearts(6),false,false,(boss,p,effects)->{
                Entity wave=effect(level,"soul_shockwave",boss,p,effects);
                invoke(wave,"onHitSomething",new Class<?>[]{Entity.class},p);
            });
            attack(level,victim,protectedArmor,"underworld_knight","ground_wave_native",2.5,true,false,(boss,p,effects)->{
                // At elapsed 28 the native expanding ring begins. Put the player
                // at its first exact ring sample, preserving native hit cooldowns.
                invoke(boss,"setState",new Class<?>[]{String.class},"combo_attack_1");
                set(boss,"timer",130);
                boss.moveTo(p.getX()-2,p.getY(),p.getZ()-4,0,0);
                Class<?> procedure=Class.forName("net.unusual.block_factorys_bosses.procedures.UnderworldKnightOnEntityTickUpdateProcedure");
                procedure.getMethod("attackCombo1",boss.getClass(),net.minecraft.world.level.LevelAccessor.class).invoke(null,boss,level);
            });

            melee(level,victim,protectedArmor,"yeti","SWIPE_1",4,.8F);
            melee(level,victim,protectedArmor,"yeti","GROUND_SMASH",6,1.2F);
            attack(level,victim,protectedArmor,"yeti","frost_native",.75,true,false,(boss,p,effects)->
                invoke(boss,"attackEntity",new Class<?>[]{Entity.class,float.class,DamageSource.class},p,.225F,level.damageSources().freeze()));
            for (String spike : new String[]{"ice_spike","ice_spike_cluster"}) {
                attack(level,victim,protectedArmor,"yeti",spike+"_native",spike.equals("ice_spike")?2.5:4.5,true,false,(boss,p,effects)->{
                    Entity entity=effect(level,spike,boss,p,effects);
                    invoke(entity,"setOwnerUUID",new Class<?>[]{java.util.UUID.class},boss.getUUID());
                    invoke(entity,"setDelay",new Class<?>[]{int.class},1);
                    entity.tickCount=1;
                    entity.baseTick();
                });
            }
            projectile(level,victim,protectedArmor,"yeti","ice_spike_pr",2.5,true);
            attack(level,victim,protectedArmor,"yeti","ice_projectile_player_touch",2.5,true,false,(boss,p,effects)->{
                Entity entity=effect(level,"ice_spike_pr",boss,p,effects);
                invoke(entity,"playerTouch",new Class<?>[]{Player.class},p);
            });

            sandworm(level,victim,protectedArmor,"IDLE_STATE","contact",4.5,1);
            sandworm(level,victim,protectedArmor,"BITE_STATE","bite",6,1);
            sandworm(level,victim,protectedArmor,"EARTHQUAKE_SLAM_STATE","slam",7,1);
            sandworm(level,victim,protectedArmor,"BITE_STATE","bite_half_distance",BalanceExpectations.diamondHearts(BalanceExpectations.rawForDiamond(6)*.5),.5F);
            projectile(level,victim,protectedArmor,"sandworm","poison_spit_pr",2.5,false);
            attack(level,victim,protectedArmor,"sandworm","sand_column_native",2.5,true,false,(boss,p,effects)->{
                Entity column=effect(level,"sand_column",boss,p,effects);
                invoke(column,"setOwner",new Class<?>[]{LivingEntity.class},boss);
                invoke(column,"damageEntity",new Class<?>[]{LivingEntity.class},p);
            });

            attack(level,victim,protectedArmor,"kraken","tentacle_native",5,true,false,(boss,p,effects)->tentacleSlam(level,boss,p,effects,1));
            attack(level,victim,protectedArmor,"kraken","tentacle_native_half_distance",2.5,true,false,
                (boss,p,effects)->tentacleSlam(level,boss,p,effects,.5F));
            projectile(level,victim,protectedArmor,"kraken","kraken_trident",2.5,false);
            blast(level,victim,protectedArmor,"kraken","cannonball",5);
            blast(level,victim,protectedArmor,"kraken","thrown_crate",5);
            attack(level,victim,protectedArmor,"kraken","owned_pirate_native",1.5,false,false,(boss,p,effects)->{
                Mob pirate=(Mob)effect(level,"pirate_rook",boss,p,effects);
                invoke(pirate,"setOwnerUUID",new Class<?>[]{java.util.UUID.class},boss.getUUID());
                pirate.doHurtTarget(p);
            });
            // Native crate impact is entity-less magic followed by an explosion.
            // Assert both profiles were reached and the native compound remains
            // bounded; the exact total varies with native blast exposure.
            compound(level,victim,protectedArmor,"thrown_crate","rise_kraken.crate",1.5+5);
            compound(level,victim,protectedArmor,"cannonball","rise_kraken.cannonball",3+5);
        }
        playerOwnedControls(level,victim);
        writeMeasurements();
    }

    private static void melee(ServerLevel level,BossBalanceTests.TestPlayer p,boolean armor,String bossId,String state,double hearts,float scale) {
        attack(level,p,armor,bossId,state+"_native",hearts,false,false,(boss,victim,effects)->{
            invoke(boss,"setState",new Class<?>[]{String.class},state);
            invoke(boss,"attackEntity",new Class<?>[]{Entity.class,float.class},victim,scale);
        });
    }
    private static void sandworm(ServerLevel level,BossBalanceTests.TestPlayer p,boolean armor,String field,String name,double hearts,float scale) {
        attack(level,p,armor,"sandworm",name+"_native",hearts,false,false,(boss,victim,effects)->{
            Object controller=invoke(boss,"getStateController",new Class<?>[0]);
            Object state=field(boss,field);
            invoke(controller,"push",new Class<?>[]{state.getClass()},state);
            invoke(boss,"attackEntity",new Class<?>[]{Entity.class,float.class},victim,scale);
        });
    }
    private static void projectile(ServerLevel level,BossBalanceTests.TestPlayer p,boolean armor,String bossId,String id,double hearts,boolean bypass) {
        attack(level,p,armor,bossId,id+"_impact_native",hearts,bypass,false,(boss,victim,effects)->{
            Entity entity=effect(level,id,boss,victim,effects);
            invoke(entity,"onHitEntity",new Class<?>[]{EntityHitResult.class},new EntityHitResult(victim));
        });
    }
    private static void blast(ServerLevel level,BossBalanceTests.TestPlayer p,boolean armor,String bossId,String id,double ceiling) {
        attack(level,p,armor,bossId,id+"_blast_native",ceiling,false,true,(boss,victim,effects)->{
            Entity entity=effect(level,id,boss,victim,effects);
            entity.moveTo(victim.getX(),victim.getY()+.8,victim.getZ(),0,0);
            invoke(entity,"onHitBlock",new Class<?>[]{BlockHitResult.class},new BlockHitResult(entity.position(),Direction.UP,entity.blockPosition(),false));
        });
    }
    private static void compound(ServerLevel level,BossBalanceTests.TestPlayer p,boolean armor,String id,String profile,double ceiling) {
        attack(level,p,armor,"kraken",id+"_compound_native",ceiling,true,true,(boss,victim,effects)->{
            long before=profileCount(profile), blastBefore=profileCount("rise_kraken.blast.cap");
            Entity entity=effect(level,id,boss,victim,effects);
            if(id.equals("thrown_crate")) {
                Entity tentacle=effect(level,"kraken_tentacle",boss,victim,effects);
                invoke(tentacle,"setOwner",new Class<?>[]{boss.getClass()},boss);
                ((Projectile)entity).setOwner(tentacle);
            }
            invoke(entity,"onHitEntity",new Class<?>[]{EntityHitResult.class},new EntityHitResult(victim));
            BossBalanceTests.result("rise_"+id+"_impact_classified_"+armor,NS+"kraken",1,profileCount(profile)>before?1:0);
            BossBalanceTests.result("rise_"+id+"_blast_classified_"+armor,NS+"kraken",1,profileCount("rise_kraken.blast.cap")>blastBefore?1:0);
        });
    }
    private static void tentacleSlam(ServerLevel level,LivingEntity boss,BossBalanceTests.TestPlayer victim,List<Entity> effects,float distance) throws Exception {
        Entity tentacle=effect(level,"kraken_tentacle",boss,victim,effects);
        invoke(tentacle,"setOwner",new Class<?>[]{boss.getClass()},boss);
        ((LivingEntity)tentacle).getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(10);
        Class<?> attackTarget=Class.forName("net.unusual.block_factorys_bosses.entity.boss.kraken.KrakenTentacleEntity$AttackTarget");
        var ctor=attackTarget.getDeclaredConstructor(LivingEntity.class,float.class,Vec3.class);ctor.setAccessible(true);
        Object target=ctor.newInstance(victim,distance,Vec3.ZERO);
        // Deliberately before the first baseTick: exercises persisted UUID owner resolution.
        invoke(tentacle,"attackEntityWithSlam",new Class<?>[]{attackTarget,float.class},target,1F);
    }
    private static Entity effect(ServerLevel level,String id,LivingEntity boss,BossBalanceTests.TestPlayer p,List<Entity> effects) throws Exception {
        Entity entity=BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(NS+id)).create(level);
        if(entity==null)throw new IllegalStateException("Missing Rise entity "+id);
        effects.add(entity);entity.moveTo(p.position());
        if(entity instanceof Projectile projectile)projectile.setOwner(boss);
        entity.setDeltaMovement(0,0,1);
        if(entity instanceof AbstractArrow arrow){arrow.setBaseDamage(10);arrow.setCritArrow(false);}
        // The custom ice/sword projectiles expose their own base-damage setter.
        try{invoke(entity,"setBaseDamage",new Class<?>[]{double.class},10d);}catch(NoSuchMethodException ignored){}
        return entity;
    }
    private static void attack(ServerLevel level,BossBalanceTests.TestPlayer p,boolean armor,String bossId,String name,double diamondHearts,boolean bypass,boolean ceiling,Attack action) {
        LivingEntity boss=null;List<Entity> effects=new ArrayList<>();String test="rise_attack_"+name+(armor?"_netherite_p4":"_diamond");
        Map<String,Object> measurement=new LinkedHashMap<>();
        measurement.put("test",test);measurement.put("boss",NS+bossId);
        measurement.put("outfit",armor?"netherite_protection_4":"plain_diamond");
        measurement.put("profile",expectedProfile(bossId,name));
        measurement.put("expectationMode",ceiling?(name.contains("compound")?"compound_ceiling":"positive_at_or_below_cap"):"exact");
        measurement.put("diamondReferenceHearts",diamondHearts);
        measurement.put("sourceArmorBypass",name.contains("compound")?"mixed":bypass);
        try {
            prepare(p,armor);
            boss=BossBalanceTests.damageBoss(level,NS+bossId);
            if(!level.addFreshEntity(boss))throw new IllegalStateException("Cannot add Rise boss for owner resolution");
            boss.moveTo(8,220,6,0,0);((Mob)boss).setNoAi(true);
            String profile=expectedProfile(bossId,name);
            long countBefore=profileCount(profile);
            double before=p.getHealth();action.perform(boss,p,effects);
            double actual=(before-p.getHealth())/2;
            double expected=armor?(bypass?diamondHearts*.36:BalanceExpectations.netheriteProtected(diamondHearts)):diamondHearts;
            long profileEvents=profileCount(profile)-countBefore;
            measurement.put("expectedOutfitHearts",expected);
            measurement.put("observedHearts",actual);
            measurement.put("beforeHealth",before);measurement.put("afterHealth",(double)p.getHealth());
            measurement.put("armor",p.getAttributeValue(Attributes.ARMOR));
            measurement.put("toughness",p.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
            measurement.put("nativeProfileEvents",profileEvents);
            measurement.put("damagePassed",ceiling?actual>0 && actual<=expected+.005:Double.isFinite(actual)&&Math.abs(actual-expected)<.005);
            measurement.put("profilePassed",profileEvents>0);
            if(ceiling) BossBalanceTests.result(test+"_positive_and_capped",NS+bossId,1,actual>0 && actual<=expected+.005?1:0);
            else BossBalanceTests.result(test,NS+bossId,expected,actual);
            BossBalanceTests.result(test+"_native_profile_"+profile,NS+bossId,1,profileCount(profile)>countBefore?1:0);
            BossBalanceTests.result(test+"_context_cleared",NS+bossId,1,Class.forName("survival.balance.BossesRiseDamageContext").getMethod("current").invoke(null)==null?1:0);
            System.out.println("BBRISE_NATIVE "+test+" observedHearts="+actual+" expected"+(ceiling?"Ceiling":"")+"="+expected);
        } catch(Throwable error) {
            measurement.put("error",error.toString());
            measurement.put("damagePassed",false);measurement.put("profilePassed",false);
            BossBalanceTests.error(test,NS+bossId,error);
        }
        finally {
            MEASUREMENTS.add(measurement);
            for(Entity entity:effects)entity.discard();
            if(boss!=null)boss.discard();
            // Native fireball helpers spawn a persistent environmental patch.
            for(Entity entity:level.getEntities(p,p.getBoundingBox().inflate(16))) {
                if(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals(NS+"fire_area"))entity.discard();
            }
        }
    }
    private static void writeMeasurements() {
        try {
            Path destination=Path.of("../tests/results");Files.createDirectories(destination);
            Map<String,Object> report=new LinkedHashMap<>();
            report.put("schemaVersion",1);report.put("bossesRiseVersion","2.1.2-neo-1.21.1");
            report.put("scope","Staged installed native methods against real Player.hurt; each probe starts with fresh equipment and health. Cap/compound rows retain native blast exposure and cooldowns, and record the measured total rather than claiming an exact target.");
            report.put("reference","Hard difficulty, unenchanted diamond armor");
            report.put("measurements",MEASUREMENTS);
            Files.writeString(destination.resolve("bossesrise-native-attacks.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report),StandardCharsets.UTF_8);
            List<String> columns=List.of("test","boss","outfit","profile","expectationMode","diamondReferenceHearts","expectedOutfitHearts","observedHearts","beforeHealth","afterHealth","armor","toughness","sourceArmorBypass","nativeProfileEvents","damagePassed","profilePassed","error");
            StringBuilder csv=new StringBuilder(String.join(",",columns)).append('\n');
            for(Map<String,Object> row:MEASUREMENTS) {
                for(int i=0;i<columns.size();i++) {
                    if(i>0)csv.append(',');
                    csv.append('"').append(String.valueOf(row.getOrDefault(columns.get(i),"")).replace("\"","\"\"")).append('"');
                }
                csv.append('\n');
            }
            Files.writeString(destination.resolve("bossesrise-native-attacks.csv"),csv.toString(),StandardCharsets.UTF_8);
        } catch(Exception error) {BossBalanceTests.error("rise_native_measurement_export","all",error);}
    }
    private static String expectedProfile(String boss,String name) {
        return switch(boss) {
            case "infernal_dragon" -> name.contains("blast")?"rise_dragon.blast.cap":name.contains("breath")?"rise_dragon.breath":name.startsWith("claw")?"rise_dragon.claw":name.startsWith("bite")?"rise_dragon.bite":name.startsWith("tail")?"rise_dragon.tail":"rise_dragon.fireball";
            case "underworld_knight" -> name.startsWith("repel")?"rise_knight.repel.cap":name.startsWith("ground_wave")?"rise_knight.ground_wave":name.startsWith("soul_blast")?"rise_knight.soul_blast.cap":name.contains("rift_projectile")?"rise_knight.rift":name.contains("shockwave")||name.contains("sword_wave")?"rise_knight.shockwave":name.startsWith("heavy")?"rise_knight.heavy":"rise_knight.melee";
            case "yeti" -> name.startsWith("frost")?"rise_yeti.frost":name.startsWith("ice_spike_cluster")?"rise_yeti.ice_cluster":name.contains("projectile")||name.startsWith("ice_spike_pr_")?"rise_yeti.ice_projectile":name.startsWith("ice_spike")?"rise_yeti.ice_spike":name.contains("SMASH")?"rise_yeti.smash":"rise_yeti.melee";
            case "sandworm" -> name.startsWith("sand_column")?"rise_sandworm.sand_column":name.startsWith("poison_spit")?"rise_sandworm.poison_spit":name.startsWith("slam")?"rise_sandworm.slam":name.startsWith("bite")?"rise_sandworm.bite":"rise_sandworm.contact";
            case "kraken" -> name.contains("blast")?"rise_kraken.blast.cap":name.startsWith("tentacle")?"rise_kraken.tentacle":name.startsWith("owned_pirate")?"rise_kraken.minion":name.startsWith("kraken_trident")?"rise_kraken.trident":name.startsWith("thrown_crate")?"rise_kraken.crate":"rise_kraken.cannonball";
            default -> throw new IllegalArgumentException(boss+" "+name);
        };
    }
    private static void prepare(BossBalanceTests.TestPlayer player,boolean protectedArmor) throws Exception {
        BossBalanceTests.resetActualPlayer(player);player.setTicksFrozen(0);player.setSprinting(false);
        if(protectedArmor) {
            Item[] items={Items.NETHERITE_HELMET,Items.NETHERITE_CHESTPLATE,Items.NETHERITE_LEGGINGS,Items.NETHERITE_BOOTS};
            EquipmentSlot[] slots={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
            var protection=player.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.PROTECTION);
            for(int i=0;i<items.length;i++){ItemStack stack=new ItemStack(items[i]);stack.enchant(protection,4);player.setItemSlot(slots[i],stack);}
            BossBalanceTests.updateEquipment(player);
        }
        BossBalanceTests.result("rise_armor"+(protectedArmor?"_p4":"_diamond"),"player",20,player.getAttributeValue(Attributes.ARMOR));
        BossBalanceTests.result("rise_toughness"+(protectedArmor?"_p4":"_diamond"),"player",protectedArmor?12:8,player.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
    }
    private static void playerOwnedControls(ServerLevel level,BossBalanceTests.TestPlayer victim) {
        for(String id:new String[]{"rift_projectile","big_rift_projectile","ice_spike","ice_spike_cluster"}) {
            Entity entity=null;
            try {
                prepare(victim,false);List<Entity> effects=new ArrayList<>();
                BossBalanceTests.TestPlayer owner=BossBalanceTests.damagePlayer(level);
                owner.moveTo(40,220,40,0,0);
                entity=effect(level,id,owner,victim,effects);
                long profilesBefore=allProfileCounts();
                double before=victim.getHealth();
                if(entity instanceof Projectile)invoke(entity,"onHitEntity",new Class<?>[]{EntityHitResult.class},new EntityHitResult(victim));
                else {
                    invoke(entity,"setOwnerUUID",new Class<?>[]{java.util.UUID.class},owner.getUUID());
                    invoke(entity,"setDelay",new Class<?>[]{int.class},1);
                    invoke(entity,"setDamage",new Class<?>[]{float.class},4F);
                    entity.tickCount=1;entity.baseTick();
                }
                BossBalanceTests.result("rise_player_owned_"+id,"player",entity instanceof Projectile?1:2,(before-victim.getHealth())/2);
                BossBalanceTests.result("rise_player_owned_"+id+"_no_balance_profile","player",profilesBefore,allProfileCounts());
            } catch(Throwable error){BossBalanceTests.error("rise_player_owned_"+id,"player",error);}
            finally{if(entity!=null)entity.discard();}
        }
        try {
            prepare(victim,false);long before=allProfileCounts();
            victim.hurt(level.damageSources().magic(),2);
            BossBalanceTests.result("rise_unowned_ambient_magic_unchanged","player",1,(20-victim.getHealth())/2);
            BossBalanceTests.result("rise_unowned_ambient_magic_no_profile","player",before,allProfileCounts());
        } catch(Throwable error){BossBalanceTests.error("rise_unowned_ambient_magic","player",error);}
    }
    @SuppressWarnings("unchecked") private static void setPhase(LivingEntity boss,int phase) throws Exception {
        boss.getEntityData().set((EntityDataAccessor<Integer>)field(boss,"DATA_BOSS_PHASE"),phase);
    }
    @SuppressWarnings("unchecked") private static int getPhase(LivingEntity boss) throws Exception {
        return boss.getEntityData().get((EntityDataAccessor<Integer>)field(boss,"DATA_BOSS_PHASE"));
    }
    @SuppressWarnings("unchecked") private static long allProfileCounts() throws Exception {
        return ((Map<String,Long>)Class.forName("survival.balance.BossDamageBalance").getMethod("profileCounts").invoke(null)).values().stream().mapToLong(Long::longValue).sum();
    }
    @SuppressWarnings("unchecked") private static long profileCount(String key) throws Exception {
        return ((Map<String,Long>)Class.forName("survival.balance.BossDamageBalance").getMethod("profileCounts").invoke(null)).getOrDefault(key,0L);
    }
    private static Object field(Object owner,String name) throws Exception {
        for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass())try{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}catch(NoSuchFieldException ignored){}
        throw new NoSuchFieldException(name);
    }
    private static void set(Object owner,String name,Object value) throws Exception {
        for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass())try{Field f=type.getDeclaredField(name);f.setAccessible(true);f.set(owner,value);return;}catch(NoSuchFieldException ignored){}
        throw new NoSuchFieldException(name);
    }
    private static Object invoke(Object owner,String name,Class<?>[] args,Object...values) throws Exception {
        for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass())try{Method m=type.getDeclaredMethod(name,args);m.setAccessible(true);return m.invoke(owner,values);}catch(NoSuchMethodException ignored){}
        throw new NoSuchMethodException(owner.getClass().getName()+"."+name);
    }
}
