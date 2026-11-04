// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers;

import java.awt.EventQueue;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import javax.swing.SwingUtilities;

import org.openstreetmap.josm.actions.mapmode.SelectAction;
import org.openstreetmap.josm.command.Command;
import org.openstreetmap.josm.command.MoveCommand;
import org.openstreetmap.josm.command.SequenceCommand;
import org.openstreetmap.josm.data.UndoRedoHandler;
import org.openstreetmap.josm.data.coor.EastNorth;
import org.openstreetmap.josm.data.osm.BBox;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.Node;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.MapFrame;
import org.openstreetmap.josm.gui.MapView;
import org.openstreetmap.josm.gui.layer.OsmDataLayer;

/**
 * Snaps a node dragged with the core "select" map mode onto nodes of the locked WFS
 * layers: while the drag is in progress, a node that comes within {@link #SNAP_TOLERANCE_PX} screen
 * pixels of a reference node jumps onto it (and follows it exactly, until the drag moves out of
 * range again). This gives editing by hand the same corner-precision {@link SnapToReferenceMode}
 * has, but node by node.
 * <p>
 * The core {@link SelectAction} has no hook for this, so this listener piggybacks on the drag it
 * performs: it looks at the {@link MoveCommand} the drag put on the undo stack (created once, then
 * mutated on every {@code mouseDragged}) and applies the snap as an extra {@link MoveCommand#moveAgain}
 * displacement on that same command. The whole drag - snapping included - stays a single undo step,
 * and a continued drag that leaves the snap range simply overwrites the correction again.
 * <p>
 * Only moves of a single node are snapped: a {@link MoveCommand} shifts all its nodes by the same
 * vector, so "snapping" one of many dragged nodes would have to distort the selection instead.
 * Arrow-key moves (a fresh command per key press, no mouse drag) are not snapped either.
 */
public class ReferenceNodeSnapper extends MouseAdapter {

    /** How close (in screen pixels) a dragged node has to come to a reference node to snap onto it. */
    static final int SNAP_TOLERANCE_PX = 10;
    /** Prefilter search radius (in screen pixels) around the dragged node before the exact check. */
    private static final int SEARCH_RADIUS_PX = 30;

    /**
     * The drag's {@link MoveCommand} (possibly a stale one from an earlier drag, still on the undo
     * stack) as it was last seen, together with the then-current position of its node. A snap pass
     * only acts when this changed since the previous look - a command that neither was (re)created
     * nor moved the node means nothing is being dragged, and snapping then would teleport a node
     * the user merely clicked or wiggled below the core drag threshold.
     */
    private Command lastSeenCommand;
    private EastNorth lastSeenEn;
    /** Whether a snap pass is already queued for the current drag event. */
    private boolean snapPassQueued;

    @Override
    public void mousePressed(MouseEvent e) {
        // Seed the "nothing changed yet" fingerprint for the press-to-be-drag, so that the first
        // pass doesn't mistake a stale command from an earlier drag for an ongoing one.
        if (SwingUtilities.isLeftMouseButton(e)) {
            MoveCommand cmd = currentMoveCommand();
            Collection<Node> nodes = cmd != null ? cmd.getParticipatingPrimitives() : null;
            if (cmd != null && nodes.size() == 1) {
                lastSeenCommand = cmd;
                lastSeenEn = nodes.iterator().next().getEastNorth();
            } else {
                lastSeenCommand = null;
                lastSeenEn = null;
            }
        }
    }

    @Override
    public void mouseDragged(MouseEvent e) {
        if ((e.getModifiersEx() & InputEvent.BUTTON1_DOWN_MASK) == 0
                || !MainApplication.isDisplayingMapView()
                || !(MainApplication.getMap().mapMode instanceof SelectAction)) {
            return;
        }
        if (snapPassQueued) {
            return;
        }
        snapPassQueued = true;
        // Core re-registers SelectAction's mouse listeners every time its mode is entered, so this
        // listener may be called before or after SelectAction for the same event. Scheduling the
        // pass instead of acting inline guarantees it runs after SelectAction has processed (and
        // applied the new displacement of) the very event that triggered it, whichever the order.
        EventQueue.invokeLater(() -> {
            snapPassQueued = false;
            snapDraggedNode();
        });
    }

    /**
     * Moves the currently dragged node onto the nearest reference node within
     * {@link #SNAP_TOLERANCE_PX}, if any. Runs once per drag event, after the core move was applied.
     */
    private void snapDraggedNode() {
        if (!MainApplication.isDisplayingMapView()
                || !(MainApplication.getMap().mapMode instanceof SelectAction)) {
            return; // the mode changed between the drag event and this pass
        }
        MapFrame map = MainApplication.getMap();
        MapView mv = map.mapView;
        MoveCommand cmd = currentMoveCommand();
        if (cmd == null) {
            return;
        }
        Collection<Node> nodes = cmd.getParticipatingPrimitives();
        if (nodes.size() != 1) {
            return;
        }
        Node moved = nodes.iterator().next();
        EastNorth movedEn = moved.getEastNorth();
        if (movedEn == null || (cmd == lastSeenCommand && movedEn.equals(lastSeenEn))) {
            return; // the drag hasn't (re)created or moved anything since the last look
        }
        lastSeenCommand = cmd;
        lastSeenEn = movedEn;
        DataSet ds = moved.getDataSet();
        if (ds == null || ds.isLocked()) {
            return;
        }
        EastNorth correction = snapCorrection(movedEn,
                nearbyReferenceNodePositions(mv, moved), toleranceInEastNorth(mv, moved));
        if (correction != null) {
            ds.update(() -> cmd.moveAgain(correction.getX(), correction.getY()));
            lastSeenEn = moved.getEastNorth();
            mv.repaint();
        }
    }

    /**
     * Returns the displacement that lands {@code movedEn} exactly on the nearest of
     * {@code candidates} that is within {@code maxDistance}, or {@code null} if none is.
     * @param movedEn the current position of the dragged node
     * @param candidates the positions of the candidate reference nodes
     * @param maxDistance the snap distance, in the same (EastNorth) units
     * @return the correction vector, or {@code null} if nothing to snap to
     */
    static EastNorth snapCorrection(EastNorth movedEn, List<EastNorth> candidates, double maxDistance) {
        EastNorth best = null;
        double bestDist = maxDistance;
        for (EastNorth en : candidates) {
            double dist = movedEn.distance(en);
            if (dist <= bestDist) {
                bestDist = dist;
                best = en;
            }
        }
        return best != null ? best.subtract(movedEn) : null;
    }

    /**
     * Returns the positions of the reference-layer nodes near the given node, from all locked
     * (WFS) layers that are currently shown.
     */
    private static List<EastNorth> nearbyReferenceNodePositions(MapView mv, Node moved) {
        Point2D p = mv.getPoint2D(moved);
        // Generous prefilter box; the exact distance check in snapCorrection() is what decides.
        BBox searchArea = new BBox(
                mv.getLatLon(p.getX() - SEARCH_RADIUS_PX, p.getY() - SEARCH_RADIUS_PX),
                mv.getLatLon(p.getX() + SEARCH_RADIUS_PX, p.getY() + SEARCH_RADIUS_PX));
        List<EastNorth> result = new ArrayList<>();
        for (DataSet ds : referenceDataSets()) {
            for (Node n : ds.searchNodes(searchArea)) {
                if (!n.isDeleted() && n.getEastNorth() != null) {
                    result.add(n.getEastNorth());
                }
            }
        }
        return result;
    }

    /** The snap distance expressed in EastNorth units at the current zoom, for exact distance checks. */
    private static double toleranceInEastNorth(MapView mv, Node moved) {
        Point2D p = mv.getPoint2D(moved);
        return moved.getEastNorth().distance(
                mv.getEastNorth((int) (p.getX() + SNAP_TOLERANCE_PX), (int) p.getY()));
    }

    private static List<DataSet> referenceDataSets() {
        List<DataSet> result = new ArrayList<>();
        for (OsmDataLayer layer : MainApplication.getLayerManager().getLayersOfType(OsmDataLayer.class)) {
            if (layer.isLocked() && layer.isVisible()) {
                result.add(layer.getDataSet());
            }
        }
        return result;
    }

    /**
     * Returns the last command on the undo stack if it is (or ends with) a {@link MoveCommand} -
     * the command the core drag is creating or mutating - else {@code null}.
     */
    private static MoveCommand currentMoveCommand() {
        Command last = UndoRedoHandler.getInstance().getLastCommand();
        if (last instanceof SequenceCommand) {
            last = ((SequenceCommand) last).getLastCommand();
        }
        return last instanceof MoveCommand ? (MoveCommand) last : null;
    }
}
