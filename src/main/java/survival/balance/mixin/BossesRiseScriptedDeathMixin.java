package survival.balance.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import survival.balance.BossesRiseDeathContext;

@Pseudo
@Mixin(targets = "net.unusual.block_factorys_bosses.entity.boss.AbstractStateBossEntity", remap = false)
abstract class BossesRiseScriptedDeathMixin {
    @WrapMethod(method = "simulatePlayerKill", require = 1)
    private void survivalBalance$scopeNativeFinisher(Operation<Void> original) {
        BossesRiseDeathContext.during((Entity)(Object)this, () -> { original.call(); });
    }
}
