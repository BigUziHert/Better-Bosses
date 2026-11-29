package survival.balance.tests;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/** Native spawnPirates provenance and native melee/crossbow regression probes.
 * The focused attack fixture sets animation timing only to invoke the real
 * Captain hit frame; continuous fights separately verify naturally chosen AI.
 */
public final class RiseKrakenSummonCases {
    private static final String NS="block_factorys_bosses:";
    private static final String OWNER="survival_boss_balance:kraken_reinforcement_owner";
    private static final BlockPos CENTER=new BlockPos(5120,220,5120);
    private static final AABB AREA=new AABB(5072,210,5072,5168,245,5168);
    private static final Set<String> PIRATES=Set.of(NS+"pirate_captain",NS+"pirate_rook",NS+"crossbow_pirate");
    private RiseKrakenSummonCases() {}

    public static void run(ServerLevel level,BossBalanceTests.TestPlayer victim)throws Exception {
        Set<UUID> existing=new HashSet<>();
        for(Entity entity:level.getAllEntities())if(AREA.contains(entity.position()))existing.add(entity.getUUID());
        Mob kraken=null;
        try {
            for(int x=318;x<=322;x++)for(int z=318;z<=322;z++)level.getChunk(x,z);
            for(BlockPos pos:BlockPos.betweenClosed(CENTER.offset(-32,-1,-32),CENTER.offset(32,-1,32)))
                level.setBlock(pos,Blocks.STONE.defaultBlockState(),2);
            victim.moveTo(CENTER.getBottomCenter());
            kraken=(Mob)BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(NS+"kraken")).create(level);
            if(kraken==null)throw new IllegalStateException("Native Kraken unavailable");
            kraken.moveTo(CENTER.getX()+25,CENTER.getY(),CENTER.getZ()+25,0,0);
            kraken.setNoAi(true);kraken.setNoGravity(true);
            call(kraken,"setShipPosition",new Class<?>[]{BlockPos.class,Direction.class},CENTER,Direction.NORTH);
            if(!level.addFreshEntity(kraken))throw new IllegalStateException("Kraken spawn rejected");
            UUID owner=kraken.getUUID();
            call(kraken,"spawnPirates",new Class<?>[]{ServerLevel.class},level);
            List<Mob> pirates=new ArrayList<>(level.getEntitiesOfClass(Mob.class,AREA,e->PIRATES.contains(id(e))&&!existing.contains(e.getUUID())));
            result("native_spawn_created_three",3,pirates.size());
            result("native_spawn_all_three_types",1,new HashSet<>(pirates.stream().map(RiseKrakenSummonCases::id).toList()).equals(PIRATES)?1:0);
            for(Mob pirate:pirates) {
                pirate.setNoAi(true);pirate.setNoGravity(true);
                result(id(pirate)+"_native_exact_owner_marker",1,pirate.getPersistentData().hasUUID(OWNER)&&pirate.getPersistentData().getUUID(OWNER).equals(owner)?1:0);
                result(id(pirate)+"_provenance_resolves_live_kraken",1,ownership("loadedOwner",pirate)==kraken?1:0);
                try {result(id(pirate)+"_native_ai_owner_untouched",1,call(pirate,"getOwnerUUID")==null?1:0);}
                catch(NoSuchMethodException captainHasNoOwner) {result(id(pirate)+"_native_no_owner_interface_preserved",1,1);}
                for(boolean protectedArmor:new boolean[]{false,true})measure(level,victim,pirate,protectedArmor,true,false,"native_spawn");
            }

            // Native pre-gate PiratePoint calls outside Kraken.spawnPirates must
            // remain ordinary pirates despite a nearby Kraken being present.
            Class<?> spawner=Class.forName("net.unusual.block_factorys_bosses.block.entity.KrakenSpawnerBlockEntity");
            Object[] points=(Object[])spawner.getField("PIRATE_POINTS").get(null);
            for(Object point:points) {
                UUID uuid=(UUID)call(point,"trySummon",new Class<?>[]{ServerLevel.class,Vec3.class,Direction.class},level,CENTER.getBottomCenter().add(20,0,0),Direction.NORTH);
                if(uuid==null||!(level.getEntity(uuid) instanceof Mob independent))throw new IllegalStateException("Native pre-gate summon failed");
                independent.setNoAi(true);independent.setNoGravity(true);
                result(id(independent)+"_pre_gate_unmarked",0,Boolean.TRUE.equals(ownership("hasKrakenOrigin",independent))?1:0);
                measure(level,victim,independent,false,false,false,"native_pre_gate_control");
                independent.discard();
            }

            List<Mob> reloaded=new ArrayList<>();
            for(Mob pirate:pirates) {
                CompoundTag tag=new CompoundTag();pirate.save(tag);pirate.discard();
                Mob loaded=(Mob)EntityType.create(tag,level).orElseThrow();loaded.setNoAi(true);loaded.setNoGravity(true);
                if(!level.addFreshEntity(loaded))throw new IllegalStateException("Pirate reload rejected");
                reloaded.add(loaded);
                result(id(loaded)+"_persistent_owner_survives_reload",1,loaded.getPersistentData().hasUUID(OWNER)&&loaded.getPersistentData().getUUID(OWNER).equals(owner)?1:0);
                measure(level,victim,loaded,false,true,false,"saved_and_reloaded");
            }
            kraken.discard();
            for(Mob pirate:reloaded) {
                result(id(pirate)+"_owner_unloaded_control",1,ownership("loadedOwner",pirate)==null?1:0);
                measure(level,victim,pirate,false,true,false,"owner_removed");
                if(id(pirate).endsWith(":pirate_rook")) {
                    call(pirate,"setOwnerUUID",new Class<?>[]{UUID.class},victim.getUUID());
                    measure(level,victim,pirate,false,false,false,"native_player_owner_overrides_provenance");
                    call(pirate,"setOwnerUUID",new Class<?>[]{UUID.class},UUID.randomUUID());
                    measure(level,victim,pirate,false,false,false,"unloaded_explicit_owner_overrides_provenance");
                }
                if(id(pirate).endsWith(":crossbow_pirate"))
                    measure(level,victim,pirate,false,false,true,"reflected_player_arrow_overrides_provenance");
            }
        } finally {
            if(kraken!=null&&!kraken.isRemoved())kraken.discard();
            for(int pass=0;pass<3;pass++)for(Entity entity:new ArrayList<>(level.getEntities((Entity)null,AREA)))
                if(entity!=victim&&!existing.contains(entity.getUUID()))entity.discard();
        }
    }

    private static void measure(ServerLevel level,BossBalanceTests.TestPlayer victim,Mob pirate,boolean protectedArmor,boolean balanced,boolean reflected,String label)throws Exception {
        Method prepare=BossesRiseAttackCases.class.getDeclaredMethod("prepare",BossBalanceTests.TestPlayer.class,boolean.class);prepare.setAccessible(true);prepare.invoke(null,victim,protectedArmor);
        victim.moveTo(CENTER.getX(),CENTER.getY(),CENTER.getZ(),0,0);
        pirate.moveTo(CENTER.getX()+1.2,CENTER.getY(),CENTER.getZ(),90,0);pirate.setTarget(victim);
        long beforeCount=profileCount();double beforeHP=victim.getHealth();
        nativeAttack(level,pirate,victim,reflected);
        double hearts=(beforeHP-victim.getHealth())/2;
        String name=label+"_"+id(pirate)+(protectedArmor?"_netherite_p4":"_diamond");
        if(balanced)result(name+"_native_damage",protectedArmor?BalanceExpectations.netheriteProtected(1.5):1.5,hearts);
        else result(name+"_native_damage_still_lands",1,hearts>0?1:0);
        result(name+"_profile_delta",balanced?1:0,profileCount()-beforeCount);
        System.out.println("BBRISE_NATIVE_SUMMON "+name+" hearts="+hearts+" profileDelta="+(profileCount()-beforeCount));
    }
    @SuppressWarnings("unchecked")
    private static void nativeAttack(ServerLevel level,Mob pirate,BossBalanceTests.TestPlayer victim,boolean reflected)throws Exception {
        String id=id(pirate);
        if(id.endsWith(":pirate_captain")) {
            EntityDataAccessor<Integer> timer=(EntityDataAccessor<Integer>)field(pirate,"ATTACK_ANIMTIME");
            pirate.getEntityData().set(timer,5);pirate.baseTick();
        } else if(id.endsWith(":pirate_rook")) {
            pirate.doHurtTarget(victim);
        } else {
            Set<UUID> before=new HashSet<>();for(AbstractArrow arrow:level.getEntitiesOfClass(AbstractArrow.class,AREA))before.add(arrow.getUUID());
            ItemStack crossbow=new ItemStack(Items.CROSSBOW);
            crossbow.set(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.of(new ItemStack(Items.ARROW)));
            pirate.setItemInHand(InteractionHand.MAIN_HAND,crossbow);
            call(pirate,"performRangedAttack",new Class<?>[]{LivingEntity.class,float.class},victim,1f);
            List<AbstractArrow> arrows=level.getEntitiesOfClass(AbstractArrow.class,AREA,a->!before.contains(a.getUUID())&&a.getOwner()==pirate);
            if(arrows.size()!=1)throw new IllegalStateException("Expected one native crossbow arrow, got "+arrows.size());
            AbstractArrow arrow=arrows.getFirst();
            if(reflected)arrow.setOwner(victim);
            call(arrow,"onHitEntity",new Class<?>[]{EntityHitResult.class},new EntityHitResult(victim));arrow.discard();
        }
    }
    @SuppressWarnings("unchecked")private static long profileCount()throws Exception {
        return ((Map<String,Long>)Class.forName("survival.balance.BossDamageBalance").getMethod("profileCounts").invoke(null)).getOrDefault("rise_kraken.minion",0L);
    }
    private static Object ownership(String method,Entity entity)throws Exception {
        return Class.forName("survival.balance.BossesRiseSummonOwnership").getMethod(method,Entity.class).invoke(null,entity);
    }
    private static Object field(Object owner,String name)throws Exception {
        for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass())try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(owner);}catch(NoSuchFieldException absent){}
        throw new NoSuchFieldException(name);
    }
    private static Object call(Object owner,String name)throws Exception{return call(owner,name,new Class<?>[0]);}
    private static Object call(Object owner,String name,Class<?>[] args,Object...values)throws Exception {
        for(Class<?> type=owner.getClass();type!=null;type=type.getSuperclass())try{Method method=type.getDeclaredMethod(name,args);method.setAccessible(true);return method.invoke(owner,values);}catch(NoSuchMethodException absent){}
        throw new NoSuchMethodException(name);
    }
    private static String id(Entity entity){return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();}
    private static void result(String name,double expected,double actual){BossBalanceTests.result("rise_kraken_summons_"+name,NS+"kraken",expected,actual);}
}
