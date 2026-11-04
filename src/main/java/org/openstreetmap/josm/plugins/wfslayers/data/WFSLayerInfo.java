// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.data;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import javax.xml.stream.XMLStreamException;

import org.openstreetmap.josm.data.StructUtils;
import org.openstreetmap.josm.data.imagery.ImageryLayerInfo;
import org.openstreetmap.josm.plugins.wfslayers.io.WfsSourceIndexReader;
import org.openstreetmap.josm.spi.preferences.Config;
import org.openstreetmap.josm.tools.Logging;

/**
 * Manages the {@link WFSSourceEntry} WFS sources: the ones the user added, persisted
 * in preferences, and the default ones from the imagery index files (see
 * {@link WfsSourceIndexReader}), offered for the current area in the Imagery menu.
 * <p>
 * Mirrors {@link org.openstreetmap.josm.data.imagery.ImageryLayerInfo}, which keeps imagery
 * sources the same way.
 */
public final class WFSLayerInfo {

    private static final String PREF_KEY = "wfs.entries";

    private static List<WFSSourceEntry> layers;
    private static volatile List<WFSSourceEntry> defaultLayers = Collections.emptyList();

    private WFSLayerInfo() {
        // utility class
    }

    /**
     * Returns all currently configured WFS sources.
     * @return the configured sources
     */
    public static synchronized List<WFSSourceEntry> getLayers() {
        ensureLoaded();
        return new ArrayList<>(layers);
    }

    /**
     * Adds a new WFS source and persists it.
     * @param entry the source to add
     */
    public static synchronized void add(WFSSourceEntry entry) {
        ensureLoaded();
        layers.add(entry);
        save();
    }

    /**
     * Removes a WFS source and persists the change.
     * @param entry the source to remove
     */
    public static synchronized void remove(WFSSourceEntry entry) {
        ensureLoaded();
        layers.remove(entry);
        save();
    }

    /**
     * Returns the index files to read the default sources from: the same ones core reads imagery
     * from ({@code imagery.layers.sites}), so WFS and imagery sources can share an index.
     * @return the index files' URLs or local file names
     */
    public static Collection<String> getSourceIndexSites() {
        return ImageryLayerInfo.getImageryLayersSites();
    }

    /**
     * Returns the default sources, as last read by {@link #loadDefaultLayers()}.
     * @return the default sources (empty until they have been loaded)
     */
    public static List<WFSSourceEntry> getDefaultLayers() {
        return defaultLayers;
    }

    /**
     * Reads the default sources from all {@link #getSourceIndexSites() source index files}.
     * An index that can't be read is logged and left out. Blocks, so call it in the background.
     */
    public static void loadDefaultLayers() {
        List<WFSSourceEntry> loaded = new ArrayList<>();
        for (String site : getSourceIndexSites()) {
            try {
                loaded.addAll(WfsSourceIndexReader.read(site));
            } catch (IOException | XMLStreamException e) {
                Logging.warn("WFSLayerInfo: could not read WFS source index " + site);
                Logging.warn(e);
            }
        }
        defaultLayers = Collections.unmodifiableList(loaded);
    }

    private static void ensureLoaded() {
        if (layers == null) {
            layers = new ArrayList<>(StructUtils.getListOfStructs(
                    Config.getPref(), PREF_KEY, Collections.emptyList(), WFSSourceEntry.class));
        }
    }

    private static void save() {
        StructUtils.putListOfStructs(Config.getPref(), PREF_KEY, layers, WFSSourceEntry.class);
    }
}
