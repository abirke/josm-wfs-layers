// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers;

import static org.openstreetmap.josm.tools.I18n.tr;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.xml.stream.XMLStreamException;

import org.openstreetmap.josm.actions.JosmAction;
import org.openstreetmap.josm.data.Bounds;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.layer.Layer;
import org.openstreetmap.josm.gui.layer.MainLayerManager;
import org.openstreetmap.josm.gui.layer.OsmDataLayer;
import org.openstreetmap.josm.plugins.wfslayers.data.WFSLayerInfo;
import org.openstreetmap.josm.plugins.wfslayers.data.WFSSourceEntry;
import org.openstreetmap.josm.plugins.wfslayers.gui.WfsLayerMapPaintStyle;
import org.openstreetmap.josm.plugins.wfslayers.io.WfsCapabilitiesReader;
import org.openstreetmap.josm.tools.Logging;
import org.openstreetmap.josm.tools.Utils;

/**
 * Adds a new, read-only {@link WfsLayer} for a WFS source the user configured
 * ({@link WFSLayerInfo}), which loads the current map view and then keeps loading the visible
 * area as the map is moved.
 * <p>
 * Sources are picked from the ones added before, or prompted for and stored on first use. Known
 * sources from the imagery index are offered in the Imagery menu instead (see
 * {@link org.openstreetmap.josm.plugins.wfslayers.gui.WfsImageryMenu}).
 * @see org.openstreetmap.josm.plugins.wfslayers.io.GmlReader
 */
public class AddWfsLayerAction extends JosmAction {

    /**
     * Constructs a new {@code AddWfsLayerAction}.
     */
    public AddWfsLayerAction() {
        super(tr("Add WFS layer..."), (String) null,
                tr("Add a reference layer from a WFS source, which loads the visible area as the map is moved"),
                null, true, "add_wfs_layer", true);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        if (!isEnabled()) {
            return;
        }
        WFSSourceEntry source = chooseSource();
        if (source != null) {
            addWfsLayer(source);
        }
    }

    /**
     * Adds a new reference layer for a source and starts loading the current view into it.
     * @param source the WFS source to load from
     */
    public static void addWfsLayer(WFSSourceEntry source) {
        String layerName = Utils.isStripEmpty(source.name) ? tr("WFS layer") : source.name;
        WfsLayerMapPaintStyle.ensureActive();
        WfsLayer layer = new WfsLayer(source, layerName);
        addLayerKeepingActive(layer);
        layer.loadView(true);
    }

    /**
     * Adds a layer without making it the active one. Core activates every newly added
     * {@link OsmDataLayer}, but the reference layer is locked and only ever matched against, so
     * the user would otherwise have to switch back to their data layer before matching anything.
     * @param layer the layer to add
     */
    private static void addLayerKeepingActive(Layer layer) {
        MainLayerManager layerManager = MainApplication.getLayerManager();
        Layer previousActive = layerManager.getActiveLayer();
        OsmDataLayer previousEdit = layerManager.getEditLayer();
        layerManager.addLayer(layer);
        // The edit layer only changes along with the active layer, so restore it first. Then
        // restore the active layer, in case that was a different one (e.g. an imagery layer).
        if (previousEdit != null) {
            layerManager.setActiveLayer(previousEdit);
        }
        if (previousActive != null && previousActive != previousEdit) {
            layerManager.setActiveLayer(previousActive);
        }
    }

    /**
     * Picks the WFS source to download from: a previously-added one the user picks from a list
     * (which always also offers adding a new source), or a freshly added one if none are
     * configured yet.
     * @return the chosen source, or {@code null} if the user cancelled
     */
    private static WFSSourceEntry chooseSource() {
        List<WFSSourceEntry> sources = WFSLayerInfo.getLayers();
        if (sources.isEmpty()) {
            return addNewSource();
        }
        String addNew = tr("Add new source...");
        List<String> options = new ArrayList<>();
        for (WFSSourceEntry s : sources) {
            options.add(s.name);
        }
        options.add(addNew);
        Object choice = JOptionPane.showInputDialog(MainApplication.getMainFrame(),
                tr("Choose a WFS source"), tr("Add WFS layer"),
                JOptionPane.PLAIN_MESSAGE, null, options.toArray(), options.get(0));
        if (choice == null) {
            return null;
        }
        if (addNew.equals(choice)) {
            return addNewSource();
        }
        return sources.stream().filter(s -> choice.equals(s.name)).findFirst().orElse(null);
    }

    /**
     * Prompts the user for the server/name/CRS of a new WFS source, fetches its available
     * feature types via {@link WfsCapabilitiesReader} for the user to pick from, and persists
     * the result via {@link WFSLayerInfo}.
     * @return the newly added source, or {@code null} if the user cancelled at any step
     */
    private static WFSSourceEntry addNewSource() {
        Component parent = MainApplication.getMainFrame();

        JTextField nameField = new JTextField();
        JTextField urlField = new JTextField();
        JTextField crsField = new JTextField("urn:ogc:def:crs:EPSG::4326");

        JPanel panel = new JPanel(new GridLayout(0, 1));
        panel.add(new JLabel(tr("Name:")));
        panel.add(nameField);
        panel.add(new JLabel(tr("WFS base URL (without query string):")));
        panel.add(urlField);
        panel.add(new JLabel(tr("CRS (axis order only verified for EPSG:4326/4258):")));
        panel.add(crsField);

        int result = JOptionPane.showConfirmDialog(parent, panel,
                tr("Add WFS source (1/2): server"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result != JOptionPane.OK_OPTION || Utils.isStripEmpty(urlField.getText())) {
            return null;
        }

        String url = WFSSourceEntry.toBaseUrl(urlField.getText().trim());
        String typeName = chooseFeatureType(parent, url);
        if (typeName == null) {
            return null;
        }

        String name = Utils.isStripEmpty(nameField.getText()) ? typeName : nameField.getText().trim();
        String crs = Utils.isStripEmpty(crsField.getText()) ? "urn:ogc:def:crs:EPSG::4326" : crsField.getText().trim();
        WFSSourceEntry entry = new WFSSourceEntry(name, url, typeName, crs);
        WFSLayerInfo.add(entry);
        return entry;
    }

    /**
     * Fetches the feature types offered by the WFS at {@code url} and lets the user pick one.
     * Falls back to a manual text entry if the fetch fails.
     * @param parent parent component for dialogs
     * @param url the WFS base URL
     * @return the chosen feature type name, or {@code null} if the user cancelled
     */
    private static String chooseFeatureType(Component parent, String url) {
        List<String> featureTypes;
        Cursor oldCursor = parent.getCursor();
        try {
            parent.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            featureTypes = WfsCapabilitiesReader.fetchFeatureTypeNames(url);
        } catch (IOException | XMLStreamException ex) {
            Logging.warn(ex);
            featureTypes = Collections.emptyList();
        } finally {
            parent.setCursor(oldCursor);
        }

        if (featureTypes.isEmpty()) {
            String typeName = JOptionPane.showInputDialog(parent,
                    tr("Could not fetch feature types from the server. Enter the feature type name manually:"),
                    tr("Add WFS source (2/2): feature type"), JOptionPane.PLAIN_MESSAGE);
            return Utils.isStripEmpty(typeName) ? null : typeName.trim();
        }

        JComboBox<String> combo = new JComboBox<>(featureTypes.toArray(new String[0]));
        JPanel panel = new JPanel(new BorderLayout(0, 5));
        panel.add(new JLabel(tr("Feature type:")), BorderLayout.NORTH);
        panel.add(combo, BorderLayout.CENTER);
        int result = JOptionPane.showConfirmDialog(parent, panel,
                tr("Add WFS source (2/2): feature type"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        return result == JOptionPane.OK_OPTION ? (String) combo.getSelectedItem() : null;
    }

    /**
     * Builds the WFS {@code GetFeature} request URL for an area.
     * @param source the WFS source
     * @param b the area
     * @return the request URL
     */
    static String buildGetFeatureUrl(WFSSourceEntry source, Bounds b) {
        String baseUrl = WFSSourceEntry.toBaseUrl(source.url);
        String base = baseUrl.contains("?") ? (baseUrl + '&') : (baseUrl + '?');
        return base + "service=WFS&version=2.0.0&request=GetFeature&typeNames=" + source.typeName
                + "&srsName=" + source.crs
                + "&bbox=" + b.getMinLat() + ',' + b.getMinLon() + ',' + b.getMaxLat() + ',' + b.getMaxLon()
                + ',' + source.crs;
    }

    @Override
    protected void updateEnabledState() {
        setEnabled(MainApplication.isDisplayingMapView());
    }
}
