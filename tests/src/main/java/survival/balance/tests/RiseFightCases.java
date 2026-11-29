package survival.balance.tests;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Continuous Bosses' Rise native-AI phase validation with disclosed avatar HP support.
 * Boss health/phases/cooldowns are never rewritten after activation. Avatar maximum
 * HP is raised only during setup so every phase can be observed without a survival claim.
 */
public final class RiseFightCases {
    private static final Gson JSON=new GsonBuilder().serializeSpecialFloatingPointValues().create();
    private static final List<String> BOSSES=List.of(
        "block_factorys_bosses:infernal_dragon","block_factorys_bosses:underworld_knight",
        "block_factorys_bosses:yeti","block_factorys_bosses:sandworm","block_factorys_bosses:kraken");
    private static final Map<String,Double> EXPECTED_HP=Map.of(
        "block_factorys_bosses:infernal_dragon",1400d,"block_factorys_bosses:underworld_knight",1100d,
        "block_factorys_bosses:yeti",1100d,"block_factorys_bosses:sandworm",1200d,"block_factorys_bosses:kraken",1500d);    private record Request(String boss,String gear,int ticks,String playerName){}
    private static final ArrayDeque<Request> QUEUE=new ArrayDeque<>();
    private static final List<Map<String,Object>> FINISHED=new ArrayList<>();
    private static CommandSourceStack source;
    private static Encounter current;
    private static Path output;
    private static boolean installed;
    private static int serial;
    private static ServerPlayer awaitingRespawn;
    private record CrystalSetup(Vec3 position,boolean showBottom,boolean invulnerable){}
    private static List<CrystalSetup> initialCrystals;

    static boolean busy() { return current!=null || !QUEUE.isEmpty(); }

    private static void stopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        if (source==null || source.getServer()!=event.getServer()) return;
        QUEUE.clear();
        try {
            finish("interrupted", "Server stopped before the encounter completed");
        } finally {
            current=null;
            awaitingRespawn=null;
            initialCrystals=null;
            source=null;
        }
    }

    public static void install(){
        if(installed)return;installed=true;
        NeoForge.EVENT_BUS.addListener(RiseFightCases::stopping);
        NeoForge.EVENT_BUS.addListener(RiseFightCases::pre);
        NeoForge.EVENT_BUS.addListener(RiseFightCases::post);
        NeoForge.EVENT_BUS.addListener(RiseFightCases::damage);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,RiseFightCases::joined);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,true,RiseFightCases::death);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,true,RiseFightCases::heal);
        RiseFightDamageAudit.install();
    }
    public static int start(CommandSourceStack sender,String boss,String gear,int maxTicks){
        return startQueue(sender,boss,gear,maxTicks,null);
    }
    public static int startClient(CommandSourceStack sender,String boss,String gear,int maxTicks,String playerName){
        if(sender.getServer().getPlayerList().getPlayerByName(playerName)==null)throw new IllegalArgumentException("Client player is not connected: "+playerName);
        return startQueue(sender,boss,gear,maxTicks,playerName);
    }
    private static int startQueue(CommandSourceStack sender,String boss,String gear,int maxTicks,String playerName){
        guard();FightLifecycle.requireIdle();
        if(maxTicks<200||maxTicks>24000)throw new IllegalArgumentException("Fight duration must be 200..24000 ticks");
        List<String> ids=boss.equals("all")?BOSSES:
            boss.equals("remaining")||boss.equals("minecraft:remaining")?BOSSES.subList(1,BOSSES.size()):
            boss.equals("last_two")||boss.equals("minecraft:last_two")?BOSSES.subList(3,BOSSES.size()):List.of(boss);
        for(String id:ids)if(!BOSSES.contains(id))throw new IllegalArgumentException("Unknown managed boss: "+id);
        List<String> gears=gear.equals("both")||gear.equals("all")?List.of("diamond","netherite_p4"):List.of(normalizeGear(gear));
        source=sender;FINISHED.clear();serial=0;awaitingRespawn=null;initialCrystals=null;
        output=Path.of("../tests/results/rise-full-fights",Instant.now().toString().replace(':','-'));
        for(String chosen:gears)for(String id:ids)QUEUE.add(new Request(id,chosen,maxTicks,playerName));
        sender.getServer().setDifficulty(Difficulty.HARD,true);
        sender.sendSuccess(()->Component.literal("BBRISEFIGHT_QUEUE started "+QUEUE.size()+" native-AI encounters; disclosed HP TEST SUPPORT; normal incoming damage; controller mode recorded; no human-play claim"),true);
        return QUEUE.size();
    }
    public static int status(CommandSourceStack sender){
        guard();String text="BBRISEFIGHT_STATUS "+JSON.toJson(current==null?Map.of("state",awaitingRespawn==null?"idle":"waiting_for_native_respawn","queued",QUEUE.size(),"finished",FINISHED.size()):current.snapshot("status"));
        sender.sendSuccess(()->Component.literal(text),false);return 1;
    }
    public static int cancel(CommandSourceStack sender){
        guard();QUEUE.clear();if(current!=null)finish("cancelled","Explicit command cancellation");
        sender.sendSuccess(()->Component.literal("BBRISEFIGHT_CANCELLED"),true);return 1;
    }
    private static void guard(){if(!Boolean.getBoolean("survival.bossBalance.testMode"))throw new IllegalStateException("Isolated test-mode JVM required");}
    private static String normalizeGear(String gear){return switch(gear){
        case "diamond","plain_diamond" -> "diamond";
        case "netherite","netherite_p4" -> "netherite_p4";
        default -> throw new IllegalArgumentException("Gear must be diamond, netherite_p4, or both");};}

    private static void pre(ServerTickEvent.Pre event){
        if(source==null||event.getServer()!=source.getServer())return;
        try {
            if(current==null&&!QUEUE.isEmpty()){
                Request next=QUEUE.peekFirst();
                ServerPlayer client=next.playerName==null?null:source.getServer().getPlayerList().getPlayerByName(next.playerName);
                if(next.playerName==null||client!=null&&client.isAlive()&&client!=awaitingRespawn){awaitingRespawn=null;current=new Encounter(QUEUE.removeFirst(),++serial);}
            }
            if(current!=null){
                if(current.evidence.error()!=null)finish("evidence_error",current.evidence.error());
                else current.beforeTick();
            }
        }catch(Throwable error){if(current!=null){current.emit("controller_error",Map.of("error",error.toString()));finish("controller_error",error.toString());}else{QUEUE.clear();error.printStackTrace();}}
    }
    private static void post(ServerTickEvent.Post event){
        if(current==null||event.getServer()!=source.getServer()||!current.running)return;
        try{current.afterTick();}catch(Throwable error){current.emit("controller_error",Map.of("error",error.toString()));finish("controller_error",error.toString());}
    }
    private static void damage(LivingDamageEvent.Post event){
        Encounter fight=current;if(fight==null||!fight.running)return;
        if(event.getEntity()!=fight.player&&!fight.bosses.contains(event.getEntity())
            &&!(id(event.getEntity()).startsWith("block_factorys_bosses:")&&fight.arena.contains(event.getEntity().position())))return;
        fight.lastDamageTick=fight.ticks;
        String kind=event.getEntity()==fight.player?"player_damage":"boss_damage";
        if(event.getEntity()==fight.player){fight.damageTaken+=event.getNewDamage();fight.hitsTaken++;}
        else {fight.damageDealt+=event.getNewDamage();fight.hitsDealt++;}
        fight.emit(kind,Map.of("damage",event.getNewDamage(),"victim",id(event.getEntity()),"hpAfter",event.getEntity().getHealth(),
            "damageType",event.getSource().typeHolder().unwrapKey().map(k->k.location().toString()).orElse("unknown"),
            "direct",id(event.getSource().getDirectEntity()),"owner",id(event.getSource().getEntity())));
    }
    private static void joined(EntityJoinLevelEvent event){
        Encounter fight=current;
        if(fight==null||!fight.spawnStarted||event.getLevel()!=fight.level)return;
        FightLifecycle.tagOwnedSpawn(event.getEntity(),fight.player);
        if(fight.running&&!(event.getEntity() instanceof ServerPlayer)&&fight.arena.contains(event.getEntity().position())) {
            fight.spawned.add(event.getEntity().getUUID());
            if(event.getEntity() instanceof LivingEntity living && id(living).startsWith("block_factorys_bosses:")) {
                fight.emit("entity_spawn",Map.of("entity",id(living),"uuid",living.getUUID().toString(),
                    "health",living.getHealth(),"maxHealth",living.getMaxHealth(),"position",position(living)));
            }
            if(event.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item) {
                fight.nativeItemSpawns++;
                fight.emit("native_item_spawn",Map.of("item",BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString(),"count",item.getItem().getCount(),"position",position(item)));
            }
        }
    }
    private static void death(LivingDeathEvent event){
        Encounter fight=current;if(fight==null||!fight.running)return;
        if(event.getEntity()==fight.player){fight.lethalSeen=true;fight.lethalCancelled=event.isCanceled();
            fight.emit("player_lethal_event",Map.of("cancelledByMod",event.isCanceled(),"source",event.getSource().getMsgId()));}
        else if(fight.bosses.contains(event.getEntity())){
            if(!event.isCanceled())fight.deadBosses.add(event.getEntity().getUUID());
            fight.emit("boss_death_event",Map.of("entity",id(event.getEntity()),"cancelled",event.isCanceled()));
        }
    }
    private static void heal(LivingHealEvent event){
        Encounter fight=current;if(fight==null||!fight.running)return;
        if(event.getEntity()==fight.player||fight.bosses.contains(event.getEntity()))
            fight.emit("native_heal",Map.of("entity",id(event.getEntity()),"amount",event.getAmount(),"cancelled",event.isCanceled()));
    }
    private static void finish(String outcome,String reason){
        Encounter fight=current;if(fight==null)return;
        Map<String,Object> summary;
        try {
            summary=fight.snapshot("finished");
        } catch(RuntimeException failure) {
            fight.evidence.failed(fight.log,failure);
            summary=new LinkedHashMap<>(Map.of("record","finished","boss",fight.request.boss,"gear",fight.request.gear,"tick",fight.ticks));
        }
        summary.put("outcome",outcome);summary.put("reason",reason);
        summary.put("damageTaken",fight.damageTaken);summary.put("damageDealt",fight.damageDealt);
        summary.put("hitsTaken",fight.hitsTaken);summary.put("hitsDealt",fight.hitsDealt);
        summary.put("phaseObservations",fight.seenStates);
        summary.put("observedBossPhases",fight.seenBossPhases);
        summary.put("observedYetiFlags",fight.seenYetiFlags);
        summary.put("observedSandwormGates",fight.seenSandwormGates);
        summary.put("requiredPhasesObserved",fight.requiredPhasesObserved());
        summary.put("terminalAnimationStartedTick",fight.terminalStartedTick);
        summary.put("terminalObservationTicks",fight.terminalStartedTick<0?0:fight.ticks-fight.terminalStartedTick);
        summary.put("nativeItemSpawns",fight.nativeItemSpawns);
        summary.put("playerSupport",fight.clientMode?"100 initial/max HP; test-only heal to100 below50 HP, logged per occurrence":"10000 initial/max HP only; no post-start health reset");
        summary.put("maxHpMismatchTicks",fight.maxHpMismatchTicks);
        summary.put("cinematicBlackTicks",fight.cinematicBlackTicks);
        summary.put("cinematicEntityTicks",fight.cinematicEntityTicks);
        summary.put("cinematicPlayerLockTicks",fight.cinematicPlayerLockTicks);
        summary.put("damageAudit",RiseFightDamageAudit.end());
        summary.put("deathOrDowningObserved",fight.lethalSeen||fight.player!=null&&fight.player.getHealth()<=0);
        summary.put("scope",fight.clientMode?"Real Minecraft client connection with automated client controls; continuous native server AI. No human-play or all-move coverage claim.":"Automated input controller and simulated connection; continuous native server AI, not human play. No guaranteed wins or all-move coverage.");
        if(fight.clientMode&&outcome.startsWith("lost"))awaitingRespawn=fight.player;
        fight.emit("finished",summary);
        if(fight.evidence.error()!=null){
            QUEUE.clear();
            summary.put("outcome","evidence_error");
            summary.put("reason",fight.evidence.error());
        }
        // Detach before entity removal so cleanup cannot emit more combat events.
        current=null;
        fight.cleanup();
        FINISHED.add(summary);
        fight.evidence.writeReport(output.resolve("summary.json"),new GsonBuilder().setPrettyPrinting().create().toJson(FINISHED));
        if(fight.evidence.error()!=null){
            QUEUE.clear();
            summary.put("outcome","evidence_error");
            summary.put("reason",fight.evidence.error());
        }
        System.out.println("BBRISEFIGHT_FINISHED "+JSON.toJson(summary));
        String terminalOutcome=String.valueOf(summary.get("outcome"));
        if(source!=null)source.sendSuccess(()->Component.literal("BBRISEFIGHT_FINISHED "+fight.request.boss+" "+fight.request.gear+" "+terminalOutcome+" ticks="+fight.ticks+" remaining="+QUEUE.size()),true);
    }

    private static final class Encounter {
        final FightEvidence evidence=new FightEvidence();
        boolean spawnStarted;
        final Request request;final ServerLevel level;final Path log;final int cx,cz,floor;
        final List<LivingEntity> bosses=new ArrayList<>();final Set<UUID> existing=new HashSet<>(),deadBosses=new HashSet<>(),spawned=new HashSet<>();
        final List<Long> forced=new ArrayList<>(),chunksToLoad=new ArrayList<>();final List<String> setupNotes=new ArrayList<>();
        final boolean water,dragonFight,clientMode;final AABB arena;
        ServerPlayer player;int buildCursor,chunkCursor,ticks,drawTicks,lastDamageTick,lastSample;boolean running,lethalSeen,lethalCancelled;
        double damageTaken,damageDealt;int hitsTaken,hitsDealt;String lastPhase="";boolean oldRegen,oldSpawning,oldGriefing;
        int maxHpMismatchTicks,cinematicBlackTicks,cinematicEntityTicks,cinematicPlayerLockTicks;
        int terminalStartedTick=-1,yetiCorpseTick=-1,nativeItemSpawns;
        final Set<String> seenStates=new java.util.LinkedHashSet<>();
        final Set<Integer> seenBossPhases=new java.util.LinkedHashSet<>(),seenYetiFlags=new java.util.LinkedHashSet<>();
        final Set<String> seenSandwormGates=new java.util.LinkedHashSet<>();
        BlockPos miningBlock;float miningProgress;
        Vec3 navigationPrevious,escapeWaypoint;
        int pinnedWaterTicks,escapeTicks;
        final ArrayDeque<Vec3> escapeRoute=new ArrayDeque<>();
        boolean arenaExtrasDone;
        Encounter(Request request,int number)throws Exception{
            this.request=request;clientMode=request.playerName!=null;water=request.boss.equals("block_factorys_bosses:kraken");dragonFight=request.boss.equals("minecraft:ender_dragon");
            level=dragonFight?source.getServer().getLevel(Level.END):source.getServer().overworld();
            if(level==null)throw new IllegalStateException("Required dimension unavailable");
            cx=dragonFight?0:2304;cz=dragonFight?0:2304;floor=dragonFight?64:-60;
            arena=new AABB(cx-96,floor-20,cz-96,cx+96,floor+160,cz+96);
            log=output.resolve(String.format("%02d-%s-%s.jsonl",number,request.boss.replace(':','_'),request.gear));
            for(Entity entity:level.getAllEntities())if(arena.contains(entity.position()))existing.add(entity.getUUID());
            int radius=dragonFight?8:4;
            for(int x=(cx>>4)-radius;x<=(cx>>4)+radius;x++)for(int z=(cz>>4)-radius;z<=(cz>>4)+radius;z++){
                long key=net.minecraft.world.level.ChunkPos.asLong(x,z);
                chunksToLoad.add(key);
            }
            var rules=level.getGameRules();oldRegen=rules.getBoolean(GameRules.RULE_NATURAL_REGENERATION);oldSpawning=rules.getBoolean(GameRules.RULE_DOMOBSPAWNING);oldGriefing=rules.getBoolean(GameRules.RULE_MOBGRIEFING);
            rules.getRule(GameRules.RULE_NATURAL_REGENERATION).set(true,source.getServer());
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false,source.getServer());
            rules.getRule(GameRules.RULE_MOBGRIEFING).set(true,source.getServer());
            setupNotes.add("Hard; natural food regeneration enabled; incidental natural mob spawning off; mob griefing on. Non-End arena stone over bedrock at the flat world's ground level (-60), so leaving its edge adds no artificial elevated fall.");
            setupNotes.add(clientMode?"Real client connection; this server harness does not set movement, aim, item-use or attack inputs. An external client controller supplies them.":"Simulated connection: server inventory, player ticks, movement inputs, collision, hunger, cooldowns, projectile travel, armor durability and lethal outcomes are native. Network latency and human choices are not represented.");
            setupNotes.add(clientMode?"Controlled phase-validation encounter: 100 initial avatar HP with test-only healing below50 HP to100, logged. Incoming armor/damage remain native; no boss values change after activation.":"Controlled phase-validation encounter: 10000 initial avatar HP. Outcomes are not claims of a 20HP survival win. No boss values are changed after activation.");
            if(clientMode)setupNotes.add("Real-client fights retain the requested overall tick limit; no early no-HP-damage cutoff, because shield counters, native summons, crystals and other protected-phase progress need not damage a managed boss.");
            emit("preparing",Map.of());
        }
        boolean finishIfPlayerGone() {
            boolean present=!clientMode || source.getServer().getPlayerList().getPlayer(player.getUUID())==player && !player.isRemoved();
            String outcome=FightLifecycle.playerOutcome(lethalSeen,lethalCancelled,present,player.getHealth()>0);
            if(outcome==null)return false;
            finish(outcome, outcome.equals("disconnected")?"Client left the encounter":"Native lethal outcome observed");
            return true;
        }
        void beforeTick()throws Exception{
            if(!running){if(build())spawn();return;}
            ticks++;
            if(finishIfPlayerGone())return;
            if(terminalStartedTick>=0&&!clientMode) {
                player.stopUsingItem();player.zza=player.xxa=0;player.setJumping(false);
                tickSimulatedPlayer();
                return;
            }
            if(clientMode){
                if(player.getHealth()<50&&player.isAlive()) {
                    float before=player.getHealth();player.setHealth(100);
                    emit("test_support_heal",Map.of("before",before,"after",player.getHealth(),"reason","Keep real client alive for native phase observation; incoming mitigation unchanged"));
                }
                return;
            }
            control();
            // Real clients advance this through their connection tick. Fake connections do not.
            // doTick calls Player.tick once, including food/effects/item use/attack cooldowns.
            tickSimulatedPlayer();
        }
        void tickSimulatedPlayer() {
            player.doTick();
            // The fake connection has no ServerboundMovePlayerPacket. Mirror
            // its native chunk-tracker update so simulation follows the avatar
            // when normal knockback or movement takes it outside setup chunks.
            level.getChunkSource().move(player);
        }
        boolean build(){
            if(chunkCursor<chunksToLoad.size()){
                long key=chunksToLoad.get(chunkCursor++);var pos=new net.minecraft.world.level.ChunkPos(key);
                if(!level.getForcedChunks().contains(key)){level.setChunkForced(pos.x,pos.z,true);forced.add(key);}
                level.getChunk(pos.x,pos.z);return false;
            }
            if(dragonFight)return true; // Actual End terrain, towers and fight manager are used.
            final int side=96,height=80,total=side*side*height;
            for(int n=0;n<8192&&buildCursor<total;n++,buildCursor++){
                int x=buildCursor%side-side/2,z=(buildCursor/side)%side-side/2,y=buildCursor/(side*side);
                BlockPos pos=new BlockPos(cx+x,floor-1+y,cz+z);
                var state=y==0?Blocks.BEDROCK.defaultBlockState():y==1?Blocks.STONE.defaultBlockState():
                    water&&y<=10&&Math.abs(x)<40&&Math.abs(z)<40?Blocks.WATER.defaultBlockState():Blocks.AIR.defaultBlockState();
                if(level.getBlockState(pos)!=state)level.setBlock(pos,state,2);
            }
            return buildCursor>=total;
        }
        void spawn()throws Exception{
            // The arena chunks have finished loading. Old helper-tagged bosses can
            // now be distinguished from ordinary entities placed in the test world.
            FightLifecycle.discardTagged(level, "bbfight_entity");
            for(Entity entity:level.getAllEntities())if(arena.contains(entity.position()))existing.add(entity.getUUID());
            spawnStarted=true;
            if(!arenaExtrasDone) {
                arenaExtrasDone=true;
                RiseFightSetup.extraArena(level,new BlockPos(cx,floor+1,cz),request.boss);
            }
            player=clientMode?source.getServer().getPlayerList().getPlayerByName(request.playerName):new FightPlayer(level,new GameProfile(UUID.randomUUID(),"BBRiseBot"));
            if(player==null){finish("disconnected","Client left during encounter setup");return;}
            if(!player.isAlive()){finish("lost","Player died during encounter setup");return;}
            if(!clientMode)set(player.connection.getConnection(),"channel",new io.netty.channel.embedded.EmbeddedChannel());
            player.getInventory().clearContent();
            player.setGameMode(GameType.SURVIVAL);player.getAbilities().invulnerable=false;player.getAbilities().flying=false;player.getAbilities().mayfly=false;
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(clientMode?100:10000);player.setHealth(clientMode?100:10000);player.setAbsorptionAmount(0);
            player.getFoodData().setFoodLevel(20);player.getFoodData().setSaturation(5);set(player,"spawnInvulnerableTime",0);
            if(clientMode)player.teleportTo(level,cx,water?floor+9:floor+1,cz-14,0,0);
            else player.moveTo(cx,water?floor+9:floor+1,cz-14,0,0);
            player.removeAllEffects();
            player.setNoGravity(false);player.setOnGround(!water);
            equip();if(!clientMode)level.addNewPlayer(player);
            setupNotes.add("Initial setup clears prior effects, including login/dimension-transition immunity; combat represents an established survival session. No effect is cleared after combat begins.");
            if(dragonFight){
                for(EnderDragon old:level.getEntitiesOfClass(EnderDragon.class,arena))old.discard();
                var crystals=level.getEntitiesOfClass(EndCrystal.class,arena);
                if(initialCrystals==null)initialCrystals=crystals.stream().map(c->new CrystalSetup(c.position(),c.showsBottom(),c.isInvulnerable())).toList();
                else {
                    for(EndCrystal crystal:crystals)crystal.discard();
                    for(CrystalSetup saved:initialCrystals){EndCrystal crystal=new EndCrystal(level,saved.position.x,saved.position.y,saved.position.z);crystal.setShowBottom(saved.showBottom);crystal.setInvulnerable(saved.invulnerable);level.addFreshEntity(crystal);}
                }
                setupNotes.add("Any preexisting End dragon is removed during setup to prevent duplicates; "+initialCrystals.size()+" original tower crystals are restored before each gear trial.");
                if(initialCrystals.isEmpty())setupNotes.add("LIMITATION: no original End crystals were present; this run cannot validate crystal removal/healing mechanics.");
            }
            int count=request.boss.equals("twilightforest:knight_phantom")?6:1;
            for(int i=0;i<count;i++){
                Entity created=BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(request.boss)).create(level);
                if(!(created instanceof LivingEntity boss))throw new IllegalStateException("Unknown/nonliving boss");
                boss.moveTo(cx+(i%3-1)*4,water?floor+6:dragonFight?floor+28:floor+1,cz+12+(i/3)*4,180,0);
                if(boss instanceof Mob mob){mob.finalizeSpawn(level,level.getCurrentDifficultyAt(boss.blockPosition()),MobSpawnType.STRUCTURE,null);mob.setPersistenceRequired();mob.setNoAi(false);}
                boss.setInvulnerable(false);boss.addTag("bbfight_entity");
                if(request.boss.equals("twilightforest:knight_phantom"))call(boss,"setNumber",new Class[]{int.class},i);
                if(request.boss.startsWith("twilightforest:"))call(boss,"setRestrictionPoint",new Class[]{GlobalPos.class},GlobalPos.of(level.dimension(),new BlockPos(cx,floor+1,cz)));
                if(request.boss.equals("twilightforest:ur_ghast"))boss.setPos(boss.getX(),floor+14,boss.getZ());
                if(request.boss.equals("bosses_of_mass_destruction:lich"))boss.setPos(boss.getX(),floor+9,boss.getZ());
                if(request.boss.startsWith("bosses_of_mass_destruction:"))set(boss,"idlePosition",boss.position());
                if(!level.addFreshEntity(boss))throw new IllegalStateException("Boss spawn rejected");
                bosses.add(boss);
            }
            activate();
            for(LivingEntity boss:bosses)if(boss instanceof Mob mob)mob.setTarget(player); // Initial encounter acquisition only; later target choices remain native.
            setupNotes.add("Initial boss spawn/home/target supplied once. All later shields, phase thresholds, attack selection, cooldowns and boss health changes remain native.");
            setupNotes.add("TEST SUPPORT: avatar starts with extra HP to remain present through native phases. Normal armor, incoming damage, knockback, cooldowns and item durability apply. No boss health/phase/cooldown writes after activation. Real-client healing support is logged; simulated player receives no post-start healing/reset. This is phase validation, not a 20HP survival win.");
            running=true;
            RiseFightDamageAudit.begin(player,log.resolveSibling(log.getFileName().toString().replace(".jsonl","-damage-audit")),evidence);
            emit("started",Map.of("loadout",gearItems()));
            var baseline=phases();
            lastPhase=JSON.toJson(baseline);
            emit("setup_phase_baseline",Map.of("states",baseline));
        }
        void equip()throws Exception{
            boolean netherite=request.gear.equals("netherite_p4");
            Item[] items=netherite?new Item[]{Items.NETHERITE_HELMET,Items.NETHERITE_CHESTPLATE,Items.NETHERITE_LEGGINGS,Items.NETHERITE_BOOTS}:new Item[]{Items.DIAMOND_HELMET,Items.DIAMOND_CHESTPLATE,Items.DIAMOND_LEGGINGS,Items.DIAMOND_BOOTS};
            EquipmentSlot[] slots={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
            for(int i=0;i<4;i++){ItemStack stack=new ItemStack(items[i]);if(netherite)stack.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.PROTECTION),4);stack.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.UNBREAKING),3);player.setItemSlot(slots[i],stack);}
            ItemStack sword=new ItemStack(netherite?Items.NETHERITE_SWORD:Items.DIAMOND_SWORD);
            sword.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS),5);
            sword.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.UNBREAKING),3);
            player.getInventory().setItem(0,sword);
            ItemStack bow=new ItemStack(Items.BOW);if(netherite)bow.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.POWER),5);
            bow.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.INFINITY),1);
            bow.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.UNBREAKING),3);
            player.getInventory().setItem(1,bow);player.getInventory().setItem(2,new ItemStack(Items.COOKED_BEEF,64));
            for(int i=9;i<13;i++)player.getInventory().setItem(i,new ItemStack(Items.ARROW,64));
            player.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.SHIELD));player.getInventory().selected=0;
            call(player,"detectEquipmentUpdates",new Class[0]);
        }
        void activate()throws Exception{
            LivingEntity boss=bosses.getFirst();
            if(request.boss.startsWith("block_factorys_bosses:")) {
                RiseFightSetup.activate(level,boss,player,setupNotes);
                return;
            }
            switch(request.boss){
                case "minecraft:wither" -> {((WitherBoss)boss).makeInvulnerable();setupNotes.add("Wither begins with native spawn charge; avatar must survive/dodge the spawn explosion.");}
                case "minecraft:ender_dragon" -> {
                    EndDragonFight fight=level.getDragonFight();if(fight==null)throw new IllegalStateException("The End has no native fight manager");
                    set(fight,"dragonUUID",boss.getUUID());set(fight,"dragonKilled",false);set(fight,"needsStateScanning",false);
                    try{call(fight,"setHasDragonEverSpawned",new Class[]{boolean.class},true);}catch(NoSuchMethodException vanilla){}
                    ((EnderDragon)boss).setDragonFight(fight);
                    setupNotes.add("Uses real End level/fight manager and generated towers/crystals. The completed initial-spawn flag is supplied once; controller prioritizes existing crystals.");
                }
                case "cataclysm:the_harbinger" -> interact(boss,"minecraft:nether_star");
                case "cataclysm:ancient_remnant" -> interact(boss,"cataclysm:necklace_of_the_desert");
                case "cataclysm:scylla" -> interact(boss,null);
                case "cataclysm:netherite_monstrosity" -> {call(boss,"setIsAwaken",new Class[]{boolean.class},true);setupNotes.add("Monstrosity awake flag supplied once; native awakening/attack states are not skipped.");}
                case "bosses_of_mass_destruction:gauntlet" -> {
                    Object handler=field(boss,"nbtHandler");net.minecraft.nbt.CompoundTag tag=new net.minecraft.nbt.CompoundTag();tag.putBoolean("isAggroed",true);
                    call(handler,"fromTag",new Class[]{net.minecraft.nbt.CompoundTag.class},tag);
                    setupNotes.add("Gauntlet native saved awake state installed once because the arena lacks its original summoning structure.");
                }
                default -> {}
            }
        }
        void interact(LivingEntity boss,String itemId)throws Exception{
            ItemStack saved=player.getMainHandItem();
            player.setItemInHand(InteractionHand.MAIN_HAND,itemId==null?ItemStack.EMPTY:new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(itemId))));
            Object result=call(boss,"mobInteract",new Class[]{net.minecraft.world.entity.player.Player.class,InteractionHand.class},player,InteractionHand.MAIN_HAND);
            player.setItemInHand(InteractionHand.MAIN_HAND,saved);
            setupNotes.add("Native activation interaction: "+(itemId==null?"empty hand":itemId)+" result="+result+"; setup distance bypasses client targeting only.");
        }
        void control(){
            Entity target=chooseTarget();
            if(water&&recoverWaterRoute(target))return;
            player.setShiftKeyDown(false);
            if(target==null){player.zza=player.xxa=0;player.setJumping(water&&player.isInWater());return;}
            Vec3 eye=player.getEyePosition(),aim=target.getBoundingBox().getCenter();
            double horizontal=Math.sqrt(Math.pow(aim.x-eye.x,2)+Math.pow(aim.z-eye.z,2));
            double reach=target.getBoundingBox().distanceToSqr(eye);
            boolean ranged=reach>9||target instanceof EndCrystal;
            if(ranged)aim=aim.add(target.getDeltaMovement().scale(Math.min(12,horizontal/2))).add(0,horizontal*.10,0);
            face(aim);
            if(waitingForSandwormGate()||waitingForYetiTransition()) {
                player.stopUsingItem();player.zza=player.xxa=0;
                if(ticks%20==0)emit("waiting_for_native_hp_gate",Map.of("bossHP",bosses.getFirst().getHealth()));
                return;
            }
            // Native travel consumes these ordinary movement inputs. No teleports or velocity resets.
            player.zza=horizontal>3?.9f:horizontal<1?-.3f:.12f;
            player.xxa=((ticks/60)%2==0?.18f:-.18f);player.setSprinting(horizontal>8&&!player.isUsingItem());
            if(water&&ranged&&!bosses.contains(target)&&visibleAim(target)) {
                // Ordinary ranged positioning: preserve a firing lane from the
                // ship instead of deliberately chasing a submerged root.
                player.zza=horizontal>18?.45f:horizontal<10?-.3f:0;
                player.xxa=((ticks/60)%2==0?.1f:-.1f);player.setSprinting(false);
            }
            // Normal hold-jump swimming keeps the avatar at the surface, where
            // the exposed Kraken body can be reached without chasing its feet.
            player.setJumping(player.horizontalCollision&&player.onGround()||water&&player.isInWater());
            if(player.isPassenger()){player.zza=player.xxa=0;}
            if(player.isUsingItem()){
                if(player.getUseItem().is(Items.BOW)){
                    drawTicks++;if(drawTicks>=24){player.releaseUsingItem();emit("bow_release",Map.of("target",id(target),"drawTicks",drawTicks));drawTicks=0;}
                }else if(player.getUseItem().is(Items.SHIELD)&&ticks%36==0)player.stopUsingItem();
                return;
            }
            if(player.getFoodData().getFoodLevel()<=16&&!player.getInventory().getItem(2).isEmpty()){
                select(2);player.getMainHandItem().use(level,player,InteractionHand.MAIN_HAND);emit("food_use",Map.of("food",player.getFoodData().getFoodLevel()));return;
            }
            if(controlBlockMechanic())return;
            Entity reflect=level.getEntities(player,player.getBoundingBox().inflate(3),e->e instanceof Projectile p&&p.getOwner()!=player&&e.isPickable()&&e.getBoundingBox().distanceToSqr(player.getEyePosition())<=9&&player.hasLineOfSight(e)).stream().min(java.util.Comparator.comparingDouble(e->e.distanceToSqr(player))).orElse(null);
            if(reflect!=null&&player.getAttackStrengthScale(.5f)>.9f){face(reflect.getBoundingBox().getCenter());if(select(0))return;player.attack(reflect);player.swing(InteractionHand.MAIN_HAND);emit("projectile_counter_attempt",Map.of("projectile",id(reflect)));return;}
            // Shield only part of each cycle: blocking can prevent attacking and should not become permanent immunity.
            if(ticks%60>=40&&horizontal<12&&!player.getOffhandItem().isEmpty()&&!player.getCooldowns().isOnCooldown(Items.SHIELD)){
                player.getOffhandItem().use(level,player,InteractionHand.OFF_HAND);emit("shield_raise",Map.of());return;
            }
            if(!ranged&&player.hasLineOfSight(target)){
                if(select(0))return;float strength=player.getAttackStrengthScale(.5f);if(strength>=.98f){player.attack(target);player.swing(InteractionHand.MAIN_HAND);emit("melee_input",Map.of("target",id(target),"cooldownBefore",strength));}
            }else if(player.hasLineOfSight(target)&&!player.getInventory().getItem(1).isEmpty()){
                select(1);player.getMainHandItem().use(level,player,InteractionHand.MAIN_HAND);drawTicks=0;
            }
        }
        boolean recoverWaterRoute(Entity target) {
            Vec3 now=player.position();
            boolean pinned=navigationPrevious!=null&&now.distanceToSqr(navigationPrevious)<.0009
                &&player.isInWater()&&(player.horizontalCollision||player.verticalCollision)
                &&(target==null||!visibleAim(target)||bosses.contains(target)&&target.getBoundingBox().distanceToSqr(player.getEyePosition())>9);
            navigationPrevious=now;
            if(escapeTicks==0) {
                pinnedWaterTicks=pinned?pinnedWaterTicks+1:0;
                if(pinnedWaterTicks<25)return false;
                double side=now.x>=cx?1:-1;
                escapeRoute.clear();escapeRoute.add(new Vec3(cx+side*24,now.y,now.z));
                if(target!=null&&(target.getX()>=cx?1:-1)!=side) {
                    double end=now.z>=cz?cz+44:cz-54;
                    escapeRoute.add(new Vec3(cx+side*24,now.y,end));
                    escapeRoute.add(new Vec3(cx-side*24,now.y,end));
                }
                escapeWaypoint=escapeRoute.removeFirst();
                escapeTicks=1200;pinnedWaterTicks=0;
                emit("navigation_escape_started",Map.of("waypoint",List.of(escapeWaypoint.x,escapeWaypoint.y,escapeWaypoint.z),
                    "remainingWaypoints",escapeRoute.size(),"policy","Ordinary swim/walk/turn/jump inputs; bounded1200ticks with100tick progress logs; no teleport, velocity, health or boss-state writes"));
            }
            boolean headClear=!player.isEyeInFluid(net.minecraft.tags.FluidTags.WATER);
            boolean targetReachable=target!=null&&visibleAim(target)&&headClear
                &&(!bosses.contains(target)||target.getBoundingBox().distanceToSqr(player.getEyePosition())<=9);
            if(targetReachable) {
                escapeTicks=0;escapeRoute.clear();player.setShiftKeyDown(false);
                emit("navigation_escape_completed",Map.of("reason","Native target reachable"));return false;
            }
            if(escapeWaypoint.subtract(now).multiply(1,0,1).lengthSqr()<6.25) {
                if(escapeRoute.isEmpty()) {
                    escapeTicks=0;player.setShiftKeyDown(false);
                    emit("navigation_escape_completed",Map.of("reason","Reached hull-side route endpoint"));return false;
                }
                escapeWaypoint=escapeRoute.removeFirst();
                emit("navigation_waypoint_advanced",Map.of("waypoint",List.of(escapeWaypoint.x,escapeWaypoint.y,escapeWaypoint.z)));
            }
            player.stopUsingItem();drawTicks=0;
            Vec3 desired=escapeWaypoint.subtract(now).multiply(1,0,1).normalize();
            Vec3 direction=desired;double best=-Double.MAX_VALUE;boolean clear=false;
            // Read nearby collision geometry to choose an ordinary swimming
            // direction around the hull; every displacement remains native.
            for(int degrees:new int[]{0,45,-45,90,-90,135,-135,180}) {
                Vec3 candidate=desired.yRot((float)Math.toRadians(degrees));
                if(!level.noCollision(player,player.getBoundingBox().deflate(.01).move(candidate.scale(.7))))continue;
                double nearerEnd=now.z>=cz?candidate.z:-candidate.z;
                double score=candidate.dot(desired)+nearerEnd*.03;
                if(score>best){best=score;direction=candidate;clear=true;}
            }
            face(player.getEyePosition().add(direction.scale(6)));
            player.zza=1;player.xxa=0;player.setSprinting(false);
            // If the local hull encloses every horizontal route, use normal
            // descend input briefly until a horizontal swimming lane opens.
            player.setShiftKeyDown(player.isInWater()&&!clear);
            player.setJumping(player.isInWater()?clear:player.horizontalCollision&&player.onGround());
            if(escapeTicks%100==0)emit("navigation_escape_progress",Map.of("ticksRemaining",escapeTicks,"clearHorizontalLane",clear));
            if(--escapeTicks==0) {
                escapeRoute.clear();player.setShiftKeyDown(false);
                emit("navigation_escape_window_ended",Map.of("clearHorizontalLane",clear));
            }
            return true;
        }
        boolean select(int slot){if(player.getInventory().selected==slot)return false;player.getInventory().selected=slot;return true;}
        boolean controlBlockMechanic(){
            if(!request.boss.equals("bosses_of_mass_destruction:obsidilith"))return false;
            List<BlockPos> pillars=new ArrayList<>();
            try{Object value=field(bosses.getFirst(),"activePillars");if(value instanceof List<?> list)for(Object entry:list)if(entry instanceof BlockPos pos&&!level.getBlockState(pos).isAir())pillars.add(pos);}catch(Exception error){throw new IllegalStateException("Cannot observe native Obsidilith pillars",error);}
            BlockPos target=pillars.stream().min(java.util.Comparator.comparingDouble(p->p.distToCenterSqr(player.position()))).orElse(null);
            if(target==null){abortMining();return false;}
            Vec3 aim=target.getCenter();face(aim);double distance=aim.distanceTo(player.getEyePosition());
            player.zza=distance>3.2?.8f:0;player.xxa=distance>4?.18f:0;player.setSprinting(distance>10);player.setJumping(player.horizontalCollision&&player.onGround());
            var hit=level.clip(new ClipContext(player.getEyePosition(),aim,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
            if(distance>player.blockInteractionRange()||hit.getType()!=HitResult.Type.BLOCK||!hit.getBlockPos().equals(target)){abortMining();return true;}
            if(select(0))return true;
            if(!target.equals(miningBlock)){
                abortMining();miningBlock=target;miningProgress=0;
                player.gameMode.handleBlockBreakAction(target,ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,hit.getDirection(),level.getMaxBuildHeight(),ticks);
                emit("block_break_start",Map.of("block",BuiltInRegistries.BLOCK.getKey(level.getBlockState(target).getBlock()).toString(),"position",List.of(target.getX(),target.getY(),target.getZ())));
            }
            player.swing(InteractionHand.MAIN_HAND);
            miningProgress+=level.getBlockState(target).getDestroyProgress(player,level,target);
            if(miningProgress>=1||level.getBlockState(target).isAir()){
                player.gameMode.handleBlockBreakAction(target,ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK,hit.getDirection(),level.getMaxBuildHeight(),ticks);
                emit("block_break_stop",Map.of("position",List.of(target.getX(),target.getY(),target.getZ()),"progress",miningProgress,"removed",level.getBlockState(target).isAir()));miningBlock=null;miningProgress=0;
            }
            return true;
        }
        void abortMining(){if(miningBlock!=null){player.gameMode.handleBlockBreakAction(miningBlock,ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK,Direction.UP,level.getMaxBuildHeight(),ticks);miningBlock=null;miningProgress=0;}}
        void face(Vec3 point){Vec3 d=point.subtract(player.getEyePosition());float yaw=(float)Math.toDegrees(Math.atan2(-d.x,d.z));float pitch=(float)-Math.toDegrees(Math.atan2(d.y,Math.sqrt(d.x*d.x+d.z*d.z)));player.setYRot(yaw);player.setXRot(pitch);player.yHeadRot=yaw;player.yBodyRot=yaw;}
        Entity chooseTarget(){
            if(request.boss.equals("block_factorys_bosses:underworld_knight")) {
                Entity mark=level.getEntities(player,arena,e->id(e).equals("block_factorys_bosses:knight_mark")&&e.isAlive()).stream()
                    .min(java.util.Comparator.comparingDouble(e->e.getBoundingBox().distanceToSqr(player.getEyePosition()))).orElse(null);
                if(mark!=null)return mark;
            }
            if(request.boss.equals("block_factorys_bosses:kraken")) {
                LivingEntity kraken=bosses.getFirst();
                try {
                    int phase=((Number)call(kraken,"getBossPhase",new Class[0])).intValue();
                    if(phase==0) {
                        List<Entity> tentacleTargets=new ArrayList<>();
                        Set<UUID> encounterTentacles=new HashSet<>();
                        // RUNAWAY tentacles spawned under swimmers do not belong
                        // to the native eight-tentacle gate. Target only the
                        // encounter list, without changing that list or its AI.
                        for(Object entry:(List<?>)call(kraken,"getLoadedTentacles",new Class[0])) {
                            if(!(entry instanceof LivingEntity tentacle)||!tentacle.isAlive()||tentacle.isDeadOrDying())continue;
                            encounterTentacles.add(tentacle.getUUID());
                            if(tentacle.getParts()!=null)for(Entity part:tentacle.getParts())if(part.isPickable())tentacleTargets.add(part);
                            if(tentacle.isPickable())tentacleTargets.add(tentacle);
                        }
                        // Native CannonEntity.hurt forwards normal attacks to
                        // its live tentacle passenger. Empty cannons are scenery.
                        for(Entity cannon:level.getEntities(player,arena,e->id(e).equals("block_factorys_bosses:kraken_cannon")&&e.isPickable())) {
                            LivingEntity rider=cannon.getControllingPassenger();
                            if(rider!=null&&encounterTentacles.contains(rider.getUUID()))tentacleTargets.add(cannon);
                        }
                        return tentacleTargets.stream().min(java.util.Comparator
                            .comparingInt((Entity e)->visibleAim(e)?0:1)
                            .thenComparingDouble(e->e.getBoundingBox().distanceToSqr(player.getEyePosition()))).orElse(null);
                    }
                    if(phase>=2&&kraken.isAlive()&&!kraken.isRemoved()&&kraken.isPickable())return kraken;
                }catch(Exception error){throw new IllegalStateException("Cannot observe Kraken tentacle phase",error);}
            }
            if(dragonFight){var crystals=level.getEntitiesOfClass(EndCrystal.class,arena,e->e.isAlive());if(!crystals.isEmpty())return crystals.stream().min(java.util.Comparator.comparingDouble(e->e.distanceToSqr(player))).orElseThrow();}
            if(request.boss.equals("twilightforest:hydra"))try{
                List<Entity> openHeads=new ArrayList<>(),aliveHeads=new ArrayList<>();
                for(Object head:(Object[])field(bosses.getFirst(),"hc"))if(!(boolean)call(head,"isDead",new Class[0])){
                    Entity entity=(Entity)field(head,"headEntity");aliveHeads.add(entity);
                    if(((Number)call(head,"getCurrentMouthOpen",new Class[0])).doubleValue()>.5)openHeads.add(entity);
                }
                List<Entity> targets=openHeads.isEmpty()?aliveHeads:openHeads;
                if(!targets.isEmpty())return targets.stream().min(java.util.Comparator.comparingDouble(e->e.distanceToSqr(player))).orElseThrow();
            }catch(Exception error){throw new IllegalStateException("Cannot observe native Hydra weak points",error);}
            List<Entity> targets=new ArrayList<>();
            for(LivingEntity boss:bosses)if(boss.isAlive()&&!boss.isRemoved()){
                if(boss.isMultipartEntity()&&boss.getParts()!=null){
                    if(boss.isPickable())targets.add(boss);
                    for(Entity part:boss.getParts())if(part.isPickable()&&!part.getClass().getSimpleName().equals("SnowQueenIceShield"))targets.add(part);
                }
                else if(boss.isPickable())targets.add(boss);
            }
            // Summoned hostile minions remain real participants, and can obstruct or kill the avatar.
            for(Mob mob:level.getEntitiesOfClass(Mob.class,player.getBoundingBox().inflate(8),m->m.isAlive()&&m.getTarget()==player&&!bosses.contains(m)))targets.add(mob);
            return targets.stream().min(java.util.Comparator.comparingDouble(e->e.getBoundingBox().distanceToSqr(player.getEyePosition()))).orElse(null);
        }
        boolean visibleAim(Entity target) {
            return level.clip(new ClipContext(player.getEyePosition(),target.getBoundingBox().getCenter(),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player)).getType()==HitResult.Type.MISS;
        }
        void afterTick(){
            observeCompatibility();
            var state=phases();
            String phase=JSON.toJson(state);if(!phase.equals(lastPhase)){lastPhase=phase;seenStates.add(phase);emit("native_phase_change",Map.of("states",state));}
            if(finishIfPlayerGone())return;
            if(terminalStartedTick<0&&nativeTerminalAnimation()) {
                terminalStartedTick=ticks;player.stopUsingItem();
                emit("native_terminal_animation",Map.of("states",phases(),"policy","Keep native ticking and observing; simulated controller stops attacks; no boss mutation"));
            }
            if(request.boss.equals("block_factorys_bosses:yeti")&&seenYetiFlags.contains(6)) {
                if(yetiCorpseTick<0){yetiCorpseTick=ticks;emit("native_yeti_corpse",Map.of("state",phases()));}
                if(ticks-yetiCorpseTick>=40) {
                    finish("won_native_frozen_corpse","Native DEATH animation completed to frozen-corpse flag6; observed another40 ticks without a cinematic. Native lethal-hurt code owns loot; corpse removal is a separate interaction.");return;
                }
            }
            if(bosses.stream().allMatch(b->b.isRemoved()&&(b.isDeadOrDying()||deadBosses.contains(b.getUUID())))) {finish("won","Native terminal animation, death/loot handling and entity removal completed before cleanup");return;}
            if(terminalStartedTick>=0&&ticks-terminalStartedTick>=1200) {finish("terminal_time_limit","Native terminal sequence did not finish during1200 observed ticks; not counted as a completed fight");return;}
            if(bosses.stream().anyMatch(b->b.isRemoved()&&!b.isDeadOrDying()&&!deadBosses.contains(b.getUUID()))){finish("boss_removed","A boss disappeared without observed native death; not counted as a win");return;}
            if(ticks-lastSample>=20){lastSample=ticks;emit("sample",Map.of());}
            if(ticks>=request.ticks&&terminalStartedTick<0){finish("time_limit","Bounded continuous fight ended without a win/loss; unfinished mechanics are not counted as passed");return;}
            if(!clientMode&&ticks-lastDamageTick>=2400&&ticks>=2400){finish("stalled","120 seconds without accepted damage to player or managed bosses; controller/arena limitations remain visible");}
        }
        boolean nativeTerminalAnimation(){
            LivingEntity boss=bosses.getFirst();
            if(boss.isDeadOrDying()||deadBosses.contains(boss.getUUID()))return true;
            try {
                if(request.boss.endsWith(":sandworm"))return ((Number)call(boss,"getBossPhase",new Class[0])).intValue()==1;
                if(request.boss.endsWith(":kraken"))return ((Number)call(boss,"getBossPhase",new Class[0])).intValue()==3;
                Object state=call(boss,"getState",new Class[0]);String name=(String)call(state,"name",new Class[0]);
                return name.equals("dead")||name.equals("DEATH");
            }catch(Exception error){throw new IllegalStateException("Cannot observe native terminal animation",error);}
        }
        Map<String,Object> phases(){
            Map<String,Object> states=new LinkedHashMap<>();
            for(int i=0;i<bosses.size();i++){
                LivingEntity boss=bosses.get(i);Map<String,Object> values=new LinkedHashMap<>();
                for(String getter:List.of("getBossPhase","getState","getImmuneStacks","isTransformed","isEnraged","isHidden","isHiddenUnderground","getCinematicBlackScreen","isCinematic"))try{
                    Object value=call(boss,getter,new Class[0]);if(value!=null)values.put(getter,value.toString());
                }catch(Exception absent){}
                try { Object controller=call(boss,"getStateController",new Class[0]);Object active=call(controller,"getActiveStateRef",new Class[0]);values.put("activeState",active==null?"":call(active,"getName",new Class[0])); }catch(Exception absent){}
                for(String name:List.of("hpGate75","hpGate50","hpGate25","deadTentacles"))try{values.put(name,field(boss,name));}catch(Exception absent){}
                for(String name:List.of("DATA_IS_ENRAGED","DATA_HAS_USED_ULTIMATE"))try{values.put(name,boss.getEntityData().get((net.minecraft.network.syncher.EntityDataAccessor<?>)field(boss,name)));}catch(Exception absent){}
                if(boss instanceof EnderDragon dragon)values.put("dragonPhase",dragon.getPhaseManager().getCurrentPhase().getPhase().toString());
                states.put(id(boss)+"#"+i,values);
            }return states;
        }
        boolean waitingForSandwormGate(){
            if(!request.boss.equals("block_factorys_bosses:sandworm"))return false;
            LivingEntity boss=bosses.getFirst();double ratio=boss.getHealth()/boss.getMaxHealth();
            try{return ratio<=.75&&(boolean)field(boss,"hpGate75")||ratio<=.5&&(boolean)field(boss,"hpGate50")||ratio<=.25&&(boolean)field(boss,"hpGate25");}
            catch(Exception error){throw new IllegalStateException("Cannot observe Sandworm HP gates",error);}
        }
        boolean waitingForYetiTransition(){
            if(!request.boss.equals("block_factorys_bosses:yeti"))return false;
            LivingEntity boss=bosses.getFirst();
            try {
                int flag=((Number)boss.getEntityData().get((net.minecraft.network.syncher.EntityDataAccessor<?>)field(boss,"DATA_IS_ENRAGED"))).intValue();
                Object state=call(boss,"getState",new Class[0]);String name=(String)call(state,"name",new Class[0]);
                return flag==3||flag==4||name.equals("ICE_BARRAGE")||name.equals("DEATH");
            }catch(Exception error){throw new IllegalStateException("Cannot observe Yeti transition",error);}
        }
        void observeCompatibility(){
            for(LivingEntity boss:bosses) {
                if(Math.abs(boss.getMaxHealth()-EXPECTED_HP.get(request.boss))>.005)maxHpMismatchTicks++;
                try{if(Boolean.TRUE.equals(call(boss,"getCinematicBlackScreen",new Class[0])))cinematicBlackTicks++;}catch(Exception error){throw new IllegalStateException(error);}
                try{seenBossPhases.add(((Number)call(boss,"getBossPhase",new Class[0])).intValue());}catch(Exception error){throw new IllegalStateException(error);}
                if(request.boss.endsWith(":yeti"))try{seenYetiFlags.add(((Number)boss.getEntityData().get((net.minecraft.network.syncher.EntityDataAccessor<?>)field(boss,"DATA_IS_ENRAGED"))).intValue());}catch(Exception error){throw new IllegalStateException(error);}
                if(request.boss.endsWith(":sandworm"))try{
                    for(String gate:List.of("hpGate75","hpGate50","hpGate25"))if(!(boolean)field(boss,gate))seenSandwormGates.add(gate);
                }catch(Exception error){throw new IllegalStateException(error);}
            }
            if(!level.getEntities(player,arena,e->id(e).equals("block_factorys_bosses:cinematic_kraken")).isEmpty())cinematicEntityTicks++;
            var slow=player.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN);
            var resist=player.getEffect(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE);
            if(slow!=null&&slow.getAmplifier()>=4&&resist!=null&&resist.getAmplifier()>=200)cinematicPlayerLockTicks++;
        }
        boolean requiredPhasesObserved(){return switch(request.boss){
            case "block_factorys_bosses:infernal_dragon" -> seenBossPhases.containsAll(List.of(0,2,3,5));
            case "block_factorys_bosses:underworld_knight" -> seenBossPhases.containsAll(List.of(0,2,3));
            case "block_factorys_bosses:yeti" -> seenYetiFlags.containsAll(List.of(2,5,6));
            case "block_factorys_bosses:sandworm" -> seenSandwormGates.containsAll(List.of("hpGate75","hpGate50","hpGate25"));
            case "block_factorys_bosses:kraken" -> seenBossPhases.containsAll(List.of(0,2,3));
            default -> false;
        };}
        List<String> gearItems(){List<String> gear=new ArrayList<>();for(EquipmentSlot slot:EquipmentSlot.values())if(!player.getItemBySlot(slot).isEmpty())gear.add(slot+":"+BuiltInRegistries.ITEM.getKey(player.getItemBySlot(slot).getItem()));return gear;}
        Map<String,Object> snapshot(String kind){
            Map<String,Object> row=new LinkedHashMap<>();row.put("record",kind);row.put("controllerMode",clientMode?"real_client":"simulated_server_player");row.put("playerName",request.playerName==null?"BBRiseBot":request.playerName);row.put("boss",request.boss);row.put("gear",request.gear);row.put("tick",ticks);row.put("gameSeconds",ticks/20d);row.put("timestamp",Instant.now().toString());row.put("running",running);row.put("setup",setupNotes);
            if(player!=null){row.put("playerHP",player.getHealth());row.put("playerMaxHP",player.getMaxHealth());row.put("food",player.getFoodData().getFoodLevel());row.put("saturation",player.getFoodData().getSaturationLevel());row.put("playerPosition",position(player));row.put("armor",player.getAttributeValue(Attributes.ARMOR));row.put("usingItem",player.getUseItem().isEmpty()?"":BuiltInRegistries.ITEM.getKey(player.getUseItem().getItem()).toString());row.put("blocking",player.isBlocking());row.put("gearRemaining",gearItems());row.put("inventory",inventoryState());row.put("playerPhysics",physicsState());}
            List<Map<String,Object>> enemies=new ArrayList<>();for(LivingEntity boss:bosses)enemies.add(Map.of("entity",id(boss),"hp",boss.getHealth(),"maxHP",boss.getMaxHealth(),"position",position(boss),"removed",boss.isRemoved()));row.put("bosses",enemies);return row;
        }
        void emit(String kind,Map<String,?> extra){
            if(evidence.error()!=null)return;
            try {
                Map<String,Object> row=snapshot(kind);
                row.putAll(extra);
                evidence.append(log,JSON.toJson(row));
            } catch(RuntimeException failure) {
                evidence.failed(log,failure);
            }
        }
        List<Map<String,Object>> inventoryState(){List<Map<String,Object>> result=new ArrayList<>();for(int i=0;i<player.getInventory().getContainerSize();i++){ItemStack stack=player.getInventory().getItem(i);if(!stack.isEmpty())result.add(Map.of("slot",i,"item",BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),"count",stack.getCount(),"damage",stack.getDamageValue(),"maxDamage",stack.getMaxDamage()));}return result;}
        Map<String,Object> physicsState(){Map<String,Object> result=new LinkedHashMap<>();Vec3 velocity=player.getDeltaMovement();result.put("velocity",List.of(velocity.x,velocity.y,velocity.z));result.put("onGround",player.onGround());result.put("noGravity",player.isNoGravity());result.put("noPhysics",player.noPhysics);result.put("gravityAttribute",player.getAttributeValue(Attributes.GRAVITY));result.put("horizontalCollision",player.horizontalCollision);result.put("verticalCollision",player.verticalCollision);result.put("passenger",player.isPassenger());result.put("vehicle",id(player.getVehicle()));result.put("pose",player.getPose().toString());result.put("blockBelow",BuiltInRegistries.BLOCK.getKey(level.getBlockState(player.blockPosition().below()).getBlock()).toString());return result;}
        void cleanup(){
            running=false;if(player!=null&&!clientMode)player.discard();
            if(dragonFight&&level.getDragonFight()!=null)try{Object uuid=field(level.getDragonFight(),"dragonUUID");if(bosses.stream().anyMatch(b->b.getUUID().equals(uuid)))set(level.getDragonFight(),"dragonKilled",true);}catch(Exception error){System.err.println("BBRISEFIGHT cleanup dragon manager: "+error);}
            // Native Kraken tentacle removal can create replacement pirates.
            // Cleanup is after the terminal outcome; collect newly spawned
            // cleanup side effects again without touching pre-existing entities.
            for(int pass=0;pass<3;pass++) {
                List<Entity> discard=new ArrayList<>();for(Entity entity:level.getAllEntities())if(!(entity instanceof ServerPlayer)&&spawnStarted&&!existing.contains(entity.getUUID())&&(arena.contains(entity.position())||spawned.contains(entity.getUUID())||entity.getTags().contains("bbfight_entity")))discard.add(entity);
                for(Entity entity:discard)entity.discard();
            }
            for(long key:forced){var pos=new net.minecraft.world.level.ChunkPos(key);level.setChunkForced(pos.x,pos.z,false);}
            level.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(oldRegen,source.getServer());level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(oldSpawning,source.getServer());level.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(oldGriefing,source.getServer());
        }
    }

    /** FakePlayer's immunity/no-op death are replaced with real ServerPlayer behavior. */
    private static final class FightPlayer extends FakePlayer {
        FightPlayer(ServerLevel level,GameProfile profile){super(level,profile);}
        @Override public boolean isInvulnerableTo(DamageSource damage){return (boolean)nativeCall("isInvulnerableTo",boolean.class,new Class[]{DamageSource.class},damage);}
        @Override public void tick(){nativeCall("tick",void.class,new Class[0]);}
        @Override public void die(DamageSource damage){nativeCall("die",void.class,new Class[]{DamageSource.class},damage);}
        @Override public boolean startRiding(Entity mount,boolean force){return (boolean)nativeCall("startRiding",boolean.class,new Class[]{Entity.class,boolean.class},mount,force);}
        private Object nativeCall(String name,Class<?> returns,Class<?>[] arguments,Object... values){
            try{var lookup=MethodHandles.privateLookupIn(FakePlayer.class,MethodHandles.lookup());var method=lookup.findSpecial(ServerPlayer.class,name,MethodType.methodType(returns,arguments),FakePlayer.class);List<Object> inputs=new ArrayList<>();inputs.add(this);inputs.addAll(List.of(values));return method.invokeWithArguments(inputs);}
            catch(Throwable error){throw new IllegalStateException("Cannot execute native ServerPlayer."+name,error);}
        }
    }
    private static String id(Entity entity){return entity==null?"":BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();}
    private static List<Double> position(Entity entity){return List.of(entity.getX(),entity.getY(),entity.getZ());}
    private static Field findField(Object object,String name)throws Exception{for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass())try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field;}catch(NoSuchFieldException ignored){}throw new NoSuchFieldException(name);}
    private static Object field(Object object,String name)throws Exception{return findField(object,name).get(object);}
    private static void set(Object object,String name,Object value)throws Exception{findField(object,name).set(object,value);}
    private static Object call(Object object,String name,Class<?>[] args,Object... values)throws Exception{for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass())try{Method method=type.getDeclaredMethod(name,args);method.setAccessible(true);return method.invoke(object,values);}catch(NoSuchMethodException ignored){}throw new NoSuchMethodException(object.getClass()+"."+name);}
}
