package survival.balance.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.entity.boss.yeti.YetiEntity", remap = false)
abstract class BossesRiseYetiCinematicsMixin {
    /** This lambda only applies the cinematic's artificial player freeze and
     * resistance. Combat freezing and damage effects use other native paths. */
    @Inject(method = "lambda$hurt$21", at = @At("HEAD"), cancellable = true)
    private static void survivalBalance$keepPlayerControl(Entity entity, CallbackInfo ci) {
        ci.cancel();
    }
}
