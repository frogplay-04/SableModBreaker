package com.FrogPlay.sablemobbreaker.util;

import com.FrogPlay.sablemobbreaker.SableMobBreaker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;
import java.util.UUID;

/** Optional bridge to Create Deep Seas pressure cracks. */
public final class DeepSeasCompat {
    private static final String PRESSURE_SYSTEM =
            "com.maxenonyme.createsubmarine.submarine.system.SubmarinePressureSystem";

    private static volatile boolean resolved;
    private static Method hasCrackMethod;
    private static Method repairCrackMethod;

    private DeepSeasCompat() {}

    private static synchronized void resolve() {
        if (resolved) return;
        resolved = true;
        if (!ModList.get().isLoaded("create_submarine")) return;

        try {
            Class<?> type = Class.forName(PRESSURE_SYSTEM, false,
                    DeepSeasCompat.class.getClassLoader());
            hasCrackMethod = type.getMethod("hasCrack", UUID.class, BlockPos.class);
            repairCrackMethod = type.getMethod("repairCrack", UUID.class, BlockPos.class, Level.class);
        } catch (Throwable t) {
            SableMobBreaker.LOGGER.warn("[SMB] Could not initialise Create Deep Seas crack compatibility: {}",
                    t.toString());
            hasCrackMethod = null;
            repairCrackMethod = null;
        }
    }

    public static boolean hasPressureCrack(UUID subLevelId, BlockPos localPos) {
        if (subLevelId == null || localPos == null) return false;
        resolve();
        if (hasCrackMethod == null) return false;
        try {
            return Boolean.TRUE.equals(hasCrackMethod.invoke(null, subLevelId, localPos));
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean repairPressureCrack(UUID subLevelId, BlockPos localPos, Level level) {
        if (subLevelId == null || localPos == null || level == null) return false;
        resolve();
        if (repairCrackMethod == null) return false;
        try {
            return Boolean.TRUE.equals(repairCrackMethod.invoke(null, subLevelId, localPos, level));
        } catch (Throwable t) {
            SableMobBreaker.LOGGER.debug("[SMB] Create Deep Seas crack repair failed at {}: {}",
                    localPos, t.toString());
            return false;
        }
    }
}
