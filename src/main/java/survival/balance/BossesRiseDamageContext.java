package survival.balance;

import java.util.function.Supplier;
import net.minecraft.world.entity.Entity;

/** Exact native actor for Rise attacks whose DamageSource omits an entity.
 * Scoped to one synchronous native call; never guesses using nearby bosses. */
public final class BossesRiseDamageContext {
    private static final ThreadLocal<Entity> ACTOR = new ThreadLocal<>();
    private BossesRiseDamageContext() {}

    public static Entity current() { return ACTOR.get(); }

    public static <T> T during(Entity actor, Supplier<T> action) {
        Entity previous = ACTOR.get();
        ACTOR.set(actor);
        try {
            return action.get();
        } finally {
            if (previous == null) ACTOR.remove();
            else ACTOR.set(previous);
        }
    }
}
