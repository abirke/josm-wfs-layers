// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers;

import static org.openstreetmap.josm.tools.I18n.tr;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import org.openstreetmap.josm.actions.mapmode.MapMode;
import org.openstreetmap.josm.command.Command;
import org.openstreetmap.josm.data.Bounds;
import org.openstreetmap.josm.data.UndoRedoHandler;
import org.openstreetmap.josm.data.osm.BBox;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.Node;
import org.openstreetmap.josm.data.osm.Way;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.MapFrame;
import org.openstreetmap.josm.gui.MapView;
import org.openstreetmap.josm.gui.Notification;
import org.openstreetmap.josm.gui.layer.MapViewPaintable;
import org.openstreetmap.josm.gui.layer.OsmDataLayer;
import org.openstreetmap.josm.gui.util.KeyPressReleaseListener;
import org.openstreetmap.josm.tools.ImageProvider;
import org.openstreetmap.josm.tools.Shortcut;

/**
 * "Snap to reference" map mode: click a way in a locked WFS layer, then click an editable OSM
 * way - or press on the reference way, drag and release on the OSM way - and the OSM way is
 * reshaped onto the reference geometry. A mouse-driven front end for
 * {@link SnapToReferenceAction#buildSnapCommand(Way, Way)} that avoids needing to select the
 * two ways by hand across layers. Stays active after each snap, ready for the next pair.
 */
public class SnapToReferenceMode extends MapMode implements KeyPressReleaseListener, MapViewPaintable {

    /** How close (in screen pixels) a click has to be to a way to pick it. */
    private static final int PICK_TOLERANCE_PX = 10;
    /** Prefilter search radius (in screen pixels) before the precise per-segment distance check. */
    private static final int SEARCH_RADIUS_PX = 60;
    /** How far (in screen pixels) the mouse has to move while pressed to count as a drag, not a click. */
    private static final int DRAG_THRESHOLD_PX = 5;
    /** The rubber-band line while dragging; the same teal as the reference style (wfs_layers.mapcss). */
    private static final Color DRAG_LINE_COLOR = new Color(0x00, 0xb3, 0xb3);

    private Way pickedReferenceWay;
    /** Where the reference way was picked by the current mouse press, or {@code null} if it wasn't. */
    private Point pressPoint;
    /** Current mouse position while dragging from {@link #pressPoint}, or {@code null} if not dragging. */
    private Point dragPoint;

    /**
     * Constructs a new {@code SnapToReferenceMode}.
     */
    public SnapToReferenceMode() {
        super(tr("Snap to reference"), "snaptoreference",
                tr("Click (or drag from) a way in a WFS layer, then click (or release on) an OSM way "
                        + "to reshape it onto that geometry"),
                Shortcut.registerShortcut("mapmode:snaptoreference", tr("Mode: {0}", tr("Snap to reference")),
                        KeyEvent.VK_V, Shortcut.DIRECT),
                ImageProvider.getCursor("crosshair", null));
    }

    @Override
    public void enterMode() {
        super.enterMode();
        MapFrame map = MainApplication.getMap();
        map.mapView.addMouseListener(this);
        map.mapView.addMouseMotionListener(this);
        map.mapView.addTemporaryLayer(this);
        map.keyDetector.addKeyListener(this);
    }

    @Override
    public void exitMode() {
        super.exitMode();
        MapFrame map = MainApplication.getMap();
        map.mapView.removeMouseListener(this);
        map.mapView.removeMouseMotionListener(this);
        map.mapView.removeTemporaryLayer(this);
        map.keyDetector.removeKeyListener(this);
        clearPick();
    }

    @Override
    public String getModeHelpText() {
        if (pickedReferenceWay == null) {
            return tr("Click (or drag from) a way in a locked/read-only reference layer");
        }
        return dragPoint != null
                ? tr("Release on the OSM way to reshape onto it (Esc to cancel)")
                : tr("Now click the OSM way to reshape onto it (Esc to cancel)");
    }

    @Override
    public void mousePressed(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e) || !MainApplication.isDisplayingMapView()
                || pickedReferenceWay != null) {
            return; // with a way already picked, the press is the start of the second click
        }
        Way way = nearestWay(MainApplication.getMap().mapView, e.getPoint(), true);
        if (way == null) {
            new Notification(tr("No reference way found here - click closer to one"))
                    .setIcon(JOptionPane.WARNING_MESSAGE).show();
            return;
        }
        pickedReferenceWay = way;
        way.getDataSet().setSelected(way);
        pressPoint = e.getPoint();
        updateStatusLine();
    }

    @Override
    public void mouseDragged(MouseEvent e) {
        if (pressPoint == null || pickedReferenceWay == null) {
            return;
        }
        if (dragPoint == null && pressPoint.distance(e.getPoint()) < DRAG_THRESHOLD_PX) {
            return;
        }
        boolean dragStarted = dragPoint == null;
        dragPoint = e.getPoint();
        if (dragStarted) {
            updateStatusLine();
        }
        MainApplication.getMap().mapView.repaint();
    }

    @Override
    public void mouseReleased(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e) || !MainApplication.isDisplayingMapView()) {
            return;
        }
        boolean pickedByThisPress = pressPoint != null;
        boolean dragged = dragPoint != null;
        pressPoint = null;
        dragPoint = null;
        if (pickedReferenceWay != null && (dragged || !pickedByThisPress)) {
            // end of a drag, or the second click: this is where the OSM way should be
            matchOsmWayAt(e.getPoint());
            MainApplication.getMap().mapView.repaint();
        }
        updateStatusLine();
    }

    private void matchOsmWayAt(Point p) {
        Way osmWay = nearestWay(MainApplication.getMap().mapView, p, false);
        Way refWay = pickedReferenceWay;
        clearPick();
        if (osmWay == null) {
            new Notification(tr("No editable OSM way found here - click closer to one"))
                    .setIcon(JOptionPane.WARNING_MESSAGE).show();
            return;
        }
        Command cmd = SnapToReferenceAction.buildSnapCommand(osmWay, refWay);
        if (cmd != null) {
            UndoRedoHandler.getInstance().add(cmd, true);
            osmWay.getDataSet().setSelected(osmWay);
        }
    }

    @Override
    public void paint(Graphics2D g, MapView mv, Bounds bbox) {
        if (pressPoint == null || dragPoint == null) {
            return;
        }
        g.setColor(DRAG_LINE_COLOR);
        g.setStroke(new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 0, new float[] {6, 4}, 0));
        g.drawLine(pressPoint.x, pressPoint.y, dragPoint.x, dragPoint.y);
    }

    @Override
    public void doKeyPressed(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.VK_ESCAPE && pickedReferenceWay != null) {
            clearPick();
            MainApplication.getMap().mapView.repaint();
            updateStatusLine();
        }
    }

    @Override
    public void doKeyReleased(KeyEvent e) {
        // nothing to do
    }

    private void clearPick() {
        pressPoint = null;
        dragPoint = null;
        if (pickedReferenceWay != null) {
            pickedReferenceWay.getDataSet().clearSelection();
            pickedReferenceWay = null;
        }
    }

    /**
     * Finds the way closest to a screen point, within {@link #PICK_TOLERANCE_PX}.
     * @param mv the map view
     * @param p the screen point (as from a {@link MouseEvent})
     * @param reference {@code true} to search all locked (read-only reference) layers,
     *                  {@code false} to search the active editable layer only
     * @return the nearest way, or {@code null} if none is close enough
     */
    private static Way nearestWay(MapView mv, Point p, boolean reference) {
        Way best = null;
        double bestDist = Double.MAX_VALUE;
        for (DataSet ds : candidateDataSets(reference)) {
            for (Way w : ds.searchWays(searchArea(mv, p))) {
                if (w.isDeleted() || w.getNodesCount() < 2) {
                    continue;
                }
                double dist = distanceToWay(mv, p, w);
                if (dist < bestDist) {
                    bestDist = dist;
                    best = w;
                }
            }
        }
        return bestDist <= PICK_TOLERANCE_PX ? best : null;
    }

    private static List<DataSet> candidateDataSets(boolean reference) {
        List<DataSet> result = new ArrayList<>();
        if (reference) {
            for (OsmDataLayer layer : MainApplication.getLayerManager().getLayersOfType(OsmDataLayer.class)) {
                if (layer.isLocked()) {
                    result.add(layer.getDataSet());
                }
            }
        } else {
            DataSet active = MainApplication.getLayerManager().getActiveDataSet();
            if (active != null && !active.isLocked()) {
                result.add(active);
            }
        }
        return result;
    }

    private static BBox searchArea(MapView mv, Point p) {
        // Generous prefilter box; the precise per-segment pixel-distance check in distanceToWay()
        // below is what actually decides whether something got picked.
        return new BBox(
                mv.getLatLon(p.x - SEARCH_RADIUS_PX, p.y - SEARCH_RADIUS_PX),
                mv.getLatLon(p.x + SEARCH_RADIUS_PX, p.y + SEARCH_RADIUS_PX));
    }

    private static double distanceToWay(MapView mv, Point p, Way way) {
        double best = Double.MAX_VALUE;
        List<Node> nodes = way.getNodes();
        for (int i = 0; i + 1 < nodes.size(); i++) {
            Point2D a = mv.getPoint2D(nodes.get(i));
            Point2D b = mv.getPoint2D(nodes.get(i + 1));
            best = Math.min(best, distancePointToSegment(p.getX(), p.getY(), a.getX(), a.getY(), b.getX(), b.getY()));
        }
        return best;
    }

    /** Shortest distance from point {@code (px,py)} to the segment {@code (ax,ay)-(bx,by)}. */
    static double distancePointToSegment(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        double t = lenSq == 0 ? 0 : ((px - ax) * dx + (py - ay) * dy) / lenSq;
        t = Math.max(0, Math.min(1, t));
        double cx = ax + t * dx;
        double cy = ay + t * dy;
        return Math.hypot(px - cx, py - cy);
    }
}
