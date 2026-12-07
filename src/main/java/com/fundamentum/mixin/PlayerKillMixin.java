package com.fundamentum.mixin;

import com.fundamentum.event.Events;
import com.fundamentum.event.FEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Uses vanilla's credited player, after kill statistics and advancement criteria have been awarded. */
@Mixin(ServerPlayer.class)
public abstract class PlayerKillMixin {
    @Inject(method = {"awardKillScore", "m_5993_"}, at = @At("TAIL"), remap = false)
    private void fundamentum$creditedKill(Entity victim, int score, DamageSource source, CallbackInfo ci) {
        ServerPlayer killer = (ServerPlayer) (Object) this;
        if (victim != killer && victim instanceof LivingEntity living) {
            ItemStack weapon = source.getDirectEntity() == killer && source.getEntity() == killer
                ? killer.getMainHandItem() : ItemStack.EMPTY;
            FEvents.post(new Events.PlayerKilledEntity(killer, living, weapon));
        }
    }
}
