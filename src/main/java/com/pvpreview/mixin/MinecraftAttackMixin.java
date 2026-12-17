package com.pvpreview.mixin;

import com.pvpreview.PvPReviewClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Passively observes client attack swings (including air whiffs/misses) for hit-confirmation telemetry.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftAttackMixin {

    @Inject(method = "startAttack", at = @At("HEAD"))
    private void pvpreview$onStartAttack(CallbackInfoReturnable<Boolean> cir) {
        if (PvPReviewClient.getTracker() != null) {
            PvPReviewClient.getTracker().onClientAttackSwing((Minecraft) (Object) this);
        }
    }
}
