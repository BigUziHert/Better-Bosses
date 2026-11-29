package nativeprobe;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Independent observation mod: no production imports, reflective calls or mixins.
 * Native AI/world/entity/camera clocks run normally. Only explicit staged HP and
 * native damage inputs replace long combat; no completion state/timer writes.
 */
@Mod("rise_native_probe")
public final class NativeProbe {
    private static final Gson JSON=new GsonBuilder().setPrettyPrinting().serializeSpecialFloatingPointValues().create();
    private static final Gson LINE=new GsonBuilder().serializeSpecialFloatingPointValues().create();
    private static final String NS="block_factorys_bosses:";
    private static final List<String> IDS=List.of("infernal_dragon","underworld_knight","yeti","sandworm","kraken");
    private static final Map<String,String> CONFIG=Map.of("infernal_dragon","DRAGON_HEALTH","underworld_knight","KNIGHT_HEALTH","yeti","YETI_HEALTH","sandworm","SANDWORM_HEALTH","kraken","KRAKEN_HEALTH");
    private static final List<Probe> ACTIVE=new ArrayList<>();
    private static final List<Map<String,Object>> FINISHED=new ArrayList<>();
    private static Path output;
    private static CommandSourceStack source;
    private static String mode;

    public NativeProbe(){
        NeoForge.EVENT_BUS.addListener(NativeProbe::commands);
        NeoForge.EVENT_BUS.addListener(NativeProbe::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,NativeProbe::joined);
    }
    private static void commands(RegisterCommandsEvent event){
        var root=Commands.literal("risenative").requires(s->s.hasPermission(2));
        for(String label:List.of("baseline","addon"))root.then(Commands.literal(label)
            .executes(c->start(c.getSource(),label,"all"))
            .then(Commands.argument("boss",StringArgumentType.word()).executes(c->start(c.getSource(),label,StringArgumentType.getString(c,"boss")))));
        root.then(Commands.literal("status").executes(c->{c.getSource().sendSuccess(()->Component.literal("Native probes active="+ACTIVE.size()+" output="+output),false);return ACTIVE.size();}));
        event.getDispatcher().register(root);
    }
    private static int start(CommandSourceStack sender,String label,String selection){
        if(!ACTIVE.isEmpty())throw new IllegalStateException("Native probes already running");
        // Metadata-only A/B identity guard; no add-on classes or APIs are used.
        boolean addon=ModList.get().isLoaded("survival_boss_balance");
        if(addon!=label.equals("addon"))throw new IllegalStateException("A/B identity mismatch: requested "+label+", add-on loaded="+addon);
        if(!selection.equals("all")&&!IDS.contains(selection))throw new IllegalArgumentException("Unknown boss "+selection);
        source=sender;mode=label;FINISHED.clear();
        output=Path.of("native-baseline-results",label+"-"+Instant.now().toString().replace(':','-'));
        try{
            Files.createDirectories(output);
            ServerLevel level=sender.getServer().overworld();
            sender.getServer().setDifficulty(Difficulty.HARD,true);
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,sender.getServer());
            level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(true,sender.getServer());
            var mods=ModList.get().getMods().stream().map(m->Map.of("id",m.getModId(),"version",m.getVersion().toString())).toList();
            Files.writeString(output.resolve("environment.json"),JSON.toJson(Map.of("mode",label,"addonLoaded",addon,"mods",mods,"startedUtc",Instant.now().toString(),"method","Real server/world ticks with native AI; staged HP/native damage and initial setup are logged. No cinematic/state/timer completion writes. No client rendering is inferred from these server observations.")));
            for(String id:IDS)if(selection.equals("all")||selection.equals(id)){
                Probe probe=new Probe(level,id,IDS.indexOf(id));ACTIVE.add(probe);probe.prepare();
            }
            sender.sendSuccess(()->Component.literal("RISE_NATIVE_STARTED "+label+" output="+output),true);
            return ACTIVE.size();
        }catch(Exception error){throw new RuntimeException(error);}
    }
    private static void tick(ServerTickEvent.Post event){
        if(ACTIVE.isEmpty())return;
        for(Probe probe:List.copyOf(ACTIVE))try{probe.step();}catch(Throwable error){probe.finish("fixture_error",error.toString());error.printStackTrace();}
        if(ACTIVE.isEmpty()){
            try{Files.writeString(output.resolve("summary.json"),JSON.toJson(FINISHED));}catch(Exception error){throw new RuntimeException(error);}
            source.sendSuccess(()->Component.literal("RISE_NATIVE_COMPLETE "+mode+" bosses="+FINISHED.size()+" output="+output),true);
        }
    }
    private static void joined(EntityJoinLevelEvent event){
        if(event.getLevel().isClientSide())return;
        Entity entity=event.getEntity();
        for(Probe probe:ACTIVE)if(probe.area.contains(entity.position())&&id(entity).startsWith(NS)){
            var row=new LinkedHashMap<String,Object>();row.put("entity",id(entity));row.put("uuid",entity.getUUID().toString());row.put("position",position(entity));
            if(entity instanceof LivingEntity living){row.put("maxHP",living.getMaxHealth());row.put("health",living.getHealth());}
            probe.emit("native_entity_join",row);
        }
    }
    @FunctionalInterface interface Condition{boolean get()throws Exception;}
    private static final class Probe {
        final ServerLevel level;final String id;final BlockPos origin;final AABB area;
        final List<String> notes=new ArrayList<>();final List<Map<String,Object>> observations=new ArrayList<>();
        final Set<UUID> initial=new HashSet<>();final Set<String> nativeStates=new HashSet<>();
        Witness player;Mob boss;int ticks,stage,stageAt,blackTicks,lockTicks,cameraTicks,deadStateEntries;
        String lastState="",lastSnapshot="",stageName="world_chunk_warmup";boolean finished;
        double nativeConfigHP;long startGameTime;int terminalAt=-1;final List<Integer> phases=new ArrayList<>();
        Object krakenSpawner;final Set<UUID> nativePirates=new HashSet<>();
        Probe(ServerLevel level,String id,int index){this.level=level;this.id=id;origin=new BlockPos(512+index*384,160,512);area=new AABB(origin).inflate(140);}
        void prepare()throws Exception{
            for(Entity entity:level.getAllEntities())if(area.contains(entity.position()))initial.add(entity.getUUID());
            for(int x=(origin.getX()>>4)-4;x<=(origin.getX()>>4)+4;x++)for(int z=(origin.getZ()>>4)-4;z<=(origin.getZ()>>4)+4;z++){level.setChunkForced(x,z,true);level.getChunk(x,z);}
            for(BlockPos p:BlockPos.betweenClosed(origin.offset(-64,-1,-64),origin.offset(64,-1,64)))level.setBlock(p,Blocks.STONE.defaultBlockState(),2);
            Object setting=Class.forName("net.unusual.block_factorys_bosses.configuration.ServerConfiguration").getField(CONFIG.get(id)).get(null);
            nativeConfigHP=((Number)call(setting,"get")).doubleValue();startGameTime=level.getGameTime();
            emit("fixture_prepared",Map.of("origin",List.of(origin.getX(),origin.getY(),origin.getZ()),"effectiveNativeConfigHP",nativeConfigHP));
        }
        void spawn()throws Exception{
            NativeArena.extraArena(level,origin,NS+id);
            player=new Witness(level,new GameProfile(UUID.randomUUID(),"NativeWitness"+IDS.indexOf(id)));
            set(player.connection.getConnection(),"channel",new io.netty.channel.embedded.EmbeddedChannel());
            player.setGameMode(GameType.SURVIVAL);set(player,"spawnInvulnerableTime",0);player.setNoGravity(true);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(10000);player.setHealth(10000);
            player.moveTo(origin.getX()+.5,origin.getY(),origin.getZ()-6,0,0);level.addNewPlayer(player);
            if(id.equals("kraken")){
                BlockPos deck=origin.above(11);
                var state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(NS+"kraken_spawner")).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.NORTH);
                level.setBlock(deck,state,3);krakenSpawner=level.getBlockEntity(deck);
                if(krakenSpawner==null)throw new IllegalStateException("Native Kraken spawner missing");
                player.moveTo(deck.getX()+.5,deck.getY()+1,deck.getZ()+.5,180,0);
                notes.add("Actual shipped ship geometry and native KrakenSpawnerBlockEntity tick/POI/death-listener gate. Three native pirates receive ordinary10HP player-source hits at21tick intervals. No pirate HP/UUID lists are changed; native spawner creates the boss and initial phase.");
                stageName="native_pirate_spawner_gate";stageAt=ticks;emit("native_pirate_gate_started",Map.of("deck",List.of(deck.getX(),deck.getY(),deck.getZ())));return;
            }
            boss=(Mob)BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(NS+id)).create(level);
            if(boss==null)throw new IllegalStateException("Missing native boss "+id);
            boss.moveTo(origin.getBottomCenter());boss.finalizeSpawn(level,level.getCurrentDifficultyAt(origin),MobSpawnType.STRUCTURE,null);
            boss.setPersistenceRequired();boss.setTarget(player);level.addFreshEntity(boss);
            NativeArena.activate(level,boss,player,notes);
            notes.add("Initial 10000HP witness, native AI enabled, normal world/entity ticks. Witness follows if more than24blocks away; no active combat movement controller.");
            emit("native_activation_requested",Map.of("notes",notes,"spawnHP",boss.getHealth(),"spawnMaxHP",boss.getMaxHealth()));
            next("native_activation");
        }
        void step()throws Exception{
            ticks++;
            if(boss==null){if(player==null){if(ticks>=50)spawn();}else{player.doTick();level.getChunkSource().move(player);pirateGate();}if(ticks>=7200&&!finished)finish("activation_timeout","Native spawner did not create boss");return;}
            player.doTick();level.getChunkSource().move(player);
            if(ticks%20==0&&!boss.isRemoved()&&player.distanceToSqr(boss)>576){player.moveTo(boss.getX()+6,boss.getY()+1,boss.getZ(),0,0);emit("witness_reposition",Map.of("position",position(player)));}
            observe();
            switch(id){case "infernal_dragon"->dragon();case "underworld_knight"->knight();case "yeti"->yeti();case "sandworm"->sandworm();case "kraken"->kraken();}
            if(!finished&&ticks>=7200)finish("bounded_timeout","Native stage did not complete in7200 real world ticks: "+stageName);
        }
        void dragon()throws Exception{
            switch(stage){
                case 1->{if(phase()==0){checkpoint("activation_complete");health(.84);next("native_85_percent_knockdown");}}
                case 2->{if(phase()==2){checkpoint("85_percent_phase_complete");health(.49);next("native_50_percent_flight");}}
                case 3->{if(phase()==3){checkpoint("50_percent_phase_complete");health(.24);next("native_25_percent_landing_transform");}}
                case 4->{if(phase()==5&&!state().equals("phase_transition")){checkpoint("25_percent_transform_complete");health(.01);hurt(boss,100000,"terminal_native_player_hit");terminalAt=ticks;next("native_death");}}
                case 5->{if(boss.isRemoved())finish("native_removed","Dragon completed native terminal callback");else if(age()>700)finish("terminal_not_completed","Observed full death bound without extra finisher");}
            }
        }
        void knight()throws Exception{
            switch(stage){
                case 1->{if(phase()==0){checkpoint("activation_complete");health(.001);markHit(100000);next("native_resurrection");}}
                case 2->{if(phase()==2){checkpoint("resurrection_complete");emit("resurrection_health",Map.of("hp",boss.getHealth(),"maxHP",boss.getMaxHealth(),"transformed",call(boss,"isTransformed")));health(.76);markHit(boss.getMaxHealth()*.04f);next("native_75_percent_gate");}}
                case 3->{if(age()>150&&!gate("hpGate75")){checkpoint("75_percent_gate_flag_cleared");health(.51);markHit(boss.getMaxHealth()*.04f);next("native_50_percent_gate");}}
                case 4->{if(age()>150&&!gate("hpGate50")){checkpoint("50_percent_gate_flag_cleared");health(.26);markHit(boss.getMaxHealth()*.04f);next("native_25_percent_gate");}}
                case 5->{if(age()>150&&!gate("hpGate25")){checkpoint("25_percent_gate_flag_cleared");health(.001);markHit(100000);next("native_revenge_sequence");}}
                case 6->{if(state().equals("revenge_knocked_down")){checkpoint("native_revenge_opening");hurt(boss,100000,"revenge_opening_native_player_hit");terminalAt=ticks;next("native_death");}else if(phase()==2&&age()>1200)finish("revenge_window_missed","Native revenge loop returned phase2 without observed opening");}
                case 7->{if(boss.isRemoved())finish("native_removed","Knight final revenge hit and native death callback completed");else if(age()>700)finish("terminal_not_completed","Native death bound elapsed");}
            }
        }
        void yeti()throws Exception{
            int flag=((Number)data(boss,"DATA_IS_ENRAGED")).intValue();
            switch(stage){
                case 1->{if(flag==2){checkpoint("ice_activation_complete");health(.51);hurt(boss,boss.getMaxHealth()*.10f,"native_half_threshold_hit");next("native_enrage");}}
                case 2->{if(flag==5&&!state().equalsIgnoreCase("ENRAGED")){checkpoint("enrage_complete");health(.21);hurt(boss,boss.getMaxHealth()*.05f,"native_ultimate_threshold_hit");next("native_ultimate");}}
                case 3->{int ultimate=((Number)data(boss,"DATA_HAS_USED_ULTIMATE")).intValue();
                    // Native legacy state names persist after their animation
                    // while waiting for a next attack. Observe its real timer
                    // boundary rather than requiring an unrelated new attack.
                    if(ultimate>=3&&Boolean.TRUE.equals(call(boss,"isTimerDone"))){checkpoint("ultimate_native_timer_complete");health(.001);hurt(boss,100000,"terminal_native_player_hit");terminalAt=ticks;next("native_death");}}
                case 4->{if(flag==6){checkpoint("native_frozen_corpse");next("native_corpse_observation");}else if(age()>700)finish("terminal_not_completed","Native frozen corpse flag not reached");}
                case 5->{if(age()>=40){checkpoint("frozen_corpse_persisted_40_ticks");emit("corpse_loot_before_hit",Map.of("items",items()));hurt(boss,1,"separate_native_frozen_corpse_break_hit");next("native_corpse_breakup");}}
                case 6->{if(age()>=2){emit("corpse_loot_after_hit",Map.of("items",items()));finish(boss.isRemoved()?"native_frozen_corpse_then_removed":"corpse_breakup_not_completed","Observed native flag6 corpse for40ticks, then supplied one separate ordinary hit; compare item snapshots for extra drops");}}
            }
        }
        void sandworm()throws Exception{
            switch(stage){
                case 1->{if(phase()==0&&!state().equals("intro_cinematic")&&!state().equals("intro")){
                    checkpoint("activation_complete");
                    // The health-pattern selector is tested on a separate unjoined
                    // actor. It does not consume the live death probe's gates.
                    Mob selector=(Mob)boss.getType().create(level);
                    selector.getAttribute(Attributes.MAX_HEALTH).setBaseValue(boss.getMaxHealth());
                    for(double ratio:new double[]{.74,.49,.24}){selector.setHealth((float)(selector.getMaxHealth()*ratio));Object selected=call(selector,"chooseAttackState");emit("native_selector_probe",Map.of("ratio",ratio,"selected",call(selected,"getName"),"scope","Separate unjoined actor; selector result only, not gate-animation completion"));}
                    next("await_native_vulnerable_death_trigger");}}
                case 2->{if(!boss.isInvulnerable()&&age()>10){hurt(boss,100000,"ordinary_lethal_native_player_hit");if(phase()==1){terminalAt=ticks;next("native_automatic_death");}}}
                case 3->{
                    if(boss.isRemoved())finish("native_removed","Automatic native death callback removed entity; no post-trigger finisher");
                    else if(age()>=1200)finish("native_automatic_death_incomplete","Native dying/dead states and callbacks observed for1200ticks; no corpse finisher or completion flags supplied");}
            }
        }
        void kraken()throws Exception{
            switch(stage){
                case 1->{if(phase()==0&&!state().contains("cinematic")){checkpoint("native_intro_complete");tentacles("first_wave");next("native_tentacle_clear_gate");}}
                case 2->{if(phase()==2&&!state().contains("cinematic")){checkpoint("native_body_phase_complete");tentacles("second_wave");health(.001);hurt(boss,100000,"native_body_terminal_hit");terminalAt=ticks;next("native_death");}
                    else if(phase()==0&&age()%40==1){for(Object object:List.copyOf((List<?>)call(boss,"getLoadedTentacles"))){LivingEntity tentacle=(LivingEntity)object;if(tentacle.isAlive()&&!tentacle.isDeadOrDying())hurt(tentacle,100000,"native_tentacle_player_hit");}}}
                case 3->{if(boss.isRemoved())finish("native_removed","Kraken completed native cinematic callbacks, tentacle gate and death");else if(age()>900)finish("terminal_not_completed","Native terminal bound elapsed");}
            }
        }
        void tentacles(String label)throws Exception{
            List<?> list=(List<?>)call(boss,"getLoadedTentacles");List<Map<String,Object>> rows=new ArrayList<>();
            for(Object object:list){LivingEntity t=(LivingEntity)object;rows.add(Map.of("uuid",t.getUUID().toString(),"hp",t.getHealth(),"maxHP",t.getMaxHealth(),"type",call(t,"getTentacleType").toString()));}
            emit("native_tentacle_wave",Map.of("label",label,"ownedLoadedCount",list.size(),"tentacles",rows));
        }
        @SuppressWarnings("unchecked") void pirateGate()throws Exception{
            var found=level.getEntitiesOfClass(Mob.class,area,e->id(e).equals(NS+"kraken"));
            if(!found.isEmpty()){
                if(found.size()!=1)throw new IllegalStateException("Native spawner created multiple Kraken entities");
                boss=found.getFirst();boss.setPersistenceRequired();boss.setTarget(player);
                emit("native_spawner_created_boss",Map.of("nativePirateUUIDCount",nativePirates.size(),"spawnerRemoved",level.getBlockState(origin.above(11)).isAir(),"spawnPhase",phase(),"maxHP",boss.getMaxHealth(),"hp",boss.getHealth()));
                notes.add("Native server/world ticks; no artificial gameTime increments. No cinematic or phase completion writes. Ship template has no registered StructureStart destruction cache.");
                next("native_activation");return;
            }
            List<UUID> pirates=List.copyOf((List<UUID>)find(krakenSpawner,"pirateList").get(krakenSpawner));
            for(UUID uuid:pirates)if(nativePirates.add(uuid)){Entity entity=level.getEntity(uuid);emit("native_spawner_pirate",Map.of("uuid",uuid.toString(),"entity",entity==null?"unloaded":id(entity)));}
            if(age()%21==0){
                for(UUID uuid:pirates)if(level.getEntity(uuid) instanceof LivingEntity pirate&&!pirate.isDeadOrDying()){
                    player.moveTo(pirate.getX()+1.5,pirate.getY(),pirate.getZ(),90,0);hurt(pirate,10,"native_pregate_pirate_hit");
                }
                BlockPos deck=origin.above(11);player.moveTo(deck.getX()+.5,deck.getY()+1,deck.getZ()+.5,180,0);
                emit("native_pirate_gate_observation",Map.of("remainingNativeUUIDs",pirates.size(),"spawnerPOI",level.getPoiManager().getType(deck).isPresent(),"bossCount",found.size()));
            }
        }
        boolean gate(String name)throws Exception{return (boolean)find(boss,name).get(boss);}
        List<Map<String,Object>> items(){return level.getEntitiesOfClass(ItemEntity.class,area).stream().map(e->{Map<String,Object> row=new LinkedHashMap<>();row.put("item",BuiltInRegistries.ITEM.getKey(e.getItem().getItem()).toString());row.put("count",e.getItem().getCount());return row;}).toList();}
        void markHit(float amount)throws Exception{
            call(boss,"placeMark",new Class<?>[]{float.class},1f);
            Entity mark=boss.getFirstPassenger();if(mark==null||!id(mark).equals(NS+"knight_mark"))throw new IllegalStateException("Native placeMark did not create owned weak point");
            emit("staged_native_mark_creation",Map.of("scope","Native placeMark constructs weakpoint; natural attack selection not being tested","stacksBefore",call(boss,"getImmuneStacks")));
            hurt(mark,amount,"native_weakpoint_player_hit");
        }
        void health(double ratio){float before=boss.getHealth();boss.setHealth((float)(boss.getMaxHealth()*ratio));emit("staged_health_threshold",Map.of("before",before,"after",boss.getHealth(),"ratio",ratio,"maxHP",boss.getMaxHealth()));}
        void hurt(Entity target,float amount,String label){boolean accepted=target.hurt(level.damageSources().playerAttack(player),amount);emit("native_damage_input",Map.of("label",label,"target",id(target),"amount",amount,"accepted",accepted,"bossHPAfter",boss==null?-1:boss.getHealth()));}
        void observe()throws Exception{
            String current=state();nativeStates.add(current);if(current.equals("dead")&&!lastState.equals("dead"))deadStateEntries++;lastState=current;
            int phase=phase();if(!phases.contains(phase))phases.add(phase);
            boolean black=Boolean.TRUE.equals(optional(boss,"getCinematicBlackScreen"));if(black)blackTicks++;
            boolean lock=player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)||player.hasEffect(MobEffects.DAMAGE_RESISTANCE);if(lock)lockTicks++;
            long cameras=level.getEntities((Entity)null,area,e->id(e).equals(NS+"cinematic_kraken")).size();if(cameras>0)cameraTicks++;
            var row=snapshot();row.put("blackScreen",black);row.put("witnessSlowness",player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN));row.put("witnessResistance",player.hasEffect(MobEffects.DAMAGE_RESISTANCE));row.put("cameraEntities",cameras);
            String signature=current+"/"+phase+"/"+black+"/"+lock+"/"+cameras+"/"+row.get("yetiFlag")+"/"+row.get("ultimate");
            if(!signature.equals(lastSnapshot)||ticks%100==0){lastSnapshot=signature;emit("native_observation",row);}
        }
        Map<String,Object> snapshot()throws Exception{
            var row=new LinkedHashMap<String,Object>();row.put("state",state());row.put("phase",phase());row.put("hp",boss.getHealth());row.put("maxHP",boss.getMaxHealth());row.put("removed",boss.isRemoved());row.put("nativeTimer",optional(boss,"getTimer"));row.put("nativeAI",!boss.isNoAi());row.put("position",position(boss));
            if(id.equals("yeti")){row.put("yetiFlag",data(boss,"DATA_IS_ENRAGED"));row.put("ultimate",data(boss,"DATA_HAS_USED_ULTIMATE"));}
            if(id.equals("underworld_knight")){row.put("shieldStacks",call(boss,"getImmuneStacks"));for(String name:List.of("hpGate75","hpGate50","hpGate25","attackPatternIndex"))row.put(name,find(boss,name).get(boss));row.put("attackPattern",String.valueOf(find(boss,"attackPattern").get(boss)));}
            return row;
        }
        int phase()throws Exception{return ((Number)call(boss,"getBossPhase")).intValue();}
        String state()throws Exception{
            Object legacy=optional(boss,"getState");if(legacy!=null)return call(legacy,"name").toString();
            Object controller=call(boss,"getStateController");Object active=call(controller,"getActiveStateRef");return active==null?"":call(active,"getName").toString();
        }
        int age(){return ticks-stageAt;}
        void next(String name){emit("stage_complete",Map.of("stage",stageName,"durationRealTicks",age()));stage++;stageAt=ticks;stageName=name;emit("stage_started",Map.of("stage",name));}
        void checkpoint(String name)throws Exception{var row=snapshot();row.put("name",name);observations.add(row);emit("checkpoint",row);}
        void emit(String record,Map<String,?> values){
            if(output==null)return;var row=new LinkedHashMap<String,Object>();row.put("record",record);row.put("boss",NS+id);row.put("realTicks",ticks);row.put("worldGameTime",level.getGameTime());row.put("stage",stageName);row.put("utc",Instant.now().toString());row.putAll(values);
            try{Files.writeString(output.resolve(id+".jsonl"),LINE.toJson(row)+System.lineSeparator(),StandardOpenOption.CREATE,StandardOpenOption.APPEND);}catch(Exception error){throw new RuntimeException(error);}
        }
        void finish(String outcome,String reason){
            if(finished)return;finished=true;var result=new LinkedHashMap<String,Object>();
            result.put("boss",NS+id);result.put("outcome",outcome);result.put("reason",reason);result.put("realTicks",ticks);result.put("worldGameTicks",level.getGameTime()-startGameTime);result.put("stage",stageName);result.put("nativeConfigHP",nativeConfigHP);result.put("phases",phases);result.put("states",nativeStates);result.put("blackScreenTicks",blackTicks);result.put("witnessLockTicks",lockTicks);result.put("cameraEntityTicks",cameraTicks);result.put("deadStateEntries",deadStateEntries);result.put("terminalRealTicks",terminalAt<0?-1:ticks-terminalAt);result.put("checkpoints",observations);result.put("notes",notes);
            if(boss!=null){result.put("finalHP",boss.getHealth());result.put("finalMaxHP",boss.getMaxHealth());result.put("nativeRemovedBeforeCleanup",boss.isRemoved());}
            var items=level.getEntitiesOfClass(ItemEntity.class,area).stream().map(e->Map.of("item",BuiltInRegistries.ITEM.getKey(e.getItem().getItem()).toString(),"count",e.getItem().getCount())).toList();result.put("observedItems",items);
            FINISHED.add(result);emit("probe_finished",result);System.out.println("RISE_NATIVE_BOSS_COMPLETE "+id+" outcome="+outcome+" ticks="+ticks);
            for(int pass=0;pass<3;pass++)for(Entity entity:new ArrayList<>(level.getEntities((Entity)null,area)))if(!initial.contains(entity.getUUID()))entity.discard();
            if(boss!=null&&!boss.isRemoved())boss.discard();if(player!=null&&!player.isRemoved())player.discard();ACTIVE.remove(this);
            try{Files.writeString(output.resolve(id+"-summary.json"),JSON.toJson(result));}catch(Exception error){throw new RuntimeException(error);}
        }
    }
    private static final class Witness extends FakePlayer{
        Witness(ServerLevel level,GameProfile profile){super(level,profile);}
        @Override public void tick(){nativeCall("tick",void.class,new Class<?>[0]);}
        @Override public boolean isInvulnerableTo(DamageSource damage){return (boolean)nativeCall("isInvulnerableTo",boolean.class,new Class<?>[]{DamageSource.class},damage);}
        private Object nativeCall(String name,Class<?> result,Class<?>[] args,Object...values){try{var lookup=MethodHandles.privateLookupIn(FakePlayer.class,MethodHandles.lookup());var method=lookup.findSpecial(ServerPlayer.class,name,MethodType.methodType(result,args),FakePlayer.class);List<Object> inputs=new ArrayList<>();inputs.add(this);inputs.addAll(List.of(values));return method.invokeWithArguments(inputs);}catch(Throwable error){throw new IllegalStateException(error);}}
    }
    private static String id(Entity entity){return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();}
    private static List<Double> position(Entity entity){return List.of(entity.getX(),entity.getY(),entity.getZ());}
    private static Field find(Object object,String name)throws Exception{for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass())try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field;}catch(NoSuchFieldException ignored){}throw new NoSuchFieldException(name);}
    private static void set(Object object,String name,Object value)throws Exception{find(object,name).set(object,value);}
    private static Object data(Entity object,String name)throws Exception{return object.getEntityData().get((EntityDataAccessor<?>)find(object,name).get(object));}
    private static Object optional(Object object,String name)throws Exception{try{return call(object,name);}catch(NoSuchMethodException absent){return null;}}
    private static Object call(Object object,String name)throws Exception{return call(object,name,new Class<?>[0]);}
    private static Object call(Object object,String name,Class<?>[] types,Object...values)throws Exception{for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass())try{Method method=type.getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(object,values);}catch(NoSuchMethodException ignored){}throw new NoSuchMethodException(object.getClass()+"."+name);}
}
