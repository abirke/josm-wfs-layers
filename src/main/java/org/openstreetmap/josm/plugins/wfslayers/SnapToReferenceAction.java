// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers;

import static org.openstreetmap.josm.tools.I18n.tr;

import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.swing.JOptionPane;

import org.openstreetmap.josm.actions.JosmAction;
import org.openstreetmap.josm.actions.MergeNodesAction;
import org.openstreetmap.josm.command.AddCommand;
import org.openstreetmap.josm.command.ChangeNodesCommand;
import org.openstreetmap.josm.command.Command;
import org.openstreetmap.josm.command.DeleteCommand;
import org.openstreetmap.josm.command.MoveCommand;
import org.openstreetmap.josm.command.SequenceCommand;
import org.openstreetmap.josm.data.UndoRedoHandler;
import org.openstreetmap.josm.data.coor.EastNorth;
import org.openstreetmap.josm.data.coor.LatLon;
import org.openstreetmap.josm.data.osm.BBox;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.Node;
import org.openstreetmap.josm.data.osm.Way;
import org.openstreetmap.josm.data.projection.Projection;
import org.openstreetmap.josm.data.projection.ProjectionRegistry;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.layer.OsmDataLayer;

/**
 * Reshapes a selected OSM way onto the geometry of a selected way in a locked reference layer
 * (e.g. one imported via {@link org.openstreetmap.josm.plugins.wfslayers.io.GmlReader}),
 * keeping the OSM way's id/tags/history. The reference way is only ever read from - it lives in
 * a locked {@link DataSet}, so any attempt to modify it would be rejected by core anyway.
 * <p>
 * Selection model: pick the OSM way in its own (active, editable) layer, then pick the reference
 * way in its (locked) layer. Switching the active layer never clears the other layer's own
 * selection, so both stay selected at once - no live cross-layer snapping is needed.
 */
public class SnapToReferenceAction extends JosmAction {

    /** Nodes closer together than this (in meters) are considered the same point when merging. */
    private static final double COINCIDENT_NODE_TOLERANCE_M = 0.02;
    /** Degrees roughly corresponding to {@link #COINCIDENT_NODE_TOLERANCE_M}, for the bbox search. */
    private static final double COINCIDENT_NODE_TOLERANCE_DEG = 0.0000005;
    /**
     * Tagged or shared nodes are only reused as a reference corner if they're at most this far
     * (in meters) from it - farther away, they're more likely a mid-wall node (an entrance, a
     * neighbor's wall meeting this one) than a corner that is just traced a little off.
     */
    private static final double PINNED_REUSE_DISTANCE_M = 3.0;

    /**
     * Constructs a new {@code SnapToReferenceAction}.
     */
    public SnapToReferenceAction() {
        super(tr("Snap to reference"), (String) null,
                tr("Reshape the selected way onto the selected reference way''s geometry"),
                null, true, "snap_to_reference", true);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        if (!isEnabled()) {
            return;
        }
        DataSet activeDs = MainApplication.getLayerManager().getActiveDataSet();
        Way osmWay = activeDs != null ? soleSelectedWay(activeDs) : null;
        Way refWay = soleSelectedReferenceWay();

        if (osmWay == null || refWay == null) {
            JOptionPane.showMessageDialog(MainApplication.getMainFrame(),
                    tr("Select exactly one way in the active (editable) layer, and exactly one way "
                            + "in a locked reference layer, then try again."),
                    tr("Snap to reference"), JOptionPane.WARNING_MESSAGE);
            return;
        }

        Command cmd = buildSnapCommand(osmWay, refWay);
        if (cmd != null) {
            UndoRedoHandler.getInstance().add(cmd, true);
        }
    }

    private static Way soleSelectedWay(DataSet ds) {
        Collection<Way> selected = ds.getSelectedWays();
        return selected.size() == 1 ? selected.iterator().next() : null;
    }

    /**
     * Finds the one selected way across all open, locked (read-only reference) layers.
     * @return the selected reference way, or {@code null} if there isn't exactly one
     */
    private static Way soleSelectedReferenceWay() {
        Way found = null;
        for (OsmDataLayer layer : MainApplication.getLayerManager().getLayersOfType(OsmDataLayer.class)) {
            if (!layer.isLocked()) {
                continue;
            }
            for (Way w : layer.getDataSet().getSelectedWays()) {
                if (found != null) {
                    return null; // more than one reference way selected
                }
                found = w;
            }
        }
        return found;
    }

    /**
     * Builds the command that reshapes {@code osmWay} onto {@code refWay}'s geometry, keeping the
     * way's tags/id/history and reusing as many of its nodes (ids) as possible:
     * <ul>
     * <li>each reference corner gets the nearest still-unused OSM node, closest pairs first - so
     *     nodes only move a short way and keep their place on the outline;</li>
     * <li>"pinned" nodes - tagged ones (e.g. entrances) or ones also used by another way or a
     *     relation - are only reused as a corner within {@link #PINNED_REUSE_DISTANCE_M}; otherwise
     *     they're kept in the way, moved onto the nearest point of the new outline;</li>
     * <li>reference corners left over get new nodes; plain OSM nodes left over are deleted.</li>
     * </ul>
     * @param osmWay the way to modify; must belong to an unlocked (editable) dataset
     * @param refWay the way to read geometry from; never modified
     * @return the command to run, or {@code null} if there is nothing to do
     */
    static Command buildSnapCommand(Way osmWay, Way refWay) {
        List<Node> oldNodes = new ArrayList<>(new LinkedHashSet<>(independentNodes(osmWay)));
        List<LatLon> newPositions = independentPositions(refWay);
        if (newPositions.isEmpty()) {
            return null;
        }
        boolean closed = osmWay.isClosed();

        List<Command> cmds = new ArrayList<>();
        Node[] cornerNodes = assignNodesToCorners(osmWay, oldNodes, newPositions);
        Set<Node> reused = new HashSet<>();
        for (int i = 0; i < cornerNodes.length; i++) {
            Node n = cornerNodes[i];
            if (n == null) {
                n = new Node(newPositions.get(i));
                cmds.add(new AddCommand(osmWay.getDataSet(), n));
                cornerNodes[i] = n;
            } else {
                reused.add(n);
                moveIfNeeded(n, newPositions.get(i), cmds);
            }
        }

        // Left-over nodes: pinned ones are snapped onto the new outline (keeping their tags and
        // connections), plain ones are dropped.
        List<List<Snap>> snapsBySegment = new ArrayList<>();
        int segmentCount = closed ? newPositions.size() : newPositions.size() - 1;
        for (int i = 0; i < newPositions.size(); i++) {
            snapsBySegment.add(new ArrayList<>());
        }
        for (Node n : oldNodes) {
            if (reused.contains(n)) {
                continue;
            }
            if (isPinned(n, osmWay)) {
                if (segmentCount > 0) {
                    Snap snap = nearestPointOnOutline(n, newPositions, segmentCount);
                    snapsBySegment.get(snap.segment).add(snap);
                    moveIfNeeded(n, snap.position, cmds);
                }
            } else {
                cmds.add(new DeleteCommand(osmWay.getDataSet(), n));
            }
        }

        List<Node> finalNodes = new ArrayList<>();
        for (int i = 0; i < cornerNodes.length; i++) {
            finalNodes.add(cornerNodes[i]);
            List<Snap> snaps = snapsBySegment.get(i);
            snaps.sort(Comparator.comparingDouble(snap -> snap.offset));
            for (Snap snap : snaps) {
                finalNodes.add(snap.node);
            }
        }
        if (closed && finalNodes.size() > 1) {
            finalNodes.add(finalNodes.get(0));
        }
        if (!finalNodes.equals(osmWay.getNodes())) {
            cmds.add(new ChangeNodesCommand(osmWay, finalNodes));
        }

        // Merge the way's (possibly moved/new) end points onto any coincident node already in
        // the dataset elsewhere, e.g. where the matched building touches a neighboring one.
        if (!closed) {
            mergeIfCoincident(finalNodes.get(0), osmWay, cmds);
            mergeIfCoincident(finalNodes.get(finalNodes.size() - 1), osmWay, cmds);
        }

        return cmds.isEmpty() ? null : new SequenceCommand(tr("Snap to reference"), cmds);
    }

    /**
     * Greedily pairs reference corners with OSM nodes, closest pairs first.
     * @return for each corner (by index), the OSM node to reuse there, or {@code null} for none
     */
    private static Node[] assignNodesToCorners(Way osmWay, List<Node> oldNodes, List<LatLon> corners) {
        List<double[]> pairs = new ArrayList<>(); // {distance, node index, corner index}
        for (int n = 0; n < oldNodes.size(); n++) {
            boolean pinned = isPinned(oldNodes.get(n), osmWay);
            for (int c = 0; c < corners.size(); c++) {
                double dist = oldNodes.get(n).greatCircleDistance(corners.get(c));
                if (!pinned || dist <= PINNED_REUSE_DISTANCE_M) {
                    pairs.add(new double[] {dist, n, c});
                }
            }
        }
        pairs.sort(Comparator.comparingDouble(pair -> pair[0]));

        Node[] result = new Node[corners.size()];
        boolean[] nodeUsed = new boolean[oldNodes.size()];
        for (double[] pair : pairs) {
            int n = (int) pair[1];
            int c = (int) pair[2];
            if (!nodeUsed[n] && result[c] == null) {
                nodeUsed[n] = true;
                result[c] = oldNodes.get(n);
            }
        }
        return result;
    }

    /** Whether a node carries meaning beyond this way's shape: tags, or use by other primitives. */
    private static boolean isPinned(Node n, Way osmWay) {
        return n.isTagged() || n.getReferrers().stream().anyMatch(r -> r != osmWay);
    }

    private static void moveIfNeeded(Node n, LatLon target, List<Command> cmds) {
        if (!n.equalsEpsilon(target)) {
            cmds.add(new MoveCommand(n, target));
        }
    }

    /** Where a left-over node lands on the new outline. */
    private static final class Snap {
        final Node node;
        /** Index of the outline segment (starting at that corner) the node lands on. */
        final int segment;
        /** Position along that segment, 0..1, to order several nodes on the same segment. */
        final double offset;
        final LatLon position;

        Snap(Node node, int segment, double offset, LatLon position) {
            this.node = node;
            this.segment = segment;
            this.offset = offset;
            this.position = position;
        }
    }

    private static Snap nearestPointOnOutline(Node n, List<LatLon> corners, int segmentCount) {
        Projection proj = ProjectionRegistry.getProjection();
        EastNorth p = n.getEastNorth();
        Snap best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int i = 0; i < segmentCount; i++) {
            EastNorth a = proj.latlon2eastNorth(corners.get(i));
            EastNorth b = proj.latlon2eastNorth(corners.get((i + 1) % corners.size()));
            double dx = b.east() - a.east();
            double dy = b.north() - a.north();
            double lenSq = dx * dx + dy * dy;
            double t = lenSq == 0 ? 0 : ((p.east() - a.east()) * dx + (p.north() - a.north()) * dy) / lenSq;
            t = Math.max(0, Math.min(1, t));
            EastNorth onSegment = new EastNorth(a.east() + t * dx, a.north() + t * dy);
            double distSq = p.distanceSq(onSegment);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = new Snap(n, i, t, proj.eastNorth2latlon(onSegment));
            }
        }
        return best;
    }

    private static void mergeIfCoincident(Node n, Way osmWay, List<Command> cmds) {
        LatLon pos = n.getCoor();
        BBox searchArea = new BBox(
                new LatLon(pos.lat() - COINCIDENT_NODE_TOLERANCE_DEG, pos.lon() - COINCIDENT_NODE_TOLERANCE_DEG),
                new LatLon(pos.lat() + COINCIDENT_NODE_TOLERANCE_DEG, pos.lon() + COINCIDENT_NODE_TOLERANCE_DEG));
        for (Node other : osmWay.getDataSet().searchNodes(searchArea)) {
            if (other != n && !other.isDeleted() && n.greatCircleDistance(other) < COINCIDENT_NODE_TOLERANCE_M) {
                Command merge = MergeNodesAction.mergeNodes(Collections.singleton(n), other);
                if (merge != null) {
                    cmds.add(merge);
                }
                return;
            }
        }
    }

    /** The way's nodes, with the duplicate closing node of a closed way dropped. */
    private static List<Node> independentNodes(Way way) {
        List<Node> nodes = way.getNodes();
        return way.isClosed() && !nodes.isEmpty() ? nodes.subList(0, nodes.size() - 1) : nodes;
    }

    private static List<LatLon> independentPositions(Way way) {
        List<Node> nodes = independentNodes(way);
        List<LatLon> result = new ArrayList<>(nodes.size());
        for (Node n : nodes) {
            result.add(n.getCoor());
        }
        return result;
    }

    @Override
    protected void updateEnabledState() {
        setEnabled(MainApplication.isDisplayingMapView());
    }
}
