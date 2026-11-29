package survival.balance.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import survival.balance.BossesRiseDamageContext;

@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.entity.boss.dragon.boss.InfernalDragonEntity", remap = false)
abstract class BossesRiseDragonDamageMixin {
    @WrapOperation(method = "*", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/player/Player;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"), require = 2)
    private boolean survivalBalance$withDragon(Player target, DamageSource source, float amount, Operation<Boolean> original) {
        return BossesRiseDamageContext.during((Entity)(Object)this, () -> original.call(target, source, amount));
    }
}
