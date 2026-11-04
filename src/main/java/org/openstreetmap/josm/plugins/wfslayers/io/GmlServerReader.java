// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.io;

import static org.openstreetmap.josm.tools.I18n.tr;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Set;

import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.gui.progress.ProgressMonitor;
import org.openstreetmap.josm.io.Compression;
import org.openstreetmap.josm.io.IllegalDataException;
import org.openstreetmap.josm.io.OsmServerLocationReader;
import org.openstreetmap.josm.io.OsmTransferException;
import org.xml.sax.SAXException;

/**
 * Downloads a WFS {@code GetFeature} response (GML) from a URL and parses it with {@link GmlReader}.
 * @see GmlReader
 */
public class GmlServerReader extends OsmServerLocationReader {

    private final Set<String> skipFeatureIds;

    /**
     * Constructs a new {@code GmlServerReader}.
     * @param url the full WFS {@code GetFeature} request URL
     */
    public GmlServerReader(String url) {
        this(url, Collections.emptySet());
    }

    /**
     * Constructs a new {@code GmlServerReader} that leaves out the given features.
     * @param url the full WFS {@code GetFeature} request URL
     * @param skipFeatureIds {@code gml:id}s of features to leave out, e.g. ones already loaded
     */
    public GmlServerReader(String url, Set<String> skipFeatureIds) {
        super(url);
        this.skipFeatureIds = skipFeatureIds;
    }

    protected class GmlParser extends Parser<DataSet> {
        protected GmlParser(ProgressMonitor progressMonitor, Compression compression) {
            super(progressMonitor, compression);
        }

        @Override
        public DataSet parse() throws OsmTransferException, IllegalDataException, IOException, SAXException {
            in = getInputStreamRaw(url, progressMonitor.createSubTaskMonitor(9, false));
            if (in == null)
                return null;
            progressMonitor.subTask(tr("Downloading WFS data..."));
            InputStream uncompressedInputStream = compression.getUncompressedInputStream(in);
            ProgressMonitor subTaskMonitor = progressMonitor.createSubTaskMonitor(1, false);
            return GmlReader.parseDataSet(uncompressedInputStream, subTaskMonitor, skipFeatureIds);
        }
    }

    @Override
    public DataSet parseOsm(ProgressMonitor progressMonitor) throws OsmTransferException {
        return parseOsm(progressMonitor, Compression.NONE);
    }

    @Override
    public DataSet parseOsm(ProgressMonitor progressMonitor, Compression compression) throws OsmTransferException {
        return doParse(new GmlParser(progressMonitor, compression), progressMonitor);
    }
}
