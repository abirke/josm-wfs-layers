// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import org.openstreetmap.josm.data.coor.LatLon;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.Way;
import org.openstreetmap.josm.plugins.wfslayers.testutils.MinimalPreferences;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Unit tests of {@link GmlReader}.
 * <p>
 * Uses a plain resource stream plus {@link MinimalPreferences}, since OsmPrimitive's static
 * initializer reads preferences, so even parsing needs them set up.
 */
@ExtendWith(MinimalPreferences.class)
class GmlReaderTest {
    /**
     * Test reading a WFS GetFeature/GML response for ALKIS {@code ave:GebaeudeBauwerk} (a made-up sample in
     * the structure of NRW's building footprints).
     * @throws Exception in case of error
     */
    @Test
    void testReadGebaeudeBauwerk() throws Exception {
        try (InputStream in = GmlReaderTest.class.getResourceAsStream("/wfs_gebaeudebauwerk_sample.gml")) {
            DataSet ds = new GmlReader().doParseDataSet(in, null);
            List<Way> ways = ds.getWays().stream()
                    .sorted(Comparator.comparing(w -> w.get("gml:id")))
                    .collect(Collectors.toList());

            assertEquals(2, ways.size());

            Way building1 = ways.get(0);
            assertTrue(building1.isClosed());
            assertEquals(5, building1.getNodesCount());
            assertEquals(new LatLon(51.0001, 7.0001), building1.getNode(0).getCoor());
            assertEquals("Gebäude", building1.get("gebnutzbez"));
            assertEquals("Wohnhaus", building1.get("funktion"));
            assertEquals("GebaeudeBauwerk", building1.get("source:featuretype"));
            assertEquals("DENW00TEST000001", building1.get("gml:id"));

            Way building2 = ways.get(1);
            assertTrue(building2.isClosed());
            assertEquals("DENW00TEST000002", building2.get("gml:id"));

            assertInstanceOf(Way.class, building1);
        }
    }

    /**
     * Test that an {@code srsDimension} set only on a {@code gml:MultiSurface} (as in IGN BD TOPO
     * responses) applies to its polygons, so heights aren't read as coordinates.
     * @throws Exception in case of error
     */
    @Test
    void testReadMultiSurfaceWith3dCoordinates() throws Exception {
        String gml = "<wfs:FeatureCollection xmlns:wfs=\"http://www.opengis.net/wfs/2.0\""
                + " xmlns:gml=\"http://www.opengis.net/gml/3.2\" xmlns:BDTOPO_V3=\"http://BDTOPO_V3\">"
                + "<wfs:member><BDTOPO_V3:batiment gml:id=\"batiment.1\"><BDTOPO_V3:geometrie>"
                + "<gml:MultiSurface srsName=\"urn:ogc:def:crs:EPSG::4326\" srsDimension=\"3\">"
                + "<gml:surfaceMember><gml:Polygon><gml:exterior><gml:LinearRing><gml:posList>"
                + "48.6 7.7 147.1 48.6 7.8 148.6 48.7 7.8 148.6 48.6 7.7 147.1"
                + "</gml:posList></gml:LinearRing></gml:exterior></gml:Polygon></gml:surfaceMember>"
                + "</gml:MultiSurface></BDTOPO_V3:geometrie></BDTOPO_V3:batiment></wfs:member>"
                + "</wfs:FeatureCollection>";
        DataSet ds = new GmlReader().doParseDataSet(
                new ByteArrayInputStream(gml.getBytes(StandardCharsets.UTF_8)), null);

        assertEquals(1, ds.getWays().size());
        Way building = ds.getWays().iterator().next();
        assertTrue(building.isClosed());
        assertEquals(4, building.getNodesCount());
        assertEquals(new LatLon(48.6, 7.8), building.getNode(1).getCoor());
        assertEquals(new LatLon(48.7, 7.8), building.getNode(2).getCoor());
    }

    /**
     * Test that features whose {@code gml:id} is passed as already known are left out.
     * @throws Exception in case of error
     */
    @Test
    void testSkipKnownFeatureIds() throws Exception {
        try (InputStream in = GmlReaderTest.class.getResourceAsStream("/wfs_gebaeudebauwerk_sample.gml")) {
            DataSet ds = GmlReader.parseDataSet(in, null, Collections.singleton("DENW00TEST000001"));
            List<String> ids = ds.getWays().stream().map(w -> w.get("gml:id")).collect(Collectors.toList());
            assertEquals(Collections.singletonList("DENW00TEST000002"), ids);
            // the skipped building's nodes aren't added either
            assertTrue(ds.getNodes().stream().allMatch(n -> !n.getReferrers().isEmpty()));
        }
    }
}
