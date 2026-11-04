// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.gui;

import static org.openstreetmap.josm.tools.I18n.tr;

import java.io.InputStream;
import java.util.Arrays;

import org.openstreetmap.josm.actions.ExtensionFileFilter;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.gui.io.importexport.OsmImporter;
import org.openstreetmap.josm.gui.progress.ProgressMonitor;
import org.openstreetmap.josm.gui.util.GuiHelper;
import org.openstreetmap.josm.io.IllegalDataException;
import org.openstreetmap.josm.plugins.wfslayers.io.GmlReader;

/**
 * GML (Geography Markup Language) file importer, e.g. for WFS {@code GetFeature} responses saved to disk.
 * @see GmlReader
 */
public class GmlImporter extends OsmImporter {

    private static final ExtensionFileFilter FILE_FILTER = ExtensionFileFilter.newFilterWithArchiveExtensions(
        "gml", "gml", tr("GML file") + " (*.gml, *.gml.gz, *.gml.bz2, *.gml.xz, *.gml.zip)",
        ExtensionFileFilter.AddArchiveExtension.NONE, Arrays.asList("gz", "bz", "bz2", "xz", "zip"));

    /**
     * Constructs a new GML File importer with an extension filter for .gml
     */
    public GmlImporter() {
        super(FILE_FILTER);
    }

    @Override
    protected DataSet parseDataSet(InputStream in, ProgressMonitor progressMonitor) throws IllegalDataException {
        DataSet ds = GmlReader.parseDataSet(in, progressMonitor);
        GuiHelper.runInEDT(WfsLayerMapPaintStyle::ensureActive);
        return ds;
    }
}
