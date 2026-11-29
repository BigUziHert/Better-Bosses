package survival.balance;

import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** Exact provenance for native Kraken reinforcements. The native summon path
 * leaves their owner unset; do not change its AI owner or infer nearby bosses. */
public final class BossesRiseSummonOwnership {
    public static final String KRAKEN_ID = "block_factorys_bosses:kraken";
    private static final String OWNER_KEY = "survival_boss_balance:kraken_reinforcement_owner";
    private static final Set<String> PIRATES = Set.of(
        "block_factorys_bosses:pirate_captain", "block_factorys_bosses:pirate_rook",
        "block_factorys_bosses:crossbow_pirate");

    private BossesRiseSummonOwnership() {}

    /** Called only with the UUID returned by this Kraken's native spawn call. */
    public static void recordNativeSpawn(Entity kraken, ServerLevel level, UUID spawned) {
        if (spawned == null || kraken.level() != level || !id(kraken).equals(KRAKEN_ID)) return;
        Entity pirate = level.getEntity(spawned);
        if (pirate != null && PIRATES.contains(id(pirate))) {
            pirate.getPersistentData().putUUID(OWNER_KEY, kraken.getUUID());
        }
    }

    public static boolean hasKrakenOrigin(Entity entity) {
        if (entity == null || !PIRATES.contains(id(entity)) || !entity.getPersistentData().hasUUID(OWNER_KEY)) return false;
        // An explicit native claim wins even while that owner is unloaded.
        // Captain has no native ownership API; Rook and Crossbow expose this UUID.
        try {
            Object declared = entity.getClass().getMethod("getOwnerUUID").invoke(entity);
            if (declared instanceof UUID uuid && !uuid.equals(entity.getPersistentData().getUUID(OWNER_KEY))) return false;
        } catch (NoSuchMethodException ignored) {
            // Native captain: provenance remains the only owner information.
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
        return true;
    }

    /** Resolve only the exact recorded owner; never replace a native/player owner. */
    public static Entity loadedOwner(Entity entity) {
        if (!hasKrakenOrigin(entity) || !(entity.level() instanceof ServerLevel level)) return null;
        Entity owner = level.getEntity(entity.getPersistentData().getUUID(OWNER_KEY));
        return owner != null && id(owner).equals(KRAKEN_ID) ? owner : null;
    }

    private static String id(Entity entity) { return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(); }
}
