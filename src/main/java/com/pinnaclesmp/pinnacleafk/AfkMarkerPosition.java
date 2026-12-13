package com.pinnaclesmp.pinnacleafk;

import org.bukkit.util.Transformation;
import org.joml.Vector3f;

final class AfkMarkerPosition {
    // The player passenger attachment already contributes vertical height.
    // Add clearance above the head and nameplate without the old 2.6-block gap.
    private static final float HEIGHT_OFFSET = 1.10F;

    private AfkMarkerPosition() {
    }

    static boolean apply(Transformation transformation) {
        Vector3f translation = transformation.getTranslation();
        if (translation.x() == 0.0F && translation.y() == HEIGHT_OFFSET && translation.z() == 0.0F) {
            return false;
        }

        translation.set(0.0F, HEIGHT_OFFSET, 0.0F);
        return true;
    }
}
