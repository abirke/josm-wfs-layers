// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.openstreetmap.josm.plugins.wfslayers.testutils.MinimalPreferences;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Unit tests of {@link WFSLayerInfo}.
 */
@ExtendWith(MinimalPreferences.class)
class WFSLayerInfoTest {
    /**
     * Added sources are persisted and can be listed and removed again.
     */
    @Test
    void testAddListRemoveRoundTrip() {
        WFSSourceEntry entry = new WFSSourceEntry("NRW ALKIS Gebäude",
                "https://www.wfs.nrw.de/geobasis/wfs_nw_alkis_vereinfacht",
                "ave:GebaeudeBauwerk", "urn:ogc:def:crs:EPSG::4326");

        WFSLayerInfo.add(entry);
        List<WFSSourceEntry> layers = WFSLayerInfo.getLayers();
        assertTrue(layers.contains(entry));

        WFSSourceEntry reloaded = layers.get(layers.indexOf(entry));
        assertEquals("ave:GebaeudeBauwerk", reloaded.typeName);
        assertEquals("urn:ogc:def:crs:EPSG::4326", reloaded.crs);

        WFSLayerInfo.remove(entry);
        assertTrue(WFSLayerInfo.getLayers().stream().noneMatch(entry::equals));
    }
}
