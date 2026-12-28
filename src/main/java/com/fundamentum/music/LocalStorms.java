package com.fundamentum.music;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Whether it thunders over one spot. Procella's storms are local fronts and leave {@code Level.isThundering()} false, so
 * a spot under one also asks {@code ProcellaWeather.isThunderingAt}, on the server and the client. Procella is optional:
 * without it, or if the call fails, only the world's own storm counts. The same file on every version.
 */
public final class LocalStorms {
    private static final String PROCELLA = "com.oculifelis.procella.api.ProcellaWeather";

    private LocalStorms() {}

    public static boolean isThunderingAt(Level level, BlockPos pos) {
        return level.isThundering() || Fronts.LOOKUP.test(level, pos);
    }

    /** The {@code isThunderingAt(Level, BlockPos)} lookup of the named class, or one that always says no. */
    static BiPredicate<Level, BlockPos> bind(String className) {
        MethodHandle handle;
        try {
            handle = MethodHandles.publicLookup().findStatic(Class.forName(className), "isThunderingAt",
                MethodType.methodType(boolean.class, Level.class, BlockPos.class));
        } catch (ReflectiveOperationException | LinkageError e) {
            return (level, pos) -> false;
        }
        return (level, pos) -> {
            try {
                return (boolean) handle.invokeExact(level, pos);
            } catch (Throwable e) {
                return false;
            }
        };
    }

    /** Found on first use, once every mod's classes can load. */
    private static final class Fronts {
        static final BiPredicate<Level, BlockPos> LOOKUP = bind(PROCELLA);
    }
}
