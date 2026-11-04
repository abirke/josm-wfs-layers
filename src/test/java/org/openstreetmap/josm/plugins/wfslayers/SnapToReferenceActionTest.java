// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.openstreetmap.josm.command.Command;
import org.openstreetmap.josm.data.coor.LatLon;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.Node;
import org.openstreetmap.josm.data.osm.Way;
import org.openstreetmap.josm.plugins.wfslayers.testutils.MinimalPreferences;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Unit tests of {@link SnapToReferenceAction#buildSnapCommand(Way, Way)}: the pure
 * geometry-reshaping logic, independent of the JOSM GUI/layer manager (which
 * {@link SnapToReferenceAction#actionPerformed} needs to pick the two selected ways -
 * exercising that part needs the fuller JOSM test harness and isn't covered here).
 */
@ExtendWith(MinimalPreferences.class)
class SnapToReferenceActionTest {

    /** Roughly 11 m in latitude (and ~7 m in longitude at this latitude). */
    private static final double U = 0.0001;
    private static final double BASE_LAT = 51.66;
    private static final double BASE_LON = 8.77;

    /** A closed way through the given points, given as (lat, lon) pairs in units of {@link #U}. */
    private static Way closedWay(DataSet ds, double... latLonPairs) {
        Way way = new Way();
        ds.addPrimitive(way);
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < latLonPairs.length; i += 2) {
            Node n = new Node(at(latLonPairs[i], latLonPairs[i + 1]));
            ds.addPrimitive(n);
            nodes.add(n);
        }
        nodes.add(nodes.get(0));
        way.setNodes(nodes);
        return way;
    }

    private static LatLon at(double lat, double lon) {
        return new LatLon(BASE_LAT + lat * U, BASE_LON + lon * U);
    }

    private static void match(Way osmWay, Way refWay) {
        Command cmd = SnapToReferenceAction.buildSnapCommand(osmWay, refWay);
        assertNotNull(cmd);
        assertTrue(cmd.executeCommand());
    }

    @Test
    void testSameNodeCountReusesNearestNodes() {
        DataSet osmDs = new DataSet();
        Way osmWay = closedWay(osmDs, 0, 0, 0, 1, 1, 1, 1, 0);
        osmWay.put("building", "yes");
        List<Node> original = new ArrayList<>(osmWay.getNodes());

        // Same square shifted ~1 m, but its ring starts at a different corner (the OSM way's 3rd).
        Way refWay = closedWay(new DataSet(), 1.1, 1.1, 1.1, 0.1, 0.1, 0.1, 0.1, 1.1);
        match(osmWay, refWay);

        assertEquals(5, osmWay.getNodesCount());
        assertSame(original.get(2), osmWay.getNode(0));
        assertSame(original.get(3), osmWay.getNode(1));
        assertSame(original.get(0), osmWay.getNode(2));
        assertSame(original.get(1), osmWay.getNode(3));
        assertCoorEquals(at(1.1, 1.1), osmWay.getNode(0).getCoor());
        assertCoorEquals(at(0.1, 0.1), osmWay.getNode(2).getCoor());
        assertEquals("yes", osmWay.get("building"));
    }

    @Test
    void testMoreReferenceNodesAddsNewOnes() {
        DataSet osmDs = new DataSet();
        Way osmWay = closedWay(osmDs, 0, 0, 0, 1, 1, 1, 1, 0);
        List<Node> original = new ArrayList<>(osmWay.getNodes());

        Way refWay = closedWay(new DataSet(), 0, 0, 0, 1, 0.5, 1.5, 1, 1, 1, 0);
        match(osmWay, refWay);

        assertEquals(6, osmWay.getNodesCount()); // 5 distinct ring nodes + closing node
        assertCoorEquals(at(0.5, 1.5), osmWay.getNode(2).getCoor());
        assertTrue(osmWay.getNode(2).isNew());
        for (Node n : original) {
            assertTrue(osmWay.containsNode(n));
        }
    }

    @Test
    void testFewerReferenceNodesDropsUnusedPlainNode() {
        DataSet osmDs = new DataSet();
        Way osmWay = closedWay(osmDs, 0, 0, 0, 1, 0.5, 1.5, 1, 1, 1, 0);
        Node bulge = osmWay.getNode(2);

        Way refWay = closedWay(new DataSet(), 0, 0, 0, 1, 1, 1, 1, 0);
        match(osmWay, refWay);

        assertEquals(5, osmWay.getNodesCount());
        assertFalse(osmWay.containsNode(bulge));
        assertTrue(bulge.isDeleted());
    }

    @Test
    void testTaggedMidWallNodeIsKeptOnNewOutline() {
        DataSet osmDs = new DataSet();
        // An entrance halfway along the wall between the 1st and 2nd corner.
        Way osmWay = closedWay(osmDs, 0, 0, 0, 0.5, 0, 1, 1, 1, 1, 0);
        Node entrance = osmWay.getNode(1);
        entrance.put("entrance", "main");

        // Same building, its south wall ~1 m further south.
        Way refWay = closedWay(new DataSet(), -0.1, 0, -0.1, 1, 1, 1, 1, 0);
        match(osmWay, refWay);

        assertFalse(entrance.isDeleted());
        assertEquals("main", entrance.get("entrance"));
        assertEquals(6, osmWay.getNodesCount());
        assertSame(entrance, osmWay.getNode(1)); // still between the same two corners
        assertCoorEquals(at(-0.1, 0.5), entrance.getCoor());
    }

    @Test
    void testSharedNodeFarFromCornersStaysConnected() {
        DataSet osmDs = new DataSet();
        Way osmWay = closedWay(osmDs, 0, 0, 0, 1, 0.5, 1, 1, 1, 1, 0);
        // A neighbor's wall meets this building's east wall halfway along.
        Node junction = osmWay.getNode(2);
        Node outside = new Node(at(0.5, 2));
        osmDs.addPrimitive(outside);
        Way neighbor = new Way();
        osmDs.addPrimitive(neighbor);
        neighbor.setNodes(Arrays.asList(junction, outside));

        Way refWay = closedWay(new DataSet(), 0, 0, 0, 1.1, 1, 1.1, 1, 0);
        match(osmWay, refWay);

        assertFalse(junction.isDeleted());
        assertTrue(osmWay.containsNode(junction));
        assertTrue(neighbor.containsNode(junction));
        assertCoorEquals(at(0.5, 1.1), junction.getCoor());
    }

    @Test
    void testEmptyReferenceWayYieldsNoCommand() {
        DataSet osmDs = new DataSet();
        Way osmWay = closedWay(osmDs, 0, 0, 0, 1, 1, 1, 1, 0);

        Way refWay = new Way();
        new DataSet().addPrimitive(refWay);

        assertNull(SnapToReferenceAction.buildSnapCommand(osmWay, refWay));
    }

    /**
     * Coordinates round-trip through a projection (LatLon -&gt; EastNorth -&gt; LatLon) when a
     * node is moved, which loses a little precision - compare with tolerance rather than exactly.
     */
    private static void assertCoorEquals(LatLon expected, LatLon actual) {
        assertEquals(expected.lat(), actual.lat(), 1e-7, "lat");
        assertEquals(expected.lon(), actual.lon(), 1e-7, "lon");
    }
}
