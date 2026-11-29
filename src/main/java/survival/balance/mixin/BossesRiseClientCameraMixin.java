package survival.balance.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Client-only: includes cinematic keyframes embedded in death animations,
 * while leaving those animations and their loot/cleanup callbacks intact. */
@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.client.camera.BossesRiseClientCinematicCamera", remap = false)
abstract class BossesRiseClientCameraMixin {
    @Inject(method = "startCinematicCamera(Lnet/unusual/block_factorys_bosses/client/camera/CinematicCameraTypes;Lnet/unusual/block_factorys_bosses/client/CinematicEntity;Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true)
    private static void survivalBalance$keepCamera(CallbackInfo ci) {
        ci.cancel();
    }
}
