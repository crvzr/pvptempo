package com.pvpreview.mixin;

import com.pvpreview.cosmetics.TempoCosmeticsManager;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.ClientAsset;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerMixin {

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void pvpreview$applyTempoCape(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin orig = cir.getReturnValue();
        if (orig == null) return;
        AbstractClientPlayer self = (AbstractClientPlayer) (Object) this;
        String name = self.getName() != null ? self.getName().getString() : null;
        ClientAsset.ResourceTexture capeTex = TempoCosmeticsManager.getCapeTexture(name);
        if (capeTex != null) {
            boolean keepNativeElytra = TempoCosmeticsManager.isOwner(name)
                    && TempoCosmeticsManager.isOwner(com.pvpreview.coach.GeminiCoachService.getCurrentMcUsername());
            ClientAsset.Texture elytraTex = keepNativeElytra ? orig.elytra() : capeTex;
            cir.setReturnValue(new PlayerSkin(orig.body(), capeTex, elytraTex, orig.model(), orig.secure()));
        }
    }
}
