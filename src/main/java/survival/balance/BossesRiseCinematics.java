package survival.balance;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Optional Bosses' Rise 2.1.2 cinematic compatibility. The native state machines
 * still own activation, phase completion, health refills, tentacles and loot.
 * Presentation waits are elided; ordinary attacks and death animations remain.
 * A scoped repair also lets Sandworm complete its native scripted death. */
public final class BossesRiseCinematics {
    private static final String PREFIX = "net.unusual.block_factorys_bosses.";
    private static final Map<String, Field> FIELDS = new ConcurrentHashMap<>();
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();

    private BossesRiseCinematics() {}

    public static boolean isSkippedState(Entity entity, String state) {
        return switch (entity.getClass().getSimpleName()) {
            case "UnderworldKnightEntity" -> state.equals("intro") || state.equals("fake_dead") || state.equals("resurrect");
            case "InfernalDragonEntity" -> state.equals("intro") || state.equals("knocked_down") || state.equals("phase_transition");
            case "YetiEntity" -> state.equals("INTRO") || state.equals("ENRAGED");
            default -> false;
        };
    }

    /** Called instead of transmitting a skipped GeckoLib animation. */
    public static void skipLegacyAnimation(Entity entity, String state) {
        if (!entity.level().isClientSide()) {
            fastForwardLegacyTimer(entity);
            call(entity, "setCinematicBlackScreen", boolean.class, false);
        }
    }

    /** Also repairs a boss saved partway through a cinematic. */
    public static void beforeLegacyTick(Entity entity) {
        if (entity.level().isClientSide()) return;
        Object state = call(entity, "getState");
        if (state == null) return;
        String name = (String)call(state, "name");
        if (isSkippedState(entity, name)) {
            finishLegacyWait(entity, name);
            // Yeti has no onEnd handler: its attack picker eventually replaces
            // the completed state. Return to IDLE now to avoid repeating its
            // intro block edits when no player is currently targeted.
            if (entity.getClass().getSimpleName().equals("YetiEntity")) {
                call(entity, "setState", String.class, "IDLE");
            }
        }
    }

    private static void fastForwardLegacyTimer(Entity entity) {
        Object state = call(entity, "getState");
        int duration = ((Number)call(state, "duration")).intValue();
        setField(entity, "timer", duration + 1);
    }

    private static void finishLegacyWait(Entity entity, String name) {
        fastForwardLegacyTimer(entity);
        call(entity, "setCinematicBlackScreen", boolean.class, false);
        switch (entity.getClass().getSimpleName()) {
            case "UnderworldKnightEntity" -> {
                setData(entity, "DATA_CINEMATIC", false);
                // This gameplay change normally happens halfway through the
                // resurrection animation, before native completion refills HP.
                if (name.equals("resurrect") && !Boolean.TRUE.equals(call(entity, "isTransformed"))) {
                    setData(entity, "DATA_TRANSFORMED", true);
                    updateKnightBar(entity);
                }
            }
            case "YetiEntity" -> {
                if (name.equals("INTRO")) {
                    // The ice-break listener sets flag 1 after setState(). Do
                    // the final unlock again at the next tick before native AI.
                    clearYetiIce(entity);
                    resetYetiNoHitTracking(entity);
                    setData(entity, "DATA_IS_ENRAGED", 2);
                    call(entity, "setBarVisible", boolean.class, true);
                } else {
                    setData(entity, "DATA_IS_ENRAGED", 5);
                    setData(entity, "DATA_GROUNDSMASH_ANIMTIME", 0);
                }
            }
            default -> { }
        }
    }

    private static void updateKnightBar(Entity entity) {
        try {
            Class<?> type = Class.forName(PREFIX + "util.BossHandling");
            type.getMethod("updateBossType", ServerBossEvent.class, int.class)
                .invoke(null, getField(entity, "bossEvent"), 7);
        } catch (ReflectiveOperationException error) {
            throw incompatible(error);
        }
    }

    private static void clearYetiIce(Entity entity) {
        // Match the native intro's four rotated break masks and final ice
        // sweep, so a structure-spawned Yeti cannot remain sealed in its cage.
        for (String mask : new String[]{"BREAK_1", "BREAK_2", "BREAK_3", "BREAK_4"}) {
            for (Object item : (Iterable<?>)getField(entity, mask)) {
                Vec3i point = (Vec3i)item;
                Vec3i offset = switch (entity.getDirection()) {
                    case EAST -> new Vec3i(-point.getZ(), point.getY(), point.getX());
                    case SOUTH -> new Vec3i(-point.getX(), point.getY(), -point.getZ());
                    case WEST -> new Vec3i(point.getZ(), point.getY(), -point.getX());
                    default -> point;
                };
                entity.level().setBlock(entity.blockPosition().offset(offset), Blocks.AIR.defaultBlockState(), 3);
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(entity.blockPosition().offset(-4, 0, -4), entity.blockPosition().offset(4, 6, 4))) {
            if (entity.level().getBlockState(pos).is(BlockTags.ICE)) {
                entity.level().setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void resetYetiNoHitTracking(Entity entity) {
        try {
            // Preserve the native intro's player attachment and synchronization
            // without coupling to a synthetic lambda or recreating its packet.
            Class<?> attachments = Class.forName(PREFIX + "init.BossesRiseDataAttachments");
            Supplier type = (Supplier)attachments.getField("PLAYER_VARIABLES").get(null);
            for (Player player : entity.level().getEntitiesOfClass(Player.class, AABB.ofSize(entity.position(), 32, 32, 32))) {
                Object variables = player.getData(type);
                setField(variables, "boss_no_hit", true);
                call(variables, "syncPlayerVariables", Entity.class, player);
            }
        } catch (ReflectiveOperationException error) {
            throw incompatible(error);
        }
    }

    /** End only the cinematic state; onEnd performs the native phase change.
     * Sandworm's onStart and final tick are retained because they uncover its
     * body, position the multipart collision geometry and initialize stats. */
    public static boolean skipControllerTick(Object controller) {
        Entity entity = (Entity)call(controller, "getEntity");
        if (entity.level().isClientSide()) return false;
        Object active = call(controller, "getActiveState");
        if (active == null) return false;
        String name = stateName(active);
        if (entity.getClass().getSimpleName().equals("KrakenEntity")
                && (name.equals("intro_cinematic") || name.equals("second_phase_cinematic"))) {
            discardKrakenCinematic(entity);
            call(controller, "endActive");
            return true;
        }
        if (entity.getClass().getSimpleName().equals("SandwormEntity") && name.equals("intro")) {
            LivingEntity boss = (LivingEntity)entity;
            float ratio = boss.getHealth() / boss.getMaxHealth();
            Object state = call(active, "getState");
            if (((Number)call(active, "getTimer")).intValue() < 0) callState(state, "onStart", active);
            call(active, "setTimer", int.class, 200);
            callState(state, "onTick", active);
            BossHealthBalance.applyInitialProfile(boss);
            boss.setHealth(boss.getMaxHealth() * ratio);
            call(controller, "endActive");
            return true;
        }
        return false;
    }

    /** The new fight queued two presentation-only approach states above intro.
     * They have not started, so remove them without running their end callbacks.
     * Combat uses these states too and must retain their ordinary timing. */
    public static void afterSandwormStartFight(Entity entity) {
        if (entity.level().isClientSide()) return;
        Object controller = call(entity, "getStateController");
        Deque<?> stack = (Deque<?>)call(controller, "getStateStack");
        stack.removeIf(active -> {
            String name = stateName(active);
            return (name.equals("dive_start") || name.equals("earthquake_approach"))
                && ((Number)call(active, "getTimer")).intValue() < 0;
        });
    }

    private static String stateName(Object active) {
        return (String)call(call(active, "getStateRef"), "getName");
    }

    private static void discardKrakenCinematic(Entity entity) {
        Object cinematic = getField(entity, "cinematicEntity");
        if (cinematic instanceof Entity old) old.discard();
        Object uuid = getField(entity, "cinematicEntityUUID");
        if (uuid instanceof UUID id && entity.level() instanceof ServerLevel level) {
            Entity old = level.getEntity(id);
            if (old != null && old.getClass().getSimpleName().equals("KrakenCinematicEntity")) old.discard();
        }
        setField(entity, "cinematicEntity", null);
        setField(entity, "cinematicEntityUUID", null);
    }

    /** The spawner initializes Dragon health after EntityJoinLevelEvent. */
    public static void afterDragonSpawner(Entity entity) {
        if (!entity.level().isClientSide() && ((Number)call(entity, "getBossPhase")).intValue() == -1) {
            LivingEntity dragon = (LivingEntity)entity;
            BossHealthBalance.applyInitialProfile(dragon);
            dragon.setHealth(dragon.getMaxHealth());
        }
    }

    public static boolean canCompleteSandwormDeath(Entity entity) {
        // Native StateController removes "dead" before calling its onEnd.
        // Sandworm then mistakes its own scripted finishing hit for premature
        // damage and resets to 0.1 HP. Permit only that same entity's finisher
        // in its final phase; ordinary hits still use every native death guard.
        return BossesRiseDeathContext.isFinishing(entity)
            && ((Number)call(entity, "getBossPhase")).intValue() == 1;
    }

    @SuppressWarnings("unchecked")
    private static <T> void setData(Entity entity, String name, T value) {
        entity.getEntityData().set((EntityDataAccessor<T>)getField(entity, name), value);
    }

    private static Field field(Class<?> type, String name) {
        return FIELDS.computeIfAbsent(type.getName() + "#" + name, key -> {
            for (Class<?> cursor = type; cursor != null; cursor = cursor.getSuperclass()) {
                try {
                    Field field = cursor.getDeclaredField(name);
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException ignored) { }
            }
            throw incompatible(new NoSuchFieldException(key));
        });
    }

    private static Object getField(Object object, String name) {
        try { return field(object.getClass(), name).get(object); }
        catch (ReflectiveOperationException error) { throw incompatible(error); }
    }

    private static void setField(Object object, String name, Object value) {
        try { field(object.getClass(), name).set(object, value); }
        catch (ReflectiveOperationException error) { throw incompatible(error); }
    }

    private static Object call(Object object, String name) {
        return invoke(object, name, new Class<?>[0], new Object[0]);
    }

    private static Object call(Object object, String name, Class<?> type, Object value) {
        return invoke(object, name, new Class<?>[]{type}, new Object[]{value});
    }

    private static void callState(Object state, String name, Object active) {
        try { call(state, name, Class.forName(PREFIX + "state.ActiveState"), active); }
        catch (ClassNotFoundException error) { throw incompatible(error); }
    }

    private static Object invoke(Object object, String name, Class<?>[] types, Object[] values) {
        try {
            String key = object.getClass().getName() + "#" + name + java.util.Arrays.toString(types);
            Method method = METHODS.computeIfAbsent(key, ignored -> {
                try {
                    Method found = object.getClass().getMethod(name, types);
                    found.setAccessible(true);
                    return found;
                } catch (ReflectiveOperationException error) { throw incompatible(error); }
            });
            return method.invoke(object, values);
        } catch (ReflectiveOperationException error) { throw incompatible(error); }
    }

    private static IllegalStateException incompatible(Exception error) {
        return new IllegalStateException("Bosses' Rise 2.1.2 cinematic API changed", error);
    }
}
