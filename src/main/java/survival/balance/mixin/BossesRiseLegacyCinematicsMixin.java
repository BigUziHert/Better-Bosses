package survival.balance.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import survival.balance.BossesRiseCinematics;

@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.entity.boss.AbstractBossEntity", remap = false)
abstract class BossesRiseLegacyCinematicsMixin {
    @WrapOperation(method = "setState", at = @At(value = "INVOKE", target = "Lnet/unusual/block_factorys_bosses/entity/boss/AbstractBossEntity;triggerAnim(Ljava/lang/String;Ljava/lang/String;)V"))
    private void survivalBalance$skipAnimation(@Coerce Object boss, String controller, String animation, Operation<Void> original) {
        Entity entity = (Entity)boss;
        if (BossesRiseCinematics.isSkippedState(entity, animation)) BossesRiseCinematics.skipLegacyAnimation(entity, animation);
        else original.call(boss, controller, animation);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void survivalBalance$finishSavedCinematic(CallbackInfo ci) {
        BossesRiseCinematics.beforeLegacyTick((Entity)(Object)this);
    }
}
