package com.fundamentum.guide.client;

import com.fundamentum.port.FId;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;

/** Test runs only (-Prelicdrawtest): makes the guide's preview mob and reads its render state, as the guide page does. */
public final class GuidePreviewProbe {
    private GuidePreviewProbe() { }

    /** Null when the preview draws; otherwise what went wrong. */
    public static String check(String entity) {
        LivingEntity e = GuideCanvas.entity(FId.of(entity));
        if (e == null) {
            return "no preview mob made";
        }
        try {
            Minecraft.getInstance().getEntityRenderDispatcher().extractEntity(e, 0F);
            return null;
        } catch (RuntimeException ex) {
            Throwable root = ex;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            return root.toString();
        }
    }
}
