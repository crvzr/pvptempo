package com.pvpreview.mixin;

import com.pvpreview.cosmetics.TempoCosmeticsManager;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin<T extends Entity> {

    @Inject(method = "getNameTag", at = @At("RETURN"), cancellable = true)
    private void pvpreview$prependProBadge(T entity, CallbackInfoReturnable<Component> cir) {
        Component orig = cir.getReturnValue();
        if (orig == null || !(entity instanceof AbstractClientPlayer player)) return;
        String name = player.getName() != null ? player.getName().getString() : null;
        Component updated = TempoCosmeticsManager.prependBadgeIfPro(name, orig);
        if (updated != orig) {
            cir.setReturnValue(updated);
        }
    }
}
