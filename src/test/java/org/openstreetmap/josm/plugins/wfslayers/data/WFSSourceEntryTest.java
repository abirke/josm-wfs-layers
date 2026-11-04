// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.openstreetmap.josm.data.Bounds;
import org.openstreetmap.josm.data.imagery.Shape;
import org.openstreetmap.josm.data.sources.SourceBounds;

import org.junit.jupiter.api.Test;

/**
 * Unit tests of {@link WFSSourceEntry}.
 */
class WFSSourceEntryTest {

    /** A source with data in a triangle over the south-west half of 50-52°N, 6-9°E. */
    private static WFSSourceEntry triangleSource() {
        SourceBounds bounds = new SourceBounds("50.0,6.0,52.0,9.0", ",");
        bounds.addShape(new Shape("50.0,6.0,52.0,6.0,50.0,9.0", ","));
        WFSSourceEntry source = new WFSSourceEntry("test", "https://example.org/wfs", "x:y", "urn:ogc:def:crs:EPSG::4326");
        source.setBounds(bounds);
        return source;
    }

    @Test
    void testCoversAreaInShape() {
        assertTrue(triangleSource().covers(new Bounds(50.1, 6.1, 50.11, 6.11)));
    }

    @Test
    void testCoversAreaOverlappingShapeEdge() {
        // Around (51, 7.5), on the triangle's long edge
        assertTrue(triangleSource().covers(new Bounds(50.95, 7.45, 51.05, 7.55)));
    }

    @Test
    void testDoesNotCoverAreaInBoxOutsideShape() {
        assertFalse(triangleSource().covers(new Bounds(51.8, 8.8, 51.81, 8.81)));
    }

    @Test
    void testDoesNotCoverAreaOutsideBox() {
        assertFalse(triangleSource().covers(new Bounds(48.1, 11.5, 48.11, 11.51)));
    }

    @Test
    void testUnboundedSourceCoversEverything() {
        WFSSourceEntry source = new WFSSourceEntry("test", "https://example.org/wfs", "x:y", "urn:ogc:def:crs:EPSG::4326");
        assertTrue(source.covers(new Bounds(-34.0, 18.4, -33.9, 18.5)));
    }

    @Test
    void testUrlWithoutQueryIsUnchanged() {
        assertEquals("https://example.org/wfs", WFSSourceEntry.toBaseUrl("https://example.org/wfs"));
    }

    @Test
    void testPastedGetCapabilitiesUrlIsStripped() {
        assertEquals("https://data.geopf.fr/wfs/ows", WFSSourceEntry.toBaseUrl(
                "https://data.geopf.fr/wfs/ows?SERVICE=WFS&VERSION=2.0.0&REQUEST=GetCapabilities"));
    }

    @Test
    void testNonWfsParametersAreKept() {
        assertEquals("https://example.org/wfs?apikey=abc&map=buildings", WFSSourceEntry.toBaseUrl(
                "https://example.org/wfs?service=WFS&apikey=abc&typeNames=x:y&map=buildings&bbox=1,2,3,4"));
    }
}
