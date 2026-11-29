package survival.balance.tests;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

/** Supplementary staged native spawner test, separate from the continuous fight.
 * Pirates receive ordinary playerAttack damage and native ticks/death events.
 * Their HP, shields, ownership and the spawner's pirate UUID list are never set.
 */
public final class RiseKrakenActivationCases {
    private static final String NS="block_factorys_bosses:";
    private static final BlockPos ORIGIN=new BlockPos(4096,220,4096);
    private static final BlockPos DECK=ORIGIN.above(11);
    private static final AABB AREA=new AABB(4032,200,4032,4160,300,4160);
    private RiseKrakenActivationCases() {}

    public static void run(ServerLevel level) throws Exception {
        var existing=new HashSet<UUID>();
        for(Entity entity:level.getAllEntities())if(AREA.contains(entity.position()))existing.add(entity.getUUID());
        BossBalanceTests.TestPlayer player=null;
        try {
            for(int cx=(ORIGIN.getX()>>4)-4;cx<=(ORIGIN.getX()>>4)+4;cx++)
                for(int cz=(ORIGIN.getZ()>>4)-4;cz<=(ORIGIN.getZ()>>4)+4;cz++)level.getChunk(cx,cz);
            for(BlockPos pos:BlockPos.betweenClosed(ORIGIN.offset(-48,-1,-48),ORIGIN.offset(48,-1,48)))
                level.setBlock(pos,Blocks.STONE.defaultBlockState(),2);
            RiseFightSetup.extraArena(level,ORIGIN,NS+"kraken");
            player=BossBalanceTests.damagePlayer(level);
            player.moveTo(DECK.getX()+.5,DECK.getY()+1,DECK.getZ()+.5,180,0);
            BlockState state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(NS+"kraken_spawner"))
                .defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.NORTH);
            level.setBlock(DECK,state,3);
            Object spawner=level.getBlockEntity(DECK);
            if(spawner==null)throw new IllegalStateException("Native Kraken spawner block entity missing");
            // ServerLevel normally queues the POI update to its tick. This
            // finite staged fixture flushes that setup registration explicitly;
            // the native pirate-death listener still performs all list removal.
            if(level.getPoiManager().getType(DECK).isEmpty())
                level.getPoiManager().add(DECK,PoiTypes.forState(state).orElseThrow());
            result("native_spawner_poi_registered",1,level.getPoiManager().getType(DECK).isPresent()?1:0);
            tickSpawner(spawner,level,state);
            List<UUID> pirates=pirates(spawner);
            result("native_spawner_created_three_pirates",3,pirates.size());
            Set<String> types=new HashSet<>();
            for(UUID uuid:pirates)types.add(id(level.getEntity(uuid)));
            result("native_spawner_has_crossbow_rook_captain",1,types.equals(Set.of(NS+"crossbow_pirate",NS+"pirate_rook",NS+"pirate_captain"))?1:0);
            tickSpawner(spawner,level,state);
            result("native_spawner_blocks_boss_with_pirates_alive",0,krakens(level).size());
            int killed=0;
            for(UUID uuid:pirates) {
                if(!(level.getEntity(uuid) instanceof LivingEntity pirate))throw new IllegalStateException("Native spawned pirate unavailable: "+uuid);
                float maxBefore=pirate.getMaxHealth();int acceptedHits=0;
                for(int strike=0;strike<24&&!pirate.isDeadOrDying();strike++) {
                    player.moveTo(pirate.getX()+1.5,pirate.getY(),pirate.getZ(),90,0);
                    float before=pirate.getHealth();
                    pirate.hurt(level.damageSources().playerAttack(player),10);
                    if(pirate.getHealth()<before)acceptedHits++;
                    // Native hurt cooldown/AI/physics advance; no health resets,
                    // invulnerability bypass, direct die(), kill() or discard().
                    for(int tick=0;tick<21&&!pirate.isRemoved();tick++)pirate.tick();
                }
                result("native_player_hits_accepted_"+id(pirate),1,acceptedHits>0?1:0);
                result("native_pirate_hp_unchanged_"+id(pirate),maxBefore,pirate.getMaxHealth());
                result("native_pirate_death_"+id(pirate),1,pirate.isDeadOrDying()?1:0);
                killed++;
                result("native_death_listener_remaining_"+killed,3-killed,pirates(spawner).size());
                player.moveTo(DECK.getX()+.5,DECK.getY()+1,DECK.getZ()+.5,180,0);
                if(killed<3) {
                    tickSpawner(spawner,level,state);
                    result("no_kraken_until_last_native_death_"+killed,0,krakens(level).size());
                }
            }
            result("all_pirates_dead_before_spawn",0,pirates(spawner).size());
            tickSpawner(spawner,level,state);
            List<Mob> bosses=krakens(level);
            result("native_spawner_created_exactly_one_kraken",1,bosses.size());
            if(bosses.size()!=1)throw new IllegalStateException("Expected one native-spawned Kraken");
            Mob boss=bosses.getFirst();
            result("native_spawner_removed_itself",1,level.getBlockState(DECK).isAir()?1:0);
            result("native_spawn_initial_phase",-1,((Number)call(boss,"getBossPhase")).intValue());
            result("native_spawn_ship_origin",1,DECK.equals(call(boss,"getShipPosition"))?1:0);
            result("native_spawn_ship_facing",1,Direction.NORTH.equals(call(boss,"getShipFacing"))?1:0);
            result("native_spawn_full_balanced_hp",1500,boss.getHealth());
            int blackTicks=0,cameraTicks=0,lockTicks=0;
            for(int tick=0;tick<8;tick++) {
                boss.tick();
                if(Boolean.TRUE.equals(call(boss,"getCinematicBlackScreen")))blackTicks++;
                if(!level.getEntities(boss,AREA,e->id(e).equals(NS+"cinematic_kraken")).isEmpty())cameraTicks++;
                var slow=player.getEffect(MobEffects.MOVEMENT_SLOWDOWN);var resist=player.getEffect(MobEffects.DAMAGE_RESISTANCE);
                if(slow!=null&&resist!=null&&slow.getAmplifier()>=4&&resist.getAmplifier()>=200)lockTicks++;
            }
            result("native_spawn_intro_completes_to_phase_zero",0,((Number)call(boss,"getBossPhase")).intValue());
            result("native_spawn_balanced_max_after_intro",1500,boss.getMaxHealth());
            List<?> tentacles=(List<?>)call(boss,"getLoadedTentacles");
            result("native_spawn_eight_tentacles_after_intro",8,tentacles.size());
            int cannons=0;
            for(int i=0;i<tentacles.size();i++) {
                LivingEntity tentacle=(LivingEntity)tentacles.get(i);
                if("CANNON".equals(call(tentacle,"getTentacleType").toString()))cannons++;
                result("native_spawn_tentacle_max_"+i,125,tentacle.getMaxHealth());
                result("native_spawn_tentacle_full_"+i,125,tentacle.getHealth());
            }
            result("native_ship_supports_two_cannon_tentacles",2,cannons);
            result("native_spawn_no_black_screen_ticks",0,blackTicks);
            result("native_spawn_no_cinematic_entity_ticks",0,cameraTicks);
            result("native_spawn_no_player_lock_ticks",0,lockTicks);
        } finally {
            // Native tentacle removal can summon pirate reinforcements while
            // the owner is being discarded. Sweep those cleanup-only additions.
            for(int pass=0;pass<3;pass++)for(Entity entity:new ArrayList<>(level.getEntities((Entity)null,AREA)))
                if(!existing.contains(entity.getUUID()))entity.discard();
            if(player!=null&&!player.isRemoved())player.discard();
            level.removeBlock(DECK,false);
            level.getPoiManager().remove(DECK);
        }
    }
    private static void tickSpawner(Object spawner,ServerLevel level,BlockState state)throws Exception {
        spawner.getClass().getMethod("tick",ServerLevel.class,BlockPos.class,BlockState.class).invoke(spawner,level,DECK,state);
    }
    @SuppressWarnings("unchecked")
    private static List<UUID> pirates(Object spawner)throws Exception {
        Field field=spawner.getClass().getDeclaredField("pirateList");field.setAccessible(true);
        return List.copyOf((List<UUID>)field.get(spawner));
    }
    private static List<Mob> krakens(ServerLevel level) {
        return level.getEntitiesOfClass(Mob.class,AREA,e->id(e).equals(NS+"kraken"));
    }
    private static String id(Entity entity) {return entity==null?"":BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();}
    private static Object call(Object owner,String name)throws Exception {Method m=owner.getClass().getMethod(name);return m.invoke(owner);}
    private static void result(String name,double expected,double actual) {BossBalanceTests.result("rise_kraken_gate_"+name,NS+"kraken",expected,actual);}
}
