// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;

import org.openstreetmap.josm.data.Bounds;

import org.junit.jupiter.api.Test;

/**
 * Unit tests of {@link WfsLayer}'s tile grid and zoom level helpers (the auto-loading
 * itself needs a running map view and isn't covered here).
 */
class WfsLayerTest {

    @Test
    void testTilesCoveringAreaWithinOneTile() {
        List<Long> tiles = WfsLayer.tilesCovering(new Bounds(51.6612, 8.7712, 51.6618, 8.7718));
        assertEquals(1, tiles.size());
        Bounds tile = WfsLayer.tileBounds(tiles.get(0));
        assertEquals(51.66, tile.getMinLat(), 1e-9);
        assertEquals(8.77, tile.getMinLon(), 1e-9);
        assertEquals(51.67, tile.getMaxLat(), 1e-9);
        assertEquals(8.78, tile.getMaxLon(), 1e-9);
    }

    @Test
    void testTilesCoveringStartsAtCenterAndHasNoDuplicates() {
        // 3 x 3 tiles, centered on the tile 51.66..51.67 / 8.77..8.78
        Bounds area = new Bounds(51.655, 8.765, 51.675, 8.785);
        List<Long> tiles = WfsLayer.tilesCovering(area);
        assertEquals(9, tiles.size());
        assertEquals(9, new HashSet<>(tiles).size());
        assertEquals(WfsLayer.tileKey(5166, 877), tiles.get(0));
        for (long tile : tiles) {
            assertTrue(area.intersects(WfsLayer.tileBounds(tile)));
        }
    }

    @Test
    void testTilesWestOfGreenwichAndSouthOfEquator() {
        List<Long> tiles = WfsLayer.tilesCovering(new Bounds(-33.8701, -70.6501, -33.8699, -70.6499));
        for (long tile : tiles) {
            Bounds b = WfsLayer.tileBounds(tile);
            assertTrue(b.getMinLat() < 0 && b.getMinLon() < 0);
        }
        Bounds first = WfsLayer.tileBounds(tiles.get(0));
        assertTrue(first.contains(new org.openstreetmap.josm.data.coor.LatLon(-33.87, -70.65)));
    }

    @Test
    void testZoomLevel() {
        // Whole world in one 256 px tile is zoom 0; each halving of the span is one level more.
        assertEquals(0, WfsLayer.zoomLevel(360, 256), 1e-9);
        assertEquals(16, WfsLayer.zoomLevel(360.0 / 65536, 256), 1e-9);
        assertEquals(17, WfsLayer.zoomLevel(360.0 / 65536, 512), 1e-9);
    }
}
