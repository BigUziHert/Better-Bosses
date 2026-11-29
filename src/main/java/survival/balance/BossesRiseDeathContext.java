package survival.balance;

import net.minecraft.world.entity.Entity;

/** Identifies only the entity currently executing its native scripted finisher. */
public final class BossesRiseDeathContext {
    private static final ThreadLocal<Entity> FINISHER = new ThreadLocal<>();
    private BossesRiseDeathContext() {}

    public static boolean isFinishing(Entity entity) {
        return FINISHER.get() == entity;
    }

    public static void during(Entity entity, Runnable action) {
        Entity previous = FINISHER.get();
        FINISHER.set(entity);
        try {
            action.run();
        } finally {
            if (previous == null) FINISHER.remove();
            else FINISHER.set(previous);
        }
    }
}
