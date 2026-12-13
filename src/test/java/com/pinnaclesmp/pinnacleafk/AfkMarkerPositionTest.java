package com.pinnaclesmp.pinnacleafk;

import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AfkMarkerPositionTest {
    @Test
    void raisesNewMarkerToPassengerRelativeOffset() {
        Transformation transformation = new Transformation(
                new Vector3f(), new Quaternionf(), new Vector3f(1.0F), new Quaternionf()
        );

        assertTrue(AfkMarkerPosition.apply(transformation));
        assertEquals(new Vector3f(0.0F, 1.10F, 0.0F), transformation.getTranslation());
        assertFalse(AfkMarkerPosition.apply(transformation),
                "refreshing a correctly positioned marker must not change its transformation");
    }

    @Test
    void correctsOldOffsetWithoutChangingScaleOrRotation() {
        Quaternionf left = new Quaternionf().rotateY(0.4F);
        Quaternionf right = new Quaternionf().rotateX(0.2F);
        Vector3f scale = new Vector3f(1.0F, 0.8F, 1.2F);
        Transformation transformation = new Transformation(
                new Vector3f(0.0F, 0.35F, 0.0F),
                new Quaternionf(left), new Vector3f(scale), new Quaternionf(right)
        );

        assertTrue(AfkMarkerPosition.apply(transformation));
        assertEquals(new Vector3f(0.0F, 1.10F, 0.0F), transformation.getTranslation());
        assertEquals(scale, transformation.getScale());
        assertEquals(left, transformation.getLeftRotation());
        assertEquals(right, transformation.getRightRotation());
    }
}
