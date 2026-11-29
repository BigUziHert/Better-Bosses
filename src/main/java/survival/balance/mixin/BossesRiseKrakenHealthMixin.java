package survival.balance.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Native tentacles use the boss's base attribute, which excludes balance modifiers. */
@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.entity.boss.kraken.KrakenEntity", remap = false)
public abstract class BossesRiseKrakenHealthMixin {
    @ModifyVariable(method = "spawnTentacleInternal", at = @At("STORE"), ordinal = 0)
    private double survivalBalance$scaledTentacleHealth(double nativeHealth) {
        return ((LivingEntity) (Object) this).getMaxHealth() / 12.0;
    }
}
