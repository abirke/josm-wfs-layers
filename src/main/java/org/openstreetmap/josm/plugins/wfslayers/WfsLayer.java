// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers;

import static org.openstreetmap.josm.tools.I18n.tr;

import java.awt.Component;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JOptionPane;
import javax.swing.Timer;

import org.openstreetmap.josm.data.Bounds;
import org.openstreetmap.josm.data.DataSource;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.OsmPrimitive;
import org.openstreetmap.josm.data.osm.UploadPolicy;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.MapView;
import org.openstreetmap.josm.gui.NavigatableComponent;
import org.openstreetmap.josm.gui.Notification;
import org.openstreetmap.josm.gui.layer.Layer;
import org.openstreetmap.josm.gui.layer.OsmDataLayer;
import org.openstreetmap.josm.gui.progress.NullProgressMonitor;
import org.openstreetmap.josm.gui.util.GuiHelper;
import org.openstreetmap.josm.io.OsmTransferException;
import org.openstreetmap.josm.plugins.wfslayers.data.WFSSourceEntry;
import org.openstreetmap.josm.plugins.wfslayers.io.GmlServerReader;
import org.openstreetmap.josm.spi.preferences.Config;
import org.openstreetmap.josm.tools.Logging;
import org.openstreetmap.josm.tools.Utils;

/**
 * A locked, read-only layer of WFS data that - like an imagery layer - keeps loading
 * the data for whatever part of the map is in view (unless switched off in its context menu).
 * <p>
 * The map is split into a fixed grid of {@link #TILE_SIZE_DEG} tiles; each tile is requested once
 * per layer, in the background, one at a time, starting closest to the view center. Below
 * {@link #getMinZoom() the minimum zoom level} nothing is loaded, to keep a zoomed-out view of a
 * city from requesting hundreds of thousands of features. Features straddling tile edges come back
 * in several responses and are kept only once, by their {@code gml:id}. Tiles outside the source's
 * {@link WFSSourceEntry#getBounds() bounds} aren't requested at all.
 */
public class WfsLayer extends OsmDataLayer implements NavigatableComponent.ZoomChangeListener {

    /** Edge length of a grid tile, in degrees (about 1.1 km north-south, 0.7 km east-west in Germany). */
    static final double TILE_SIZE_DEG = 0.01;
    /** How long the view has to stay still (in ms) before the newly visible tiles are requested. */
    private static final int SETTLE_DELAY_MS = 500;
    /** Shortest time (in ms) between two download error notifications, so a failing server doesn't flood the screen. */
    private static final long ERROR_NOTIFICATION_INTERVAL_MS = 30_000;
    /** Preference key for the minimum zoom level (as in tile-based imagery) for automatic loading. */
    private static final String PREF_MIN_ZOOM = "wfslayers.autoload.minzoom";
    private static final int DEFAULT_MIN_ZOOM = 16;

    private final WFSSourceEntry source;
    private boolean autoLoad = true;
    /** Tiles already loaded or queued, as {@link #tileKey(int, int)} values. */
    private final Set<Long> requestedTiles = ConcurrentHashMap.newKeySet();
    /** {@code gml:id}s of the features in this layer. Only written by {@link #loader}, one download at a time. */
    private final Set<String> loadedFeatureIds = ConcurrentHashMap.newKeySet();
    private final ExecutorService loader;
    private final Timer settleTimer;
    /** The visible area as of the last pan/zoom, to skip queued tiles that scrolled out of view meanwhile. */
    private volatile Bounds currentView;
    private volatile boolean destroyed;
    private boolean zoomHintShown;
    private long lastErrorNotification;

    /**
     * Constructs a new, empty {@code WfsLayer}. Call {@link #loadView(boolean)} to start loading.
     * @param source the WFS source to load from
     * @param name the layer name
     */
    public WfsLayer(WFSSourceEntry source, String name) {
        super(newReferenceDataSet(), name, null);
        this.source = source;
        this.loader = Executors.newSingleThreadExecutor(Utils.newThreadFactory("wfslayers-loader-%d", Thread.NORM_PRIORITY));
        this.settleTimer = new Timer(SETTLE_DELAY_MS, e -> loadView(false));
        settleTimer.setRepeats(false);
        NavigatableComponent.addZoomChangeListener(this);
    }

    private static DataSet newReferenceDataSet() {
        DataSet ds = new DataSet();
        ds.setUploadPolicy(UploadPolicy.DISCOURAGED);
        // Locked: read-only reference data - also how the matching tools recognize a reference layer.
        ds.lock();
        return ds;
    }

    /**
     * Gets the WFS source this layer loads from.
     * @return the source
     */
    public WFSSourceEntry getSource() {
        return source;
    }

    /**
     * Gets the minimum zoom level (as in tile-based imagery: 0 = whole world, 18 = a few streets)
     * at which data is loaded automatically.
     * @return the minimum zoom level
     */
    public static int getMinZoom() {
        return Config.getPref().getInt(PREF_MIN_ZOOM, DEFAULT_MIN_ZOOM);
    }

    @Override
    public void zoomChanged() {
        // Called for pans too, not just zooms.
        if (autoLoad && !destroyed) {
            settleTimer.restart();
        }
    }

    /**
     * Requests the not-yet-loaded tiles of the current view, if zoomed in far enough.
     * @param explicit {@code true} if the user explicitly asked for a download: then, if zoomed out
     *                 too far for tiles, the whole view is requested at once instead of nothing
     */
    public void loadView(boolean explicit) {
        if (destroyed || !MainApplication.isDisplayingMapView() || (!explicit && !isVisible())) {
            return;
        }
        MapView mv = MainApplication.getMap().mapView;
        Bounds view = mv.getLatLonBounds(mv.getBounds());
        currentView = view;
        if (zoomLevel(view.getMaxLon() - view.getMinLon(), mv.getWidth()) < getMinZoom()) {
            if (explicit && source.covers(view)) {
                loader.submit(() -> download(view, new ArrayList<>()));
            } else if (!zoomHintShown) {
                zoomHintShown = true;
                new Notification(tr("Zoom in further to load more data into ''{0}''", getName()))
                        .setIcon(JOptionPane.INFORMATION_MESSAGE).show();
            }
            return;
        }
        zoomHintShown = false;
        for (long tile : tilesCovering(view)) {
            if (source.covers(tileBounds(tile)) && requestedTiles.add(tile)) {
                loader.submit(() -> loadTile(tile));
            }
        }
    }

    private void loadTile(long tile) {
        Bounds view = currentView;
        Bounds tileBounds = tileBounds(tile);
        if (destroyed || view == null || !view.intersects(tileBounds)) {
            requestedTiles.remove(tile); // scrolled out of view before its turn came - retry when back in view
            return;
        }
        List<Long> tiles = new ArrayList<>();
        tiles.add(tile);
        download(tileBounds, tiles);
    }

    /**
     * Downloads the features in {@code area} (minus the ones already in this layer) and merges them in.
     * Runs on {@link #loader}, so only one download at a time updates {@link #loadedFeatureIds}.
     */
    private void download(Bounds area, Collection<Long> tiles) {
        if (destroyed) {
            return;
        }
        String url = AddWfsLayerAction.buildGetFeatureUrl(source, area);
        try {
            DataSet tileData = new GmlServerReader(url, loadedFeatureIds).parseOsm(NullProgressMonitor.INSTANCE);
            if (tileData == null) {
                return;
            }
            for (OsmPrimitive p : tileData.allPrimitives()) {
                String id = p.get("gml:id");
                if (id != null) {
                    loadedFeatureIds.add(id);
                }
            }
            tileData.addDataSource(new DataSource(area, url));
            GuiHelper.runInEDTAndWait(() -> merge(tileData));
        } catch (OsmTransferException e) {
            Logging.warn(e);
            requestedTiles.removeAll(tiles); // retry on the next pan
            GuiHelper.runInEDT(() -> notifyError(e));
        }
    }

    private void merge(DataSet tileData) {
        if (destroyed) {
            return;
        }
        DataSet ds = getDataSet();
        tileData.unlock();
        ds.unlock();
        try {
            ds.mergeFrom(tileData);
        } finally {
            ds.lock();
        }
        invalidate();
    }

    private void notifyError(OsmTransferException e) {
        long now = System.currentTimeMillis();
        if (now - lastErrorNotification >= ERROR_NOTIFICATION_INTERVAL_MS) {
            lastErrorNotification = now;
            new Notification(tr("Could not load WFS data into ''{0}'': {1}", getName(), e.getMessage()))
                    .setIcon(JOptionPane.WARNING_MESSAGE).show();
        }
    }

    /**
     * Turns automatic loading on pan/zoom on or off.
     * @param autoLoad {@code true} to load the visible area automatically
     */
    public void setAutoLoad(boolean autoLoad) {
        this.autoLoad = autoLoad;
        if (autoLoad) {
            loadView(false);
        } else {
            settleTimer.stop();
        }
    }

    /**
     * Whether the visible area is loaded automatically on pan/zoom.
     * @return {@code true} if auto-loading is on
     */
    public boolean isAutoLoad() {
        return autoLoad;
    }

    @Override
    public Action[] getMenuEntries() {
        List<Action> entries = new ArrayList<>();
        entries.add(new AutoLoadToggle());
        entries.add(SeparatorLayerAction.INSTANCE);
        entries.addAll(Arrays.asList(super.getMenuEntries()));
        return entries.toArray(new Action[0]);
    }

    // Read-only reference data: nothing to upload or save, so don't prompt about it on exit.
    @Override
    public boolean requiresUploadToServer() {
        return false;
    }

    @Override
    public boolean requiresSaveToFile() {
        return false;
    }

    @Override
    public synchronized void destroy() {
        destroyed = true;
        settleTimer.stop();
        NavigatableComponent.removeZoomChangeListener(this);
        loader.shutdownNow();
        super.destroy();
    }

    /**
     * Approximate zoom level of a view, as in tile-based imagery (256 px tiles, 0 = whole world).
     * @param lonSpan the view's width in degrees of longitude
     * @param widthPx the view's width in pixels
     * @return the zoom level
     */
    static double zoomLevel(double lonSpan, int widthPx) {
        if (lonSpan <= 0 || widthPx <= 0) {
            return 0;
        }
        return Math.log(widthPx * 360.0 / (256.0 * lonSpan)) / Math.log(2);
    }

    /**
     * The grid tiles touching an area, closest to its center first.
     * @param area the area
     * @return the tiles' {@link #tileKey(int, int) keys}
     */
    static List<Long> tilesCovering(Bounds area) {
        int minRow = (int) Math.floor(area.getMinLat() / TILE_SIZE_DEG);
        int maxRow = (int) Math.floor(area.getMaxLat() / TILE_SIZE_DEG);
        int minCol = (int) Math.floor(area.getMinLon() / TILE_SIZE_DEG);
        int maxCol = (int) Math.floor(area.getMaxLon() / TILE_SIZE_DEG);
        double centerRow = (area.getMinLat() + area.getMaxLat()) / 2 / TILE_SIZE_DEG - 0.5;
        double centerCol = (area.getMinLon() + area.getMaxLon()) / 2 / TILE_SIZE_DEG - 0.5;
        List<Long> tiles = new ArrayList<>();
        for (int row = minRow; row <= maxRow; row++) {
            for (int col = minCol; col <= maxCol; col++) {
                tiles.add(tileKey(row, col));
            }
        }
        tiles.sort(Comparator.comparingDouble(t -> Math.hypot(row(t) - centerRow, col(t) - centerCol)));
        return tiles;
    }

    static long tileKey(int row, int col) {
        return ((long) row << 32) | (col & 0xffffffffL);
    }

    private static int row(long tile) {
        return (int) (tile >> 32);
    }

    private static int col(long tile) {
        return (int) tile;
    }

    static Bounds tileBounds(long tile) {
        double minLat = row(tile) * TILE_SIZE_DEG;
        double minLon = col(tile) * TILE_SIZE_DEG;
        return new Bounds(minLat, minLon, minLat + TILE_SIZE_DEG, minLon + TILE_SIZE_DEG);
    }

    /** The "Auto-load when panning" check box in the layer's context menu. */
    private final class AutoLoadToggle extends AbstractAction implements LayerAction {
        AutoLoadToggle() {
            super(tr("Auto-load when panning"));
            putValue(SHORT_DESCRIPTION, tr("Load reference data for the visible area whenever the map is moved (from zoom level {0})",
                    getMinZoom()));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            setAutoLoad(!autoLoad);
        }

        @Override
        public boolean supportLayers(List<Layer> layers) {
            return layers.size() == 1 && layers.get(0) == WfsLayer.this;
        }

        @Override
        public Component createMenuComponent() {
            JCheckBoxMenuItem item = new JCheckBoxMenuItem(this);
            item.setSelected(autoLoad);
            return item;
        }
    }
}
