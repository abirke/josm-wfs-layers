// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Unit tests of {@link SnapToReferenceMode}'s pure geometry helper. The click-handling/way-
 * picking logic itself needs a live {@code MapView}/layer manager and isn't covered here - see
 * {@link SnapToReferenceActionTest} for the equivalent note on {@link SnapToReferenceAction}.
 */
class SnapToReferenceModeTest {

    @Test
    void testPerpendicularDistanceToMiddleOfSegment() {
        // segment (0,0)-(10,0), point (5,3) -> perpendicular distance 3
        assertEquals(3.0, SnapToReferenceMode.distancePointToSegment(5, 3, 0, 0, 10, 0), 1e-9);
    }

    @Test
    void testDistanceClampsToNearestEndpoint() {
        // point beyond the segment's end -> distance to that endpoint, not the infinite line
        assertEquals(5.0, SnapToReferenceMode.distancePointToSegment(15, 0, 0, 0, 10, 0), 1e-9);
    }

    @Test
    void testZeroLengthSegmentIsDistanceToThatPoint() {
        assertEquals(5.0, SnapToReferenceMode.distancePointToSegment(3, 4, 0, 0, 0, 0), 1e-9);
    }
}
