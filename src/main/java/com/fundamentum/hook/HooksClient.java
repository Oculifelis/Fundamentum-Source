package com.fundamentum.hook;

import com.fundamentum.client.Keys;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The hook hotkey ({@link Keys#HOOK}), and the pull: movement is the client's, as in vanilla, so the local player is
 * drawn toward their latched hooks (the middle of them, with several) and held there; jumping lets go.
 */
@Mod.EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HooksClient {
    /** Hooks this client already let go of, until the server removes them. */
    private static final Set<Integer> RELEASED = new HashSet<>();
    /** Client-side grappling hooks currently in the world, maintained by join/leave events to avoid per-tick entity scans. */
    private static final Set<HookEntity> ACTIVE = Collections.newSetFromMap(new IdentityHashMap<>());
    private static boolean jumpWasDown;

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof HookEntity hook) {
            ACTIVE.add(hook);
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof HookEntity hook) {
            ACTIVE.remove(hook);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ACTIVE.clear();
        RELEASED.clear();
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        while (Keys.HOOK.consumeClick()) {
            if (player != null) {
                Hooks.CHANNEL.sendToServer(Hooks.FirePayload.INSTANCE);
            }
        }
        if (player == null) {
            return;
        }
        boolean jumpDown = Minecraft.getInstance().options.keyJump.isDown();
        boolean jumped = jumpDown && !jumpWasDown;
        jumpWasDown = jumpDown;
        if (ACTIVE.isEmpty()) {
            RELEASED.clear();
            return;
        }
        ACTIVE.removeIf(h -> h.isRemoved() || h.level() != player.level());
        List<HookEntity> mine = new ArrayList<>();
        for (HookEntity h : ACTIVE) {
            if (h.getOwner() == player && h.distanceToSqr(player) <= 64.0 * 64.0) {
                mine.add(h);
            }
        }
        if (mine.isEmpty()) {
            RELEASED.clear();
            return;
        }
        List<HookEntity> latched = mine.stream().filter(h -> h.isLatched() && !RELEASED.contains(h.getId())).toList();
        if (latched.isEmpty() || player.isPassenger() || player.isSpectator()) {
            return;
        }
        if (jumped) {
            latched.forEach(h -> RELEASED.add(h.getId()));
            Hooks.CHANNEL.sendToServer(Hooks.ReleasePayload.INSTANCE);
            Vec3 v = player.getDeltaMovement();
            player.setDeltaMovement(v.x, Math.max(v.y, 0.42), v.z);
            return;
        }
        Vec3 target = Vec3.ZERO;
        for (HookEntity hook : latched) {
            target = target.add(hook.position());
        }
        target = target.scale(1.0 / latched.size());
        Vec3 toTarget = target.subtract(player.position().add(0.0, player.getBbHeight() * 0.5, 0.0));
        double distance = toTarget.length();
        double pull = latched.get(0).def().pullSpeed();
        // A still hook closes the last of the gap at once and holds the player dead still; others give a little.
        boolean still = latched.get(0).def().still();
        player.setDeltaMovement(distance > pull ? toTarget.scale(pull / distance) : toTarget.scale(still ? 1.0 : 0.5));
        player.resetFallDistance();
    }

    @Mod.EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {
        @SubscribeEvent
        public static void layers(EntityRenderersEvent.RegisterLayerDefinitions event) {
            event.registerLayerDefinition(HookModel.HOOK, HookModel::createHookLayer);
            event.registerLayerDefinition(HookModel.LINK, HookModel::createLinkLayer);
        }

        @SubscribeEvent
        public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(Hooks.HOOK.get(), HookRenderer::new);
        }
    }

    private HooksClient() {}
}
