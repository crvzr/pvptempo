package com.pvpreview.mixin;

import com.pvpreview.cosmetics.TempoCosmeticsManager;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {

    @Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true)
    private void pvpreview$prependTabProBadge(PlayerInfo info, CallbackInfoReturnable<Component> cir) {
        if (info == null || info.getProfile() == null) return;
        Component orig = cir.getReturnValue();
        Component updated = TempoCosmeticsManager.prependBadgeIfPro(info.getProfile().name(), orig);
        if (updated != orig) {
            cir.setReturnValue(updated);
        }
    }
}
