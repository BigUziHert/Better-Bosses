package survival.balance.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import survival.balance.BossesRiseCinematics;

@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.entity.boss.dragon.boss.InfernalDragonEntity", remap = false)
abstract class BossesRiseDragonCinematicsMixin {
    @Inject(method = "onCinematicStarted", at = @At("HEAD"), cancellable = true)
    private void survivalBalance$keepPlayerControl(int ticks, CallbackInfo ci) {
        ci.cancel();
    }

    @Inject(method = "onBossSpawnerSpawn", at = @At("RETURN"))
    private void survivalBalance$finishSpawnHealth(CallbackInfo ci) {
        BossesRiseCinematics.afterDragonSpawner((Entity)(Object)this);
    }
}
