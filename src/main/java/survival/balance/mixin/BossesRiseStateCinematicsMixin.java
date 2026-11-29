package survival.balance.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import survival.balance.BossesRiseCinematics;

@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.state.StateController", remap = false)
abstract class BossesRiseStateCinematicsMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void survivalBalance$completeCinematicState(CallbackInfo ci) {
        if (BossesRiseCinematics.skipControllerTick(this)) ci.cancel();
    }
}
