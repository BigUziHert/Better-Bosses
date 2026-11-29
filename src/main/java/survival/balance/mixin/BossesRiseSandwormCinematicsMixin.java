package survival.balance.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import survival.balance.BossesRiseCinematics;

@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.entity.boss.sandworm.SandwormEntity", remap = false)
abstract class BossesRiseSandwormCinematicsMixin {
    @Inject(method = "startFight", at = @At("RETURN"))
    private void survivalBalance$skipApproach(CallbackInfo ci) {
        BossesRiseCinematics.afterSandwormStartFight((Entity)(Object)this);
    }

    @Inject(method = "triggerAnim(Ljava/lang/String;Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true)
    private void survivalBalance$skipIntroAnimation(String controller, String animation, CallbackInfo ci) {
        if (animation.equals("intro")) ci.cancel();
    }

    @Inject(method = "shouldCancelDeath", at = @At("HEAD"), cancellable = true)
    private void survivalBalance$allowNativeFinalDeath(CallbackInfoReturnable<Boolean> cir) {
        if (BossesRiseCinematics.canCompleteSandwormDeath((Entity)(Object)this)) cir.setReturnValue(false);
    }
}
