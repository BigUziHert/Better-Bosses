package nativeprobe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.JigsawReplacementProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.Vec3;

/** Test-only initial encounter setup. No combat tick/state manipulation. */
public final class NativeArena {
    private static final String NS = "block_factorys_bosses:";
    private static BlockPos krakenDeck;
    private NativeArena() {}

    /** origin is the ordinary arena's floor + 1. Run once after its floor is built. */
    public static void extraArena(ServerLevel level, BlockPos origin, String bossId) throws Exception {
        if (!bossId.equals(NS + "kraken")) return;
        krakenDeck = origin.above(11);
        // The native hull extends nine blocks below its spawner/deck. Raise the
        // ship so its bottom stays above minY in the isolated flat test world.
        for (BlockPos pos : BlockPos.betweenClosed(krakenDeck.offset(-46,-10,-46),krakenDeck.offset(46,-4,46))) {
            level.setBlock(pos, Blocks.WATER.defaultBlockState(), 2);
        }
        BlockPos front = krakenDeck.offset(-14,-9,-42);
        // Exact native jigsaw joins read from the shipped NBT: front south-up
        // (9,9,47) meets back north-up (9,9,0); top meets front (0,47,37).
        place(level, "kraken_ship_front", front);
        place(level, "kraken_ship_back", front.offset(0,0,48));
        place(level, "kraken_ship_top", front.offset(0,48,37));
        // The harness supplies the encounter boss once. Keep all native ship
        // entities/cannons/crates, but prevent this block spawning a second boss.
        level.removeBlock(krakenDeck, false);
    }

    private static void place(ServerLevel level, String name, BlockPos pos) {
        var template = level.getServer().getStructureManager().get(ResourceLocation.parse(NS + name))
            .orElseThrow(() -> new IllegalStateException("Missing native Rise template " + name));
        var settings = new StructurePlaceSettings().setIgnoreEntities(false).setFinalizeEntities(true)
            .addProcessor(BlockIgnoreProcessor.STRUCTURE_BLOCK).addProcessor(JigsawReplacementProcessor.INSTANCE);
        if (!template.placeInWorld(level, pos, pos, settings, level.random, 2)) {
            throw new IllegalStateException("Could not place native Rise template " + name);
        }
    }

    public static void activate(ServerLevel level, LivingEntity boss, ServerPlayer player, List<String> notes) throws Exception {
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(boss.getType()).toString();
        switch (id) {
            case NS + "infernal_dragon" -> {
                BlockPos pos = boss.blockPosition();
                var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(NS + "boss_spawner"));
                level.setBlock(pos, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), 3);
                Object spawner = level.getBlockEntity(pos);
                if (spawner == null) throw new IllegalStateException("Native Dragon spawner did not create its block entity");
                call(boss, "onBossSpawnerSpawn", new Class<?>[]{spawner.getClass()}, spawner);
                level.removeBlock(pos, false);
                notes.add("Dragon uses the native onBossSpawnerSpawn callback once, including wall placement and phase -1 intro. The generic arena has no Dragon Tower StructureStart; tower exit rebuilding is outside this run.");
            }
            case NS + "underworld_knight" -> {
                call(boss, "setBossPhase", new Class<?>[]{int.class}, -1);
                positionAvatar(level, player, boss.getX(), boss.getY(), boss.getZ()-8, 0);
                notes.add("Knight starts in the structure's dormant phase -1 with its native shield. Player proximity activates its intro; marks, shields, resurrection and final revenge sequence are left to native AI.");
            }
            case NS + "yeti" -> {
                if (((Number)data(boss, "DATA_IS_ENRAGED")).intValue() != 0)
                    throw new IllegalStateException("Native STRUCTURE spawn did not create dormant Yeti");
                BlockPos ice = boss.blockPosition().offset(1,1,0);
                level.setBlock(ice, Blocks.ICE.defaultBlockState(), 3);
                positionAvatar(level, player, boss.getX(), boss.getY(), boss.getZ()-6, 0);
                player.gameMode.destroyBlock(ice);
                if (((Number)data(boss, "DATA_IS_ENRAGED")).intValue() != 1) {
                    throw new IllegalStateException("Native player ice break did not activate dormant Yeti");
                }
                notes.add("Yeti retains its native STRUCTURE dormant flag; a real ServerPlayerGameMode.destroyBlock on nearby ice triggers the mod's BreakEvent listener. No flag/intro/phase method is called directly. One trigger ice block is supplied; complete natural cage geometry is outside this fixture.");
            }
            case NS + "sandworm" -> {
                call(boss, "setBossPhase", new Class<?>[]{int.class}, -1);
                positionAvatar(level, player, boss.getX(), boss.getY(), boss.getZ()-10, 0);
                notes.add("Sandworm begins in dormant phase -1. Its normal StateGoal/PATROL detects the player and calls startFight naturally; 75/50/25 percent gate patterns are not forced.");
            }
            case NS + "kraken" -> {
                if (krakenDeck == null) throw new IllegalStateException("Call extraArena before Kraken activation");
                call(boss, "setShipPosition", new Class<?>[]{BlockPos.class,Direction.class}, krakenDeck, Direction.NORTH);
                Vec3 center = krakenDeck.getBottomCenter();
                boss.moveTo(center.add(-24,-3.5,4));
                call(boss, "setBossPhase", new Class<?>[]{int.class}, -1);
                positionAvatar(level, player, center.x, center.y+1, center.z, 180);
                notes.add("Kraken starts at the native spawner offset/phase -1, with the shipped front/back/top ship templates assembled at their exact native jigsaw joins, including two native cannons, crate piles and anchor. The pirate pre-encounter gate is omitted; the spawner is removed to prevent a duplicate boss. Native spawned phase tentacles and all subsequent phases are untouched.");
                notes.add("Ship template placement does not register a world-generation StructureStart, so the native destroyed-ship block cache is unavailable; combat geometry/cannons and phase mechanics remain native. The ship deck is raised 11 blocks over the generic arena origin to keep its hull above minY.");
            }
            default -> throw new IllegalArgumentException("Not a Rise boss: " + id);
        }
    }

    private static void positionAvatar(ServerLevel level, ServerPlayer player, double x, double y, double z, float yaw) {
        if (player instanceof net.neoforged.neoforge.common.util.FakePlayer) player.moveTo(x,y,z,yaw,0);
        else player.teleportTo(level,x,y,z,yaw,0);
    }

    @SuppressWarnings("unchecked")
    private static <T> void setData(Entity entity, String field, T value) throws Exception {
        entity.getEntityData().set((EntityDataAccessor<T>)field(entity, field), value);
    }
    @SuppressWarnings("unchecked")
    private static Object data(Entity entity, String field) throws Exception {
        return entity.getEntityData().get((EntityDataAccessor<Object>)field(entity, field));
    }
    private static Object field(Object owner, String name) throws Exception {
        for (Class<?> type=owner.getClass();type!=null;type=type.getSuperclass()) {
            try {Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(owner);}
            catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(name);
    }
    private static Object call(Object owner,String name,Class<?>[] types,Object...values) throws Exception {
        Method method=owner.getClass().getMethod(name,types);
        return method.invoke(owner,values);
    }
}
