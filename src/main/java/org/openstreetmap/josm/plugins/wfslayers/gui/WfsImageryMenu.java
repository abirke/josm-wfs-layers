// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.gui;

import static org.openstreetmap.josm.tools.I18n.tr;

import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import javax.swing.AbstractAction;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;

import org.openstreetmap.josm.data.coor.LatLon;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.MainMenu;
import org.openstreetmap.josm.gui.MapView;
import org.openstreetmap.josm.plugins.wfslayers.AddWfsLayerAction;
import org.openstreetmap.josm.plugins.wfslayers.WfsLayer;
import org.openstreetmap.josm.plugins.wfslayers.data.WFSLayerInfo;
import org.openstreetmap.josm.plugins.wfslayers.data.WFSSourceEntry;

/**
 * Lists the {@link WFSLayerInfo#getDefaultLayers() default WFS sources} that have data at the
 * center of the map view in the Imagery menu, like core does for imagery in the current area.
 * Sources that already have a layer open are left out.
 * <p>
 * Goes through the imagery submenu that is meant for plugins ({@link MainMenu#imagerySubMenu}):
 * core copies its items into the Imagery menu each time that opens (see
 * {@link org.openstreetmap.josm.gui.ImageryMenu#refreshImageryMenu()}), so this updates them just
 * before. Swing notifies menu listeners in reverse order of registration, so this listener, added
 * after core's own, runs first.
 */
public final class WfsImageryMenu implements MenuListener {

    private final JMenu subMenu;
    /** The items this added to {@link #subMenu} last time, to replace on the next refresh. */
    private final List<JMenuItem> items = new ArrayList<>();

    private WfsImageryMenu(JMenu subMenu) {
        this.subMenu = subMenu;
    }

    /**
     * Hooks the WFS sources into the Imagery menu.
     */
    public static void install() {
        MainMenu menu = MainApplication.getMenu();
        menu.imageryMenu.addMenuListener(new WfsImageryMenu(menu.imagerySubMenu));
    }

    @Override
    public void menuSelected(MenuEvent e) {
        items.forEach(subMenu::remove);
        items.clear();
        if (!MainApplication.isDisplayingMapView()) {
            return;
        }
        MapView mv = MainApplication.getMap().mapView;
        LatLon center = mv.getProjection().eastNorth2latlon(mv.getCenter());
        Set<WFSSourceEntry> open = MainApplication.getLayerManager().getLayersOfType(WfsLayer.class)
                .stream().map(WfsLayer::getSource).collect(Collectors.toSet());
        WFSLayerInfo.getDefaultLayers().stream()
                .filter(s -> s.contains(center) && !open.contains(s))
                .sorted(Comparator.comparing(s -> s.name, String.CASE_INSENSITIVE_ORDER))
                .forEach(s -> items.add(subMenu.add(new AddSourceLayerAction(s))));
    }

    @Override
    public void menuDeselected(MenuEvent e) {
        // Nothing to do
    }

    @Override
    public void menuCanceled(MenuEvent e) {
        // Nothing to do
    }

    /** Adds a reference layer for one source, like {@link AddWfsLayerAction} after picking it. */
    private static final class AddSourceLayerAction extends AbstractAction {
        private final transient WFSSourceEntry source;

        AddSourceLayerAction(WFSSourceEntry source) {
            super(tr("{0} (WFS)", source.name));
            putValue(SHORT_DESCRIPTION, tr("Add a read-only WFS layer for ''{0}''", source.typeName));
            this.source = source;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            AddWfsLayerAction.addWfsLayer(source);
        }
    }
}
