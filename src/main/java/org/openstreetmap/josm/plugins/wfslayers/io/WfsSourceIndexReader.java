// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.io;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.openstreetmap.josm.data.imagery.Shape;
import org.openstreetmap.josm.data.sources.SourceBounds;
import org.openstreetmap.josm.io.CachedFile;
import org.openstreetmap.josm.plugins.wfslayers.data.WFSSourceEntry;
import org.openstreetmap.josm.tools.Logging;
import org.openstreetmap.josm.tools.Utils;
import org.openstreetmap.josm.tools.XmlUtils;

/**
 * Reads a list of known WFS sources from an index file in the format of JOSM's imagery index
 * (<a href="https://josm.openstreetmap.de/maps">josm.openstreetmap.de/maps</a>), so WFS sources
 * can be offered for the current area just like imagery.
 * <p>
 * Only entries with {@code <type>wfs</type>} are read; JOSM core skips those, since it doesn't
 * know the type. A WFS entry uses the imagery elements that fit a WFS: {@code <url>} is the WFS
 * base URL, {@code <default-layers>} lists the feature type(s) to request (one source per
 * {@code <layer name="...">}), {@code <projections>} gives the CRS (the first {@code <code>}) and
 * {@code <bounds>}, with optional {@code <shape>}s, the area the source has data for. Other
 * elements (attribution, mirrors, ...) are ignored. Elements are matched by local name, so the
 * index's namespace doesn't matter.
 */
public final class WfsSourceIndexReader {

    private static final String WFS_TYPE = "wfs";
    private static final String DEFAULT_CRS = "urn:ogc:def:crs:EPSG::4326";

    private WfsSourceIndexReader() {
        // utility class
    }

    /**
     * Reads the WFS sources from an index file, cached for a day like JOSM's imagery index - and
     * in the same cache, so an index core already downloaded for imagery isn't downloaded again.
     * @param source the index's URL or local file name, possibly with core's {@code %<...>} parameter placeholder
     * @return the WFS sources in it, in document order
     * @throws IOException if the index can't be read
     * @throws XMLStreamException if the index can't be parsed as XML
     */
    public static List<WFSSourceEntry> read(String source) throws IOException, XMLStreamException {
        try (CachedFile file = new CachedFile(source)) {
            // An empty parameter drops the placeholder (e.g. the default index's "%<?ids=>", which
            // core fills with the active imagery ids) instead of requesting it literally.
            file.setParam("");
            file.setMaxAge(CachedFile.DAYS).setCachingStrategy(CachedFile.CachingStrategy.IfModifiedSince);
            try (InputStream in = file.getInputStream()) {
                return parse(in);
            }
        }
    }

    /**
     * Parses the WFS sources of an index file.
     * @param in the index file's content
     * @return the WFS sources in it, in document order
     * @throws XMLStreamException if the index can't be parsed as XML
     */
    public static List<WFSSourceEntry> parse(InputStream in) throws XMLStreamException {
        XMLStreamReader parser = XmlUtils.newSafeXMLInputFactory().createXMLStreamReader(in);
        List<WFSSourceEntry> sources = new ArrayList<>();
        try {
            while (parser.hasNext()) {
                if (parser.next() == XMLStreamConstants.START_ELEMENT && "entry".equals(parser.getLocalName())) {
                    sources.addAll(parseEntry(parser));
                }
            }
        } finally {
            parser.close();
        }
        return sources;
    }

    /** Parses one {@code <entry>}, leaving the parser on its end tag. */
    private static List<WFSSourceEntry> parseEntry(XMLStreamReader parser) throws XMLStreamException {
        String name = null;
        String fallbackName = null;
        String type = null;
        String url = null;
        String crs = null;
        List<String> typeNames = new ArrayList<>();
        SourceBounds bounds = null;
        boolean validBounds = true;

        while (parser.hasNext()) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break; // </entry>: all child elements are consumed completely below
            }
            if (event != XMLStreamConstants.START_ELEMENT) {
                continue;
            }
            switch (parser.getLocalName()) {
                case "name":
                    String lang = parser.getAttributeValue(null, "lang");
                    String text = parser.getElementText().trim();
                    if (lang == null) {
                        name = text;
                    } else if (fallbackName == null) {
                        fallbackName = text;
                    }
                    break;
                case "type":
                    type = parser.getElementText().trim();
                    break;
                case "url":
                    url = parser.getElementText().trim();
                    break;
                case "default-layers":
                    parseLayerNames(parser, typeNames);
                    break;
                case "projections":
                    String code = parseFirstProjection(parser);
                    if (crs == null) {
                        crs = code;
                    }
                    break;
                case "bounds":
                    try {
                        bounds = parseBounds(parser);
                    } catch (IllegalArgumentException e) {
                        Logging.warn("WfsSourceIndexReader: invalid bounds, skipping entry: " + e.getMessage());
                        validBounds = false;
                    }
                    break;
                default:
                    skipElement(parser);
            }
        }

        List<WFSSourceEntry> sources = new ArrayList<>();
        if (!WFS_TYPE.equals(type) || !validBounds) {
            return sources;
        }
        if (Utils.isStripEmpty(url) || typeNames.isEmpty()) {
            Logging.warn("WfsSourceIndexReader: WFS entry without url or default-layers, skipped: "
                    + (name != null ? name : fallbackName));
            return sources;
        }
        String baseName = name != null ? name : fallbackName;
        for (String typeName : typeNames) {
            String sourceName = baseName == null ? typeName
                    : typeNames.size() > 1 ? (baseName + " (" + typeName + ')') : baseName;
            WFSSourceEntry source = new WFSSourceEntry(sourceName, WFSSourceEntry.toBaseUrl(url), typeName,
                    crs != null ? toCrsUrn(crs) : DEFAULT_CRS);
            source.setBounds(bounds);
            sources.add(source);
        }
        return sources;
    }

    private static void parseLayerNames(XMLStreamReader parser, List<String> typeNames) throws XMLStreamException {
        int depth = 1;
        while (depth > 0 && parser.hasNext()) {
            int event = parser.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
                String layerName = parser.getAttributeValue(null, "name");
                if ("layer".equals(parser.getLocalName()) && !Utils.isStripEmpty(layerName)) {
                    typeNames.add(layerName.trim());
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
    }

    private static String parseFirstProjection(XMLStreamReader parser) throws XMLStreamException {
        String first = null;
        int depth = 1;
        while (depth > 0 && parser.hasNext()) {
            int event = parser.next();
            if (event == XMLStreamConstants.START_ELEMENT && "code".equals(parser.getLocalName())) {
                String code = parser.getElementText().trim(); // consumes </code>, so depth is unchanged
                if (first == null && !code.isEmpty()) {
                    first = code;
                }
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
        return first;
    }

    /** Parses {@code <bounds>} and its {@code <shape>}s, as JOSM's {@code ImageryReader} does. */
    private static SourceBounds parseBounds(XMLStreamReader parser) throws XMLStreamException {
        // Read all of it first, so a bad value doesn't leave the parser in the middle of the element.
        String box = parser.getAttributeValue(null, "min-lat") + ',' + parser.getAttributeValue(null, "min-lon") + ','
                + parser.getAttributeValue(null, "max-lat") + ',' + parser.getAttributeValue(null, "max-lon");
        List<List<String[]>> shapes = new ArrayList<>();
        int depth = 1;
        while (depth > 0 && parser.hasNext()) {
            int event = parser.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
                if ("shape".equals(parser.getLocalName())) {
                    shapes.add(new ArrayList<>());
                } else if ("point".equals(parser.getLocalName()) && !shapes.isEmpty()) {
                    shapes.get(shapes.size() - 1).add(new String[] {
                            parser.getAttributeValue(null, "lat"), parser.getAttributeValue(null, "lon")});
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }

        SourceBounds bounds = new SourceBounds(box, ",");
        for (List<String[]> points : shapes) {
            Shape shape = new Shape();
            for (String[] point : points) {
                shape.addPoint(point[0], point[1]);
            }
            bounds.addShape(shape);
        }
        return bounds;
    }

    /** Skips the element the parser is on, leaving it on its end tag. */
    private static void skipElement(XMLStreamReader parser) throws XMLStreamException {
        int depth = 1;
        while (depth > 0 && parser.hasNext()) {
            int event = parser.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
    }

    /**
     * Turns an imagery-index projection code into the CRS form requested from the WFS.
     * @param code e.g. {@code EPSG:4326}, or an already complete URN
     * @return e.g. {@code urn:ogc:def:crs:EPSG::4326}
     */
    static String toCrsUrn(String code) {
        if (code.regionMatches(true, 0, "EPSG:", 0, 5)) {
            return "urn:ogc:def:crs:EPSG::" + code.substring(5);
        }
        return code;
    }
}
