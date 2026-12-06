package com.ignis.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IgnisSampleCollisionsSatTest {

    @Test
    void satHandlesPolygonsInNegativeCoordinatesAccurately() {
        GameObject owner = new GameObject();
        IgnisSampleCollisions.PolygonCollider c1 = new IgnisSampleCollisions.PolygonCollider(
                owner,
                new double[] {-120, -80, -80, -120},
                new double[] {-120, -120, -80, -80});
        IgnisSampleCollisions.PolygonCollider c2 = new IgnisSampleCollisions.PolygonCollider(
                owner,
                new double[] {-100, -60, -60, -100},
                new double[] {-100, -100, -60, -60});
        IgnisSampleCollisions.PolygonCollider c3 = new IgnisSampleCollisions.PolygonCollider(
                owner,
                new double[] {-40, -10, -10, -40},
                new double[] {-40, -40, -10, -10});

        assertTrue(IgnisSampleCollisions.testCollision(c1, c2).collided);
        assertFalse(IgnisSampleCollisions.testCollision(c1, c3).collided);
    }
}
