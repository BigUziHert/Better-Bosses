package survival.balance.tests;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.player.Player;

final class FightLifecycle {
    private FightLifecycle() {}

    static void requireIdle() {
        if (FullFightCases.busy() || RiseFightCases.busy()) {
            throw new IllegalStateException("A fight queue is active. Finish it or cancel it before running another suite.");
        }
    }

    static void discardTagged(ServerLevel level, String tag) {
        List<Entity> owned = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof Player) && entity.getTags().contains(tag)) owned.add(entity);
        }
        owned.forEach(Entity::discard);
    }

    static void tagOwnedSpawn(Entity spawned, Player fighter) {
        if (spawned instanceof Player) return;
        Entity owner = spawned instanceof TraceableEntity traceable ? traceable.getOwner()
            : spawned instanceof OwnableEntity ownable ? ownable.getOwner() : null;
        if (owner!=null && (owner==fighter || owner.getTags().contains("bbfight_entity"))) {
            spawned.addTag("bbfight_entity");
        }
    }

    static String playerOutcome(boolean lethalSeen, boolean downed, boolean present, boolean alive) {
        if (lethalSeen) return downed ? "lost_downed" : "lost";
        if (!present) return "disconnected";
        return alive ? null : "lost";
    }
}
