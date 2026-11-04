// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers;

import org.openstreetmap.josm.actions.ExtensionFileFilter;
import org.openstreetmap.josm.gui.IconToggleButton;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.MainMenu;
import org.openstreetmap.josm.gui.MapFrame;
import org.openstreetmap.josm.gui.util.GuiHelper;
import org.openstreetmap.josm.plugins.Plugin;
import org.openstreetmap.josm.plugins.PluginInformation;
import org.openstreetmap.josm.plugins.wfslayers.data.WFSLayerInfo;
import org.openstreetmap.josm.plugins.wfslayers.gui.GmlImporter;
import org.openstreetmap.josm.plugins.wfslayers.gui.WfsImageryMenu;
import org.openstreetmap.josm.plugins.wfslayers.gui.WfsLayerMapPaintStyle;

/**
 * Adds read-only WFS layers (e.g. building footprints) whose shapes existing OSM ways can
 * be snapped onto, either via {@link SnapToReferenceAction} (act on the current
 * selection), the {@link SnapToReferenceMode} map mode (click-to-pick), or by
 * hand: {@link ReferenceNodeSnapper} snaps nodes dragged with the core move mode onto reference
 * nodes.
 */
public class WfsLayersPlugin extends Plugin {

    /**
     * Constructs a new {@code WfsLayersPlugin}.
     * @param info information about the plugin and its local installation
     */
    public WfsLayersPlugin(PluginInformation info) {
        super(info);
        MainMenu menu = MainApplication.getMenu();
        MainMenu.addAfter(menu.fileMenu, new AddWfsLayerAction(), false, menu.downloadReferrers);
        MainMenu.add(menu.toolsMenu, new SnapToReferenceAction());
        ExtensionFileFilter.addImporter(new GmlImporter());
        WfsImageryMenu.install();
        MainApplication.worker.submit(WFSLayerInfo::loadDefaultLayers);
        // Repairs a saved style registration that failed to load before this plugin was loaded.
        GuiHelper.runInEDT(WfsLayerMapPaintStyle::ensureActive);
    }

    @Override
    public void mapFrameInitialized(MapFrame oldFrame, MapFrame newFrame) {
        // Map modes need an actual MapFrame/toolbar to attach to, which doesn't exist yet when
        // the plugin constructor runs (it's created once the first layer is added).
        if (newFrame != null) {
            newFrame.addMapMode(new IconToggleButton(new SnapToReferenceMode()));
            // Snapping moved nodes onto WFS nodes isn't a map mode - it hooks into the
            // core select/move mode's drags, so it stays active in every mode.
            ReferenceNodeSnapper snapper = new ReferenceNodeSnapper();
            newFrame.mapView.addMouseListener(snapper);
            newFrame.mapView.addMouseMotionListener(snapper);
        }
    }
}
