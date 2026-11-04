// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

import org.openstreetmap.josm.data.coor.LatLon;
import org.openstreetmap.josm.plugins.wfslayers.data.WFSSourceEntry;

import org.junit.jupiter.api.Test;

/**
 * Unit tests of {@link WfsSourceIndexReader}.
 */
class WfsSourceIndexReaderTest {

    private static List<WFSSourceEntry> readSample() throws Exception {
        try (InputStream in = WfsSourceIndexReaderTest.class.getResourceAsStream("/wfs_sources_sample.xml")) {
            return WfsSourceIndexReader.parse(in);
        }
    }

    /**
     * Only complete WFS entries are read, one source per feature type.
     * @throws Exception in case of error
     */
    @Test
    void testOnlyWfsEntriesAreRead() throws Exception {
        List<WFSSourceEntry> sources = readSample();
        assertEquals(3, sources.size());
        assertEquals("NRW buildings", sources.get(0).name);
        assertEquals("Nur deutscher Name (x:Buildings)", sources.get(1).name);
        assertEquals("Nur deutscher Name (x:Roads)", sources.get(2).name);
    }

    /**
     * The url, feature type, CRS and bounds are taken from the imagery elements that fit a WFS.
     * @throws Exception in case of error
     */
    @Test
    void testEntryFields() throws Exception {
        WFSSourceEntry nrw = readSample().get(0);
        assertEquals("https://www.wfs.nrw.de/geobasis/wfs_nw_alkis_vereinfacht", nrw.url);
        assertEquals("ave:GebaeudeBauwerk", nrw.typeName);
        assertEquals("urn:ogc:def:crs:EPSG::4258", nrw.crs);
        assertEquals(50.0, nrw.getBounds().getMinLat());
        assertEquals(9.0, nrw.getBounds().getMaxLon());
        assertEquals(1, nrw.getBounds().getShapes().size());
    }

    /**
     * Without projections or bounds, a source requests EPSG:4326 and isn't limited to an area.
     * @throws Exception in case of error
     */
    @Test
    void testDefaults() throws Exception {
        WFSSourceEntry buildings = readSample().get(1);
        assertEquals("https://example.org/wfs", buildings.url);
        assertEquals("urn:ogc:def:crs:EPSG::4326", buildings.crs);
        assertNull(buildings.getBounds());
        assertTrue(buildings.contains(new LatLon(-33.9, 18.4)));
    }

    /**
     * A source's shape, not just its bounding box, decides where it has data.
     * @throws Exception in case of error
     */
    @Test
    void testShapeLimitsArea() throws Exception {
        WFSSourceEntry nrw = readSample().get(0);
        assertTrue(nrw.contains(new LatLon(50.5, 6.5)));
        assertFalse(nrw.contains(new LatLon(51.8, 8.8)), "inside the box, outside the triangle");
        assertFalse(nrw.contains(new LatLon(48.1, 11.6)), "outside the box");
    }

    /**
     * The source index shipped in {@code sources/} parses, with every entry complete.
     * @throws Exception in case of error
     */
    @Test
    void testShippedIndex() throws Exception {
        List<WFSSourceEntry> sources;
        try (InputStream in = Files.newInputStream(Paths.get("sources", "wfs-sources.xml"))) {
            sources = WfsSourceIndexReader.parse(in);
        }
        assertFalse(sources.isEmpty());
        WFSSourceEntry nrw = sources.stream().filter(s -> "ave:GebaeudeBauwerk".equals(s.typeName)).findFirst().get();
        assertEquals("NRW ALKIS Gebäude", nrw.name);
        assertEquals("urn:ogc:def:crs:EPSG::4326", nrw.crs);
        assertTrue(nrw.contains(new LatLon(51.2277, 6.7735)), "Düsseldorf");
        assertFalse(nrw.contains(new LatLon(48.1351, 11.5820)), "München");
    }

    @Test
    void testToCrsUrn() {
        assertEquals("urn:ogc:def:crs:EPSG::25832", WfsSourceIndexReader.toCrsUrn("EPSG:25832"));
        assertEquals("urn:ogc:def:crs:EPSG::4326", WfsSourceIndexReader.toCrsUrn("urn:ogc:def:crs:EPSG::4326"));
    }
}
