// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.gui;

import static org.openstreetmap.josm.tools.I18n.tr;

import org.openstreetmap.josm.data.preferences.sources.SourceEntry;
import org.openstreetmap.josm.data.preferences.sources.SourceType;
import org.openstreetmap.josm.gui.mappaint.MapPaintStyles;
import org.openstreetmap.josm.gui.mappaint.StyleSource;

/**
 * Registers and activates the bundled "WFS layers" map paint style
 * ({@code resources/styles/standard/wfs_layers.mapcss}), used to visually distinguish
 * primitives imported via {@link org.openstreetmap.josm.plugins.wfslayers.io.GmlReader}
 * from real OSM data, regardless of which layer they end up in.
 */
public final class WfsLayerMapPaintStyle {

    private static final String URL = "resource://styles/standard/wfs_layers.mapcss";

    private WfsLayerMapPaintStyle() {
        // utility class
    }

    /**
     * Ensures the WFS layer style is registered and active. Safe to call repeatedly;
     * does nothing if the style is already registered and loaded fine.
     * <p>
     * A registration saved in the preferences is loaded at startup before any plugin, while the
     * style file is still unreachable (it lives in this plugin's jar) - such a broken entry is
     * re-added here, now that the plugin's resources are available.
     */
    public static void ensureActive() {
        StyleSource existing = MapPaintStyles.getStyles().getStyleSources().stream()
                .filter(s -> URL.equals(s.url))
                .findFirst().orElse(null);
        if (existing != null && existing.getErrors().isEmpty()) {
            return;
        }
        if (existing != null) {
            MapPaintStyles.removeStyle(existing);
        }
        MapPaintStyles.addStyle(new SourceEntry(SourceType.MAP_PAINT_STYLE, URL,
                "wfs_layers", tr("WFS layers"), true));
    }
}
