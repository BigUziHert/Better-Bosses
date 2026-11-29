package survival.balance.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.function.Consumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import survival.balance.BossesRiseDamageContext;

@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.procedures.UnderworldKnightOnEntityTickUpdateProcedure", remap = false)
abstract class BossesRiseKnightDamageMixin {
    @WrapOperation(method = "attackCombo1", at = @At(value = "INVOKE",
        target = "Lnet/unusual/block_factorys_bosses/entity/boss/knight/UnderworldKnightEntity;forEachNearbyEntity(DLnet/minecraft/world/phys/Vec3;Ljava/util/function/Consumer;)V"), require = 1)
    private static void survivalBalance$withKnight(@Coerce Object boss, double size, Vec3 offset,
            Consumer<LivingEntity> callback, Operation<Void> original) {
        BossesRiseDamageContext.during((Entity)boss, () -> {
            original.call(boss, size, offset, callback);
            return null;
        });
    }
}
