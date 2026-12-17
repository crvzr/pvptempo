package com.pvpreview.mixin;

import com.pvpreview.PvPReviewClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Passively observes incoming server combat confirmation packets on the main client thread (TAIL).
 * Never modifies packets or game state.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @Inject(method = "handleDamageEvent", at = @At("TAIL"))
    private void pvpreview$onDamageEvent(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        if (PvPReviewClient.getTracker() != null) {
            Minecraft mc = Minecraft.getInstance();
            PvPReviewClient.getTracker().onDamageEventPacket(
                    mc, packet.entityId(), packet.sourceCauseId(), packet.sourceDirectId());
        }
    }

    @Inject(method = "handleHurtAnimation", at = @At("TAIL"))
    private void pvpreview$onHurtAnimation(ClientboundHurtAnimationPacket packet, CallbackInfo ci) {
        if (PvPReviewClient.getTracker() != null) {
            PvPReviewClient.getTracker().onHurtAnimationPacket(Minecraft.getInstance(), packet.id());
        }
    }

    @Inject(method = "handleEntityEvent", at = @At("TAIL"))
    private void pvpreview$onEntityEvent(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        if (PvPReviewClient.getTracker() != null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null) {
                Entity entity = packet.getEntity(mc.level);
                PvPReviewClient.getTracker().onEntityEventPacket(mc, entity, packet.getEventId());
            }
        }
    }
}
