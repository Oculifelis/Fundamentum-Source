package com.fundamentum.mixin;

import com.fundamentum.attribute.ExtraStats;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.entity.EquipmentSlot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets the jump key start gliding without wings while the elytra_flight stat is on (see ExtraStats). */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerElytraFlightMixin {
    // Injects just before the chest wing check instead of replacing it, so other mods can still hook that call.
    @Inject(method = "aiStep", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/ItemStack;canElytraFly(Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private void fundamentum$startWingless(CallbackInfo ci) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        if (!ExtraStats.glides(self) || self.getItemBySlot(EquipmentSlot.CHEST).canElytraFly(self)) return;
        if (self.tryToStartFallFlying()) {
            self.connection.send(new ServerboundPlayerCommandPacket(self, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        }
    }
}
