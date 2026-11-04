// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.openstreetmap.josm.data.coor.EastNorth;

/**
 * Unit tests of {@link ReferenceNodeSnapper}'s pure snap-decision helper. The drag hooking itself
 * needs a live {@code MapView} with the core select mode dragging, and isn't covered here - see
 * {@link SnapToReferenceModeTest} for the equivalent note on {@link SnapToReferenceMode}.
 */
class ReferenceNodeSnapperTest {

    private static final EastNorth MOVED = new EastNorth(100, 100);

    @Test
    void testSnapsOntoTheOnlyNearbyReferenceNode() {
        EastNorth ref = new EastNorth(103, 96); // 5 units away, within a tolerance of 6
        EastNorth correction = ReferenceNodeSnapper.snapCorrection(MOVED, List.of(ref), 6);
        assertEquals(new EastNorth(3, -4), correction);
    }

    @Test
    void testCorrectionLandsExactlyOnTheReferenceNode() {
        EastNorth ref = new EastNorth(108, 101);
        EastNorth correction = ReferenceNodeSnapper.snapCorrection(MOVED, List.of(ref), 10);
        assertEquals(ref, MOVED.add(correction.getX(), correction.getY()));
    }

    @Test
    void testPicksTheNearestOfSeveralCandidates() {
        List<EastNorth> refs = List.of(new EastNorth(110, 100), new EastNorth(104, 100), new EastNorth(90, 90));
        EastNorth correction = ReferenceNodeSnapper.snapCorrection(MOVED, refs, 10);
        assertEquals(new EastNorth(4, 0), correction);
    }

    @Test
    void testIgnoresReferenceNodesBeyondTheTolerance() {
        List<EastNorth> refs = List.of(new EastNorth(110, 100), new EastNorth(80, 80));
        assertNull(ReferenceNodeSnapper.snapCorrection(MOVED, refs, 9.999));
    }

    @Test
    void testToleranceIsInclusive() {
        // a candidate exactly maxDistance away is still snapped onto
        EastNorth ref = new EastNorth(110, 100);
        assertEquals(new EastNorth(10, 0), ReferenceNodeSnapper.snapCorrection(MOVED, List.of(ref), 10));
    }

    @Test
    void testNoCandidatesMeansNoCorrection() {
        assertNull(ReferenceNodeSnapper.snapCorrection(MOVED, List.of(), 10));
    }

    @Test
    void testAlreadyOnTheReferenceNodeYieldsZeroCorrection() {
        assertEquals(new EastNorth(0, 0), ReferenceNodeSnapper.snapCorrection(MOVED, List.of(MOVED), 10));
    }
}
