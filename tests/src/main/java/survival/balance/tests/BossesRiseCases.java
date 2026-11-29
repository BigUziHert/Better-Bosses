package survival.balance.tests;

import com.google.gson.JsonObject;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Native 2.1.2 integration probes. Reflection keeps this helper optional without Bosses Rise. */
final class BossesRiseCases {
    private static final String NS="block_factorys_bosses:";
    private static final Map<String,Double> HEALTH=Map.of(
        "infernal_dragon",1400d,"underworld_knight",1100d,"yeti",1100d,"sandworm",1200d,"kraken",1500d);
    private static final List<String> BOSSES=List.of("infernal_dragon","underworld_knight","yeti","sandworm","kraken");
    private static final List<Entity> CREATED=new ArrayList<>();
    private static final BlockPos CENTER=new BlockPos(8,220,8);

    static void run(ServerLevel level,BossBalanceTests.TestPlayer player) throws Exception {
        for(int x=-40;x<=50;x++) for(int z=-40;z<=50;z++) level.setBlock(new BlockPos(x,219,z),Blocks.STONE.defaultBlockState(),2);
        for(String id:BOSSES) {
            try { health(level,id); }
            catch(Throwable error) { BossBalanceTests.error("rise_health",NS+id,unwrap(error)); }
            finally { cleanup(level); }
        }
        for(String id:BOSSES) {
            try {
                BossBalanceTests.resetActualPlayer(player);
                player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(2000);
                player.setHealth(2000);
                player.moveTo(10,220,10,0,0);
                Mob boss=spawn(level,id,true,false);
                boss.setNoAi(true); boss.setTarget(player); boss.setInvulnerable(false);
                switch(id) {
                    case "infernal_dragon" -> dragon(level,boss,player);
                    case "underworld_knight" -> knight(level,boss,player);
                    case "yeti" -> yeti(level,boss,player);
                    case "sandworm" -> sandworm(level,boss,player);
                    case "kraken" -> kraken(level,boss,player);
                }
                result("phase_keeps_configured_max",id,HEALTH.get(id),boss.getMaxHealth());
            } catch(Throwable error) { BossBalanceTests.error("rise_lifecycle",NS+id,unwrap(error)); }
            finally { cleanup(level); player.removeAllEffects(); player.stopRiding(); }
        }
        try {
            Class.forName("survival.balance.tests.BossesRiseAttackCases")
                .getDeclaredMethod("run",ServerLevel.class,BossBalanceTests.TestPlayer.class).invoke(null,level,player);
        } catch(Throwable error) { BossBalanceTests.error("rise_native_attacks","all",unwrap(error)); }
        finally { cleanup(level); }
    }

    private static Mob spawn(ServerLevel level,String id,boolean join,boolean finalize) {
        EntityType<?> type=BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(NS+id));
        if(type==EntityType.PIG) throw new IllegalArgumentException("Missing Bosses Rise entity "+id);
        Mob boss=(Mob)type.create(level);
        if(boss==null) throw new IllegalStateException("Cannot create "+id);
        boss.moveTo(CENTER.getBottomCenter()); boss.setNoGravity(true); boss.setNoAi(true); boss.setPersistenceRequired();
        if(finalize) boss.finalizeSpawn(level,level.getCurrentDifficultyAt(CENTER),MobSpawnType.COMMAND,null);
        CREATED.add(boss);
        if(join && !level.addFreshEntity(boss)) throw new IllegalStateException("Cannot add "+id);
        return boss;
    }

    private static void health(ServerLevel level,String id) throws Exception {
        double expected=HEALTH.get(id);
        Mob full=spawn(level,id,true,true);
        result("fresh_max",id,expected,full.getMaxHealth());
        result("fresh_full",id,expected,full.getHealth());
        result("one_player_fixed_max",id,expected,full.getMaxHealth());
        List<BossBalanceTests.TestPlayer> party=new ArrayList<>();
        try {
            for(int i=0;i<4;i++) {
                BossBalanceTests.TestPlayer member=BossBalanceTests.damagePlayer(level);
                member.moveTo(4+i,220,10,0,0); party.add(member);
            }
            Mob partyBoss=spawn(level,id,true,true);
            result("five_players_fixed_max",id,expected,partyBoss.getMaxHealth());
            result("five_players_full",id,expected,partyBoss.getHealth());
            partyBoss.discard();
        } finally { for(Entity member:party) member.discard(); }
        full.setHealth(full.getMaxHealth()*.37f);
        CompoundTag saved=new CompoundTag(); full.save(saved); full.discard();
        LivingEntity reload=(LivingEntity)EntityType.create(saved,level).orElseThrow(); CREATED.add(reload);
        level.addFreshEntity(reload);
        result("reload_max",id,expected,reload.getMaxHealth());
        result("reload_ratio",id,.37,reload.getHealth()/reload.getMaxHealth());
        reload.discard();
        Mob wounded=spawn(level,id,false,true);
        wounded.setHealth(wounded.getMaxHealth()*.42f);
        level.addFreshEntity(wounded);
        result("preinstall_wounded_max",id,expected,wounded.getMaxHealth());
        result("preinstall_wounded_ratio",id,.42,wounded.getHealth()/wounded.getMaxHealth());
        wounded.discard();
        Class<?> settingsClass=Class.forName("survival.balance.BalanceSettings");
        Field settings=settingsClass.getDeclaredField("settings"); settings.setAccessible(true);
        Object original=settings.get(null);
        JsonObject custom=((JsonObject)original).deepCopy();
        JsonObject targets=custom.has("healthTargets")?custom.getAsJsonObject("healthTargets"):new JsonObject();
        targets.addProperty(NS+id,expected+333); custom.add("healthTargets",targets);
        try {
            settings.set(null,custom);
            Mob overridden=spawn(level,id,true,true);
            result("custom_max",id,expected+333,overridden.getMaxHealth());
            result("custom_full",id,expected+333,overridden.getHealth());
            overridden.discard();
        } finally { settings.set(null,original); }
    }

    private static void dragon(ServerLevel level,Mob boss,BossBalanceTests.TestPlayer player) throws Exception {
        String id="infernal_dragon";
        BlockState state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(NS+"boss_spawner")).defaultBlockState();
        Class<?> spawnerType=Class.forName("net.unusual.block_factorys_bosses.block.entity.BossSpawnerBlockEntity");
        Object spawner=spawnerType.getConstructor(BlockPos.class,BlockState.class).newInstance(CENTER,state);
        invoke(boss,"onBossSpawnerSpawn",new Class<?>[]{spawnerType},spawner);
        result("spawner_no_immediate_player_lock",id,0,playerLocked(player)?1:0);
        tickObserved(level,boss,player,id,"spawner_intro",3);
        result("spawner_full_hp",id,HEALTH.get(id),boss.getHealth());
        result("spawner_active_phase",id,0,phase(boss));
        result("spawner_wall_context_retained",id,1,Boolean.TRUE.equals(data(boss,"DATA_HAD_SPAWNER"))?1:0);
        for(double ratio:new double[]{.84,.49,.24}) {
            boss.setHealth((float)(boss.getMaxHealth()*ratio));
            invoke(boss,"setState",new Class<?>[]{String.class},"idle");
            boss.setOnGround(true);
            invoke(boss,"manageState",new Class<?>[]{});
            result("gate_no_immediate_player_lock_"+ratio,id,0,playerLocked(player)?1:0);
            tickObserved(level,boss,player,id,"health_gate_"+ratio,4);
            int expected=ratio>.5?2:ratio>.25?3:5;
            result("health_gate_phase_"+ratio,id,expected,phase(boss));
        }
        result("final_visible",id,0,boss.isInvisible()?1:0);
        result("final_not_transforming",id,0,Boolean.TRUE.equals(invoke(boss,"isTransforming",new Class<?>[]{}))?1:0);
        tickObserved(level,boss,player,id,"final_combat_resume",60);
        result("final_combat_resumed",id,1,field(boss,"attack")!=null?1:0);
    }

    private static void knight(ServerLevel level,Mob boss,BossBalanceTests.TestPlayer player) throws Exception {
        String id="underworld_knight";
        invoke(boss,"setBossPhase",new Class<?>[]{int.class},-1); // Native structure's dormant initial state.
        invoke(boss,"setState",new Class<?>[]{String.class},"idle");
        tickObserved(level,boss,player,id,"proximity_intro",4);
        result("proximity_active_phase",id,0,phase(boss));
        result("proximity_not_cinematic",id,0,Boolean.TRUE.equals(invoke(boss,"isCinematic",new Class<?>[]{}))?1:0);
        invoke(boss,"setImmuneStacks",new Class<?>[]{int.class},0); // Reproduce the native marks broken by players.
        boss.setHealth(1); boss.invulnerableTime=0;
        boolean hurt=boss.hurt(level.damageSources().playerAttack(player),10);
        result("lethal_phase_trigger_accepted",id,1,hurt?1:0);
        tickObserved(level,boss,player,id,"resurrection",8);
        result("resurrected_phase",id,2,phase(boss));
        result("resurrected_full",id,HEALTH.get(id),boss.getHealth());
        result("resurrected_transformed",id,1,Boolean.TRUE.equals(invoke(boss,"isTransformed",new Class<?>[]{}))?1:0);
        result("resurrected_attack_selection",id,1,invoke(boss,"getAttackPatternPool",new Class<?>[]{})!=null?1:0);
        invoke(boss,"setImmuneStacks",new Class<?>[]{int.class},0);
        boss.setHealth(1); boss.invulnerableTime=0;
        boss.hurt(level.damageSources().playerAttack(player),10);
        tickObserved(level,boss,player,id,"revenge_phase",4);
        result("revenge_phase_retained",id,3,phase(boss));
    }

    private static void yeti(ServerLevel level,Mob boss,BossBalanceTests.TestPlayer player) throws Exception {
        String id="yeti";
        result("structure_dormant",id,0,((Number)data(boss,"DATA_IS_ENRAGED")).doubleValue());
        BlockPos ice=CENTER.offset(1,0,0); level.setBlock(ice,Blocks.ICE.defaultBlockState(),3);
        BlockEvent.BreakEvent event=new BlockEvent.BreakEvent(level,ice,Blocks.ICE.defaultBlockState(),player);
        NeoForge.EVENT_BUS.post(event);
        result("native_ice_activation",id,1,event.isCanceled()?1:0);
        tickObserved(level,boss,player,id,"ice_intro",4);
        result("ice_active_flag",id,2,((Number)data(boss,"DATA_IS_ENRAGED")).doubleValue());
        boss.setHealth(boss.getMaxHealth()*.51f); boss.invulnerableTime=0;
        result("half_hp_hit_accepted",id,1,boss.hurt(level.damageSources().playerAttack(player),boss.getMaxHealth()*.04f)?1:0);
        result("enrage_no_immediate_player_lock",id,0,playerLocked(player)?1:0);
        tickObserved(level,boss,player,id,"enrage",45);
        result("enraged_flag",id,5,((Number)data(boss,"DATA_IS_ENRAGED")).doubleValue());
        result("enraged_active",id,1,Boolean.TRUE.equals(invoke(boss,"isEnraged",new Class<?>[]{}))?1:0);
        result("enraged_not_intro_or_transform",id,0,isCinematicState(boss)?1:0);
        boss.setHealth(boss.getMaxHealth()*.21f); boss.invulnerableTime=0;
        boss.hurt(level.damageSources().playerAttack(player),boss.getMaxHealth()*.04f);
        result("ultimate_native_gate",id,1,((Number)data(boss,"DATA_HAS_USED_ULTIMATE")).doubleValue());
    }

    private static void sandworm(ServerLevel level,Mob boss,BossBalanceTests.TestPlayer player) throws Exception {
        String id="sandworm";
        invoke(boss,"startFight",new Class<?>[]{});
        tickObserved(level,boss,player,id,"emergence_intro",4);
        result("emergence_active_phase",id,0,phase(boss));
        result("emergence_bar_visible",id,1,((ServerBossEvent)field(boss,"bossEvent")).isVisible()?1:0);
        result("emergence_no_intro_state",id,0,isCinematicState(boss)?1:0);
        for(int i=0;i<3;i++) {
            boss.setHealth((float)(boss.getMaxHealth()*new double[]{.74,.49,.24}[i]));
            Object attack=invoke(boss,"chooseAttackState",new Class<?>[]{});
            String name=(String)invoke(attack,"getName",new Class<?>[]{});
            result("native_gate_"+(i+1),id,1,name.equals("gate_"+(i+1)+"_pattern")?1:0);
            Object controller=invoke(boss,"getStateController",new Class<?>[]{});
            invokeCompatible(controller,"replaceAll",attack);
            invoke(controller,"tick",new Class<?>[]{});
            tickObserved(level,boss,player,id,"gate_"+(i+1)+"_combat",3);
            result("gate_"+(i+1)+"_state_active",id,1,invoke(controller,"getActiveStateRef",new Class<?>[]{})!=null?1:0);
        }
    }

    private static void kraken(ServerLevel level,Mob boss,BossBalanceTests.TestPlayer player) throws Exception {
        String id="kraken";
        invoke(boss,"setShipPosition",new Class<?>[]{BlockPos.class,Direction.class},CENTER,Direction.SOUTH);
        invoke(boss,"setBossPhase",new Class<?>[]{int.class},-1); // Native spawner phase.
        tickObserved(level,boss,player,id,"ship_intro",4);
        result("tentacle_phase",id,0,phase(boss));
        List<?> tentacles=(List<?>)invoke(boss,"getLoadedTentacles",new Class<?>[]{});
        result("first_phase_eight_tentacles",id,8,tentacles.size());
        int number=0;
        for(Object object:List.copyOf(tentacles)) {
            LivingEntity tentacle=(LivingEntity)object; CREATED.add(tentacle);
            result("tentacle_"+(++number)+"_scaled_max",id,HEALTH.get(id)/12,tentacle.getMaxHealth());
            result("tentacle_"+number+"_full",id,tentacle.getMaxHealth(),tentacle.getHealth());
            invoke(tentacle,"killQuietly",new Class<?>[]{});
            for(int tick=0;tick<116&&!tentacle.isRemoved();tick++) tentacle.tick();
        }
        result("arena_loaded",id,1,Boolean.TRUE.equals(invoke(boss,"isArenaLoaded",new Class<?>[]{}))?1:0);
        tickObserved(level,boss,player,id,"tentacles_defeated",4);
        result("body_phase",id,2,phase(boss));
        result("body_visible",id,0,Boolean.TRUE.equals(invoke(boss,"isHidden",new Class<?>[]{}))?1:0);
        result("body_vulnerable",id,0,boss.isInvulnerable()?1:0);
        List<?> next=(List<?>)invoke(boss,"getLoadedTentacles",new Class<?>[]{});
        result("second_phase_tentacles",id,1,next.isEmpty()?0:1);
        for(Object object:next) { LivingEntity tentacle=(LivingEntity)object; CREATED.add(tentacle); result("second_tentacle_scaled_max",id,HEALTH.get(id)/12,tentacle.getMaxHealth()); }
        float before=boss.getHealth(); boss.invulnerableTime=0; boss.hurt(level.damageSources().playerAttack(player),10);
        result("body_accepts_combat_damage",id,1,boss.getHealth()<before?1:0);
    }

    private static void tickObserved(ServerLevel level,Mob boss,BossBalanceTests.TestPlayer player,String id,String label,int ticks) throws Exception {
        int cinematicFrames=0,lockedFrames=0,cameraFrames=0;
        for(int i=0;i<ticks;i++) {
            // The stationary fixture disables navigation/goals. Execute the same native
            // StateController tick that StateGoal would call for these two bosses.
            if(id.equals("sandworm")||id.equals("kraken")) invoke(invoke(boss,"getStateController",new Class<?>[]{}),"tick",new Class<?>[]{});
            boss.tick();
            if(Boolean.TRUE.equals(invoke(boss,"getCinematicBlackScreen",new Class<?>[]{}))) cinematicFrames++;
            if(playerLocked(player)) lockedFrames++;
            for(Entity entity:level.getAllEntities()) if(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals(NS+"cinematic_kraken")) {cameraFrames++;break;}
        }
        result(label+"_no_blackscreen_frames",id,0,cinematicFrames);
        // Native completion callbacks can briefly queue an unstarted cinematic
        // state. Its name alone is not a transmitted animation or camera change.
        result(label+"_completed_cinematic_state",id,0,isCinematicState(boss)?1:0);
        result(label+"_no_player_lock",id,0,lockedFrames);
        result(label+"_no_camera_entities",id,0,cameraFrames);
        result(label+"_player_camera",id,1,player.getCamera()==player?1:0);
    }

    private static boolean playerLocked(BossBalanceTests.TestPlayer player) {
        return player.getEffect(MobEffects.MOVEMENT_SLOWDOWN)!=null||player.getEffect(MobEffects.DAMAGE_RESISTANCE)!=null;
    }

    private static boolean isCinematicState(Mob boss) throws Exception {
        String name;
        try { Object state=invoke(boss,"getState",new Class<?>[]{}); name=(String)invoke(state,"name",new Class<?>[]{}); }
        catch(NoSuchMethodException absent) {
            Object controller=invoke(boss,"getStateController",new Class<?>[]{});
            Object state=invoke(controller,"getActiveStateRef",new Class<?>[]{});
            name=state==null?"":(String)invoke(state,"getName",new Class<?>[]{});
        }
        String value=name.toLowerCase();
        return value.equals("intro")||value.contains("cinematic")||value.equals("phase_transition")||value.equals("resurrect")||value.equals("fake_dead")||value.equals("enraged");
    }

    private static int phase(Mob boss) throws Exception { return ((Number)invoke(boss,"getBossPhase",new Class<?>[]{})).intValue(); }
    private static Object data(Entity entity,String field) throws Exception { return entity.getEntityData().get((EntityDataAccessor<?>)field(entity,field)); }
    private static Object field(Object object,String name) throws Exception {
        for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass()) try { Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(object); } catch(NoSuchFieldException ignored) {}
        throw new NoSuchFieldException(name);
    }
    private static Object invoke(Object object,String name,Class<?>[] types,Object...args) throws Exception {
        for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass()) try { Method method=type.getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(object,args); } catch(NoSuchMethodException ignored) {}
        throw new NoSuchMethodException(object.getClass().getName()+"."+name);
    }
    private static void invokeCompatible(Object object,String name,Object argument) throws Exception {
        for(Method method:object.getClass().getMethods()) if(method.getName().equals(name)&&method.getParameterCount()==1&&method.getParameterTypes()[0].isInstance(argument)) {method.invoke(object,argument);return;}
        throw new NoSuchMethodException(name);
    }
    private static void result(String name,String id,double expected,double actual) { BossBalanceTests.result("rise_"+name,NS+id,expected,actual); }
    private static Throwable unwrap(Throwable error) { return error instanceof java.lang.reflect.InvocationTargetException&&error.getCause()!=null?error.getCause():error; }
    private static void cleanup(ServerLevel level) {
        for(Entity entity:List.copyOf(CREATED)) if(!entity.isRemoved()) entity.discard();
        CREATED.clear();
        List<Entity> extras=new ArrayList<>();
        for(Entity entity:level.getAllEntities()) if(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals("block_factorys_bosses")) extras.add(entity);
        for(Entity entity:extras) if(!entity.isRemoved()) entity.discard();
    }
}
