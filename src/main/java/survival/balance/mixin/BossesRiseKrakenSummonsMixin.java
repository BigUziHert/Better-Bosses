package survival.balance.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import survival.balance.BossesRiseSummonOwnership;

@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.entity.boss.kraken.KrakenEntity", remap = false)
abstract class BossesRiseKrakenSummonsMixin {
    @WrapOperation(method = "spawnPirates", at = @At(value = "INVOKE", target =
        "Lnet/unusual/block_factorys_bosses/block/entity/KrakenSpawnerBlockEntity$PiratePoint;trySummon(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/core/Direction;)Ljava/util/UUID;"), require = 1)
    private UUID survivalBalance$recordNativeReinforcement(@Coerce Object point, ServerLevel level,
            Vec3 center, Direction facing, Operation<UUID> original) {
        UUID spawned = original.call(point, level, center, facing);
        BossesRiseSummonOwnership.recordNativeSpawn((Entity)(Object)this, level, spawned);
        return spawned;
    }
}
