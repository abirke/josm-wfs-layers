// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.io;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.openstreetmap.josm.plugins.wfslayers.data.WFSSourceEntry;
import org.openstreetmap.josm.tools.HttpClient;
import org.openstreetmap.josm.tools.XmlUtils;

/**
 * Fetches and parses the {@code FeatureTypeList} of a WFS {@code GetCapabilities} document, so a
 * feature type can be picked from a list instead of typed in blind.
 * <p>
 * This intentionally only extracts feature type names (the {@code Name} element directly under
 * each {@code FeatureType}, matched by local name so it works across the WFS 1.1/2.0 namespaces)
 * rather than implementing GetCapabilities parsing in general.
 */
public final class WfsCapabilitiesReader {

    private WfsCapabilitiesReader() {
        // utility class
    }

    /**
     * Fetches the feature type names offered by the WFS at {@code baseUrl}.
     * @param baseUrl the WFS base URL; standard WFS parameters in it are ignored
     * @return the feature type names (e.g. {@code ave:GebaeudeBauwerk}), in document order
     * @throws IOException if the request fails
     * @throws XMLStreamException if the response cannot be parsed as XML
     */
    public static List<String> fetchFeatureTypeNames(String baseUrl) throws IOException, XMLStreamException {
        String cleanBaseUrl = WFSSourceEntry.toBaseUrl(baseUrl);
        String separator = cleanBaseUrl.contains("?") ? "&" : "?";
        URL url;
        try {
            url = URI.create(cleanBaseUrl + separator + "service=WFS&request=GetCapabilities").toURL();
        } catch (IllegalArgumentException e) {
            // e.g. unencoded spaces in the base URL: fail like a request would, so callers fall back the same way
            throw new IOException(e);
        }
        List<String> names = new ArrayList<>();
        try (InputStream in = HttpClient.create(url).connect().getContent()) {
            XMLStreamReader parser = XmlUtils.newSafeXMLInputFactory().createXMLStreamReader(in);
            try {
                boolean inFeatureType = false;
                while (parser.hasNext()) {
                    int event = parser.next();
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        if ("FeatureType".equals(parser.getLocalName())) {
                            inFeatureType = true;
                        } else if (inFeatureType && "Name".equals(parser.getLocalName())) {
                            names.add(parser.getElementText());
                            inFeatureType = false;
                        }
                    } else if (event == XMLStreamConstants.END_ELEMENT && "FeatureType".equals(parser.getLocalName())) {
                        inFeatureType = false;
                    }
                }
            } finally {
                parser.close();
            }
        }
        return names;
    }
}
