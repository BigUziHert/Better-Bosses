package survival.balance.tests;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Focused regression for the native DEAD.onEnd callback, separate from a fight.
 * The fixture supplies one ordinary lethal player DamageSource, then advances
 * the native controller and entity ticks. It never calls the final callback,
 * changes death timers, invokes die/kill/discard before assertions, or finishes
 * the corpse with an extra attack. Navigation is disabled for this finite test.
 */
public final class RiseSandwormDeathCases {
    private static final String ID="block_factorys_bosses:sandworm";
    private static final BlockPos ORIGIN=new BlockPos(4608,220,4608);
    private static final AABB AREA=new AABB(4576,210,4576,4640,245,4640);
    private RiseSandwormDeathCases() {}

    public static void run(ServerLevel level) throws Exception {
        Set<UUID> existing=new HashSet<>();
        for(Entity entity:level.getAllEntities())if(AREA.contains(entity.position()))existing.add(entity.getUUID());
        boolean oldLoot=level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
        BossBalanceTests.TestPlayer player=null;
        Mob boss=null;
        try {
            level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(true,level.getServer());
            for(int x=287;x<=289;x++)for(int z=287;z<=289;z++)level.getChunk(x,z);
            for(BlockPos pos:BlockPos.betweenClosed(ORIGIN.offset(-24,-1,-24),ORIGIN.offset(24,-1,24)))
                level.setBlock(pos,Blocks.STONE.defaultBlockState(),2);
            player=BossBalanceTests.damagePlayer(level);
            player.moveTo(ORIGIN.getX(),ORIGIN.getY(),ORIGIN.getZ()-10,0,0);
            boss=(Mob)BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(ID)).create(level);
            if(boss==null)throw new IllegalStateException("Sandworm entity is unavailable");
            boss.moveTo(ORIGIN.getBottomCenter());
            boss.finalizeSpawn(level,level.getCurrentDifficultyAt(ORIGIN),MobSpawnType.STRUCTURE,null);
            boss.setNoAi(true);boss.setNoGravity(true);boss.setPersistenceRequired();boss.setTarget(player);
            call(boss,"setBossPhase",new Class<?>[]{int.class},-1);
            if(!level.addFreshEntity(boss))throw new IllegalStateException("Sandworm spawn rejected");
            Object controller=call(boss,"getStateController");
            for(int i=0;i<12;i++)tick(boss,controller);
            result("native_activation_phase_zero",0,phase(boss));
            result("activation_full_balanced_hp",1200,boss.getHealth());
            result("activation_max_hp",1200,boss.getMaxHealth());
            result("alive_before_lethal",1,boss.isAlive()&&!boss.isRemoved()?1:0);

            contextControls(boss,player);
            result("ordinary_lethal_was_accepted",1,boss.hurt(level.damageSources().playerAttack(player),100000)?1:0);
            result("ordinary_lethal_enters_phase_one",1,phase(boss));
            result("ordinary_lethal_preserves_native_death_sequence",1,!boss.isRemoved()&&!boss.isDeadOrDying()?1:0);
            result("ordinary_lethal_native_point_one_hp",.1,boss.getHealth());
            result("no_early_loot",0,gauntlets(level));

            int dyingTicks=0,deadTicks=0,blackTicks=0;
            boolean guardedHitChecked=false;
            for(int tick=0;tick<650&&!boss.isRemoved();tick++) {
                String active=state(controller);
                if(active.equals("dying")) {
                    dyingTicks++;
                    if(dyingTicks==30) {
                        guardedHitChecked=true;
                        result("ordinary_guard_remains_enabled_during_dying",1,Boolean.TRUE.equals(call(boss,"shouldCancelDeath"))?1:0);
                        result("dying_remains_invulnerable",1,boss.isInvulnerable()?1:0);
                        // Native hurt may report an accepted hit even when its
                        // death guard restores0.1HP. Verify the protected state
                        // and outcome, not that unrelated boolean convention.
                        boss.hurt(level.damageSources().playerAttack(player),100000);
                        result("ordinary_hit_cannot_skip_dying",1,state(controller).equals("dying")?1:0);
                        result("dying_hit_keeps_native_hp",.1,boss.getHealth());
                        result("dying_hit_does_not_remove",0,boss.isRemoved()?1:0);
                        result("dying_hit_does_not_drop_early_loot",0,gauntlets(level));
                        result("context_not_leaked_from_earlier_checks",0,isFinishing(boss)?1:0);
                    }
                }
                if(active.equals("dead"))deadTicks++;
                if(Boolean.TRUE.equals(call(boss,"getCinematicBlackScreen")))blackTicks++;
                tick(boss,controller);
            }
            result("protected_dying_hit_control_executed",1,guardedHitChecked?1:0);
            result("native_dying_animation_ran",1,dyingTicks>=98?1:0);
            result("native_dead_delay_ran_before_callback",1,deadTicks>=300?1:0);
            result("native_terminal_callback_removed_entity",1,boss.isRemoved()?1:0);
            result("native_terminal_callback_has_dead_health",1,boss.isDeadOrDying()?1:0);
            result("native_terminal_dropped_exactly_one_gauntlet",1,gauntlets(level));
            result("terminal_keeps_balanced_max_hp",1200,boss.getMaxHealth());
            result("no_terminal_black_screen",0,blackTicks);
            result("scripted_scope_cleared_after_native_callback",0,isFinishing(boss)?1:0);
            result("unrelated_player_not_in_scripted_scope",0,isFinishing(player)?1:0);
        } finally {
            for(Entity entity:new ArrayList<>(level.getEntities((Entity)null,AREA)))
                if(!existing.contains(entity.getUUID()))entity.discard();
            if(boss!=null&&!boss.isRemoved())boss.discard();
            if(player!=null&&!player.isRemoved())player.discard();
            level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(oldLoot,level.getServer());
        }
    }

    private static void contextControls(Entity boss,Entity unrelated) throws Exception {
        Method during=Class.forName("survival.balance.BossesRiseDeathContext").getMethod("during",Entity.class,Runnable.class);
        result("scope_empty_initially",0,isFinishing(boss)?1:0);
        during.invoke(null,boss,(Runnable)()->{
            try {
                result("scope_matches_own_actor",1,isFinishing(boss)?1:0);
                result("scope_excludes_other_actor",0,isFinishing(unrelated)?1:0);
                Object canFinish=Class.forName("survival.balance.BossesRiseCinematics")
                    .getMethod("canCompleteSandwormDeath",Entity.class).invoke(null,boss);
                result("scripted_scope_does_not_bypass_phase_zero",0,Boolean.TRUE.equals(canFinish)?1:0);
                during.invoke(null,unrelated,(Runnable)()->{
                    try {
                        result("nested_scope_tracks_inner_actor",1,isFinishing(unrelated)?1:0);
                        result("nested_scope_excludes_outer_actor",0,isFinishing(boss)?1:0);
                    }catch(Exception error){throw new RuntimeException(error);}
                });
                result("nested_scope_restores_outer_actor",1,isFinishing(boss)?1:0);
            }catch(Exception error){throw new RuntimeException(error);}
        });
        result("scope_cleared_after_normal_return",0,isFinishing(boss)?1:0);
        boolean propagated=false;
        try {during.invoke(null,boss,(Runnable)()->{throw new IllegalStateException("intentional scoped-fixture failure");});}
        catch(InvocationTargetException expected){propagated=expected.getCause() instanceof IllegalStateException;}
        result("scope_propagates_native_failure",1,propagated?1:0);
        result("scope_cleared_after_exception",0,isFinishing(boss)?1:0);
    }
    private static boolean isFinishing(Entity entity)throws Exception {
        return Boolean.TRUE.equals(Class.forName("survival.balance.BossesRiseDeathContext").getMethod("isFinishing",Entity.class).invoke(null,entity));
    }
    private static int gauntlets(ServerLevel level) {
        return level.getEntitiesOfClass(ItemEntity.class,AREA).stream()
            .filter(item->BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString().equals("block_factorys_bosses:sandworm_gauntlet"))
            .mapToInt(item->item.getItem().getCount()).sum();
    }
    private static int phase(Mob boss)throws Exception{return ((Number)call(boss,"getBossPhase")).intValue();}
    private static String state(Object controller)throws Exception {
        Object active=call(controller,"getActiveStateRef");return active==null?"":call(active,"getName").toString();
    }
    private static void tick(Mob boss,Object controller)throws Exception {
        call(controller,"tick");if(!boss.isRemoved())boss.tick();
    }
    private static Object call(Object owner,String name)throws Exception{return call(owner,name,new Class<?>[0]);}
    private static Object call(Object owner,String name,Class<?>[] types,Object...args)throws Exception {
        return owner.getClass().getMethod(name,types).invoke(owner,args);
    }
    private static void result(String name,double expected,double actual){BossBalanceTests.result("rise_sandworm_terminal_"+name,ID,expected,actual);}
}
