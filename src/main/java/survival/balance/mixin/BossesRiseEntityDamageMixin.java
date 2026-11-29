package survival.balance.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import survival.balance.BossesRiseDamageContext;

/** Includes the entity's synthetic damage lambdas, which retain their `this`. */
@Pseudo
@Mixin(targets = {
    "net.unusual.block_factorys_bosses.entity.boss.AbstractBossEntity",
    "net.unusual.block_factorys_bosses.entity.boss.yeti.IceSpikeEntity",
    "net.unusual.block_factorys_bosses.entity.boss.yeti.IceSpikeClusterEntity",
    "net.unusual.block_factorys_bosses.entity.projectile.RiftProjectileEntity",
    "net.unusual.block_factorys_bosses.entity.projectile.ThrownCrateEntity"
}, remap = false)
abstract class BossesRiseEntityDamageMixin {
    @WrapOperation(method = "*", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/Entity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"), require = 1)
    private boolean survivalBalance$withActor(Entity target, DamageSource source, float amount, Operation<Boolean> original) {
        return BossesRiseDamageContext.during((Entity)(Object)this, () -> original.call(target, source, amount));
    }
}
