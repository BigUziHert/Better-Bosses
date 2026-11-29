package survival.balance.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import survival.balance.BossesRiseDamageContext;

@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.procedures.BlazingFireBallProjectileHitsBlockProcedure", remap = false)
abstract class BossesRiseFireballDamageMixin {
    @WrapOperation(method = "execute", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;explode(Lnet/minecraft/world/entity/Entity;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"), require = 1)
    private static Explosion survivalBalance$withFireball(ServerLevel level, Entity fireArea, double x, double y, double z,
            float radius, boolean fire, Level.ExplosionInteraction interaction, Operation<Explosion> original,
            LevelAccessor world, Entity projectile) {
        return BossesRiseDamageContext.during(projectile,
            () -> original.call(level, fireArea, x, y, z, radius, fire, interaction));
    }
}
