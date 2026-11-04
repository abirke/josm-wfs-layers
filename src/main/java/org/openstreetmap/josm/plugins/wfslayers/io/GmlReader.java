// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.io;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.openstreetmap.josm.data.coor.LatLon;
import org.openstreetmap.josm.data.osm.BBox;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.Node;
import org.openstreetmap.josm.data.osm.OsmPrimitive;
import org.openstreetmap.josm.data.osm.Relation;
import org.openstreetmap.josm.data.osm.RelationMember;
import org.openstreetmap.josm.data.osm.UploadPolicy;
import org.openstreetmap.josm.data.osm.Way;
import org.openstreetmap.josm.gui.progress.ProgressMonitor;
import org.openstreetmap.josm.io.AbstractReader;
import org.openstreetmap.josm.io.IllegalDataException;
import org.openstreetmap.josm.tools.Logging;
import org.openstreetmap.josm.tools.XmlUtils;

/**
 * Minimal reader for OGC/WFS GML (Geography Markup Language 3.2) feature collections.
 * <p>
 * This does not implement the GML specification in general. It only understands the small
 * subset of elements needed to turn a WFS {@code GetFeature} response into ordinary OSM
 * primitives (nodes, ways, and multipolygon/multi-geometry relations where needed) in a
 * {@link DataSet} &mdash; e.g. to use as a read-only reference layer for
 * {@link org.openstreetmap.josm.plugins.wfslayers.SnapToReferenceAction}.
 * <p>
 * Supported geometries: {@code gml:Point}, {@code gml:LineString}, {@code gml:Polygon}
 * (with holes), {@code gml:MultiSurface}, {@code gml:MultiCurve} and {@code gml:MultiPoint}.
 * Curved geometries (arcs) and 3D coordinates beyond a flat 2D/3D {@code posList} are not
 * supported.
 * <p>
 * <b>Axis order:</b> coordinates are parsed as {@code (lat, lon)} pairs, which is the axis
 * order mandated by the EPSG registry for {@code urn:ogc:def:crs:EPSG::4326} and
 * {@code urn:ogc:def:crs:EPSG::4258} &mdash; the two CRSes this reader has actually been
 * verified against. Requesting any other CRS from the WFS is not supported: the registered
 * axis order differs per CRS (e.g. northing/easting for projected UTM zones such as
 * EPSG:25832) and has not been verified here, so a warning is logged instead of silently
 * misinterpreting the coordinates.
 */
public class GmlReader extends AbstractReader {

    private static final String GML_NS = "http://www.opengis.net/gml/3.2";
    private static final String WFS_NS = "http://www.opengis.net/wfs/2.0";

    private static final Set<String> GEOMETRY_ELEMENTS = new HashSet<>(Arrays.asList(
            "Point", "LineString", "Polygon", "MultiSurface", "MultiCurve", "MultiPoint"));

    private static final Pattern EPSG_CODE = Pattern.compile("EPSG:{1,2}(\\d+)$", Pattern.CASE_INSENSITIVE);

    private final Set<String> warnedCrs = new HashSet<>();
    /** {@code srsDimension} of the multi-geometry being parsed, for member geometries that don't set their own. */
    private int inheritedDimension = 2;
    /** {@code gml:id}s of features to leave out, e.g. ones already loaded into the target layer. */
    private final Set<String> skipFeatureIds;

    GmlReader() {
        this(Collections.emptySet());
    }

    private GmlReader(Set<String> skipFeatureIds) {
        // Restricts visibility, use parseDataSet
        this.skipFeatureIds = skipFeatureIds;
    }

    @Override
    protected DataSet doParseDataSet(InputStream source, ProgressMonitor progressMonitor) throws IllegalDataException {
        ds.setUploadPolicy(UploadPolicy.DISCOURAGED);
        try {
            XMLStreamReader parser = XmlUtils.newSafeXMLInputFactory().createXMLStreamReader(source);
            try {
                while (parser.hasNext()) {
                    if (parser.next() == XMLStreamConstants.START_ELEMENT && isElement(parser, WFS_NS, "member")) {
                        parseMember(parser);
                    }
                }
            } finally {
                parser.close();
            }
        } catch (XMLStreamException | IllegalArgumentException e) {
            throw new IllegalDataException(e);
        }
        // Lock the dataset: it is read-only reference data, never uploadable/editable, and this
        // is also how SnapToReferenceAction recognizes a layer as a reference source.
        getDataSet().lock();
        return getDataSet();
    }

    /**
     * Parse the given input source and return the dataset.
     * @param source the source input stream. Must not be null.
     * @param progressMonitor the progress monitor (currently unused, accepted for interface symmetry with other readers)
     * @return the dataset with the parsed data
     * @throws IllegalDataException if an error was found while parsing the data from the source
     */
    public static DataSet parseDataSet(InputStream source, ProgressMonitor progressMonitor) throws IllegalDataException {
        return new GmlReader().doParseDataSet(source, progressMonitor);
    }

    /**
     * Parse the given input source and return the dataset, leaving out the given features.
     * @param source the source input stream. Must not be null.
     * @param progressMonitor the progress monitor (currently unused, accepted for interface symmetry with other readers)
     * @param skipFeatureIds {@code gml:id}s of features to leave out, e.g. ones already loaded elsewhere
     * @return the dataset with the parsed data
     * @throws IllegalDataException if an error was found while parsing the data from the source
     */
    public static DataSet parseDataSet(InputStream source, ProgressMonitor progressMonitor, Set<String> skipFeatureIds)
            throws IllegalDataException {
        return new GmlReader(skipFeatureIds).doParseDataSet(source, progressMonitor);
    }

    private static boolean isElement(XMLStreamReader parser, String namespace, String localName) {
        return namespace.equals(parser.getNamespaceURI()) && localName.equals(parser.getLocalName());
    }

    private static void skipSubtree(XMLStreamReader parser) throws XMLStreamException {
        int depth = 1;
        while (depth > 0) {
            int event = parser.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
    }

    private void parseMember(XMLStreamReader parser) throws XMLStreamException, IllegalDataException {
        int event = parser.next();
        while (event != XMLStreamConstants.START_ELEMENT) {
            if (event == XMLStreamConstants.END_ELEMENT) {
                return; // empty member
            }
            event = parser.next();
        }
        String featureType = parser.getLocalName();
        String featureId = parser.getAttributeValue(GML_NS, "id");
        Map<String, String> tags = new LinkedHashMap<>();
        List<OsmPrimitive> geometries = new ArrayList<>();
        boolean skipped = featureId != null && skipFeatureIds.contains(featureId);
        if (skipped) {
            skipSubtree(parser);
        } else {
            parseElementContent(parser, tags, geometries);
        }

        while (!(parser.getEventType() == XMLStreamConstants.END_ELEMENT && isElement(parser, WFS_NS, "member"))) {
            parser.next();
        }

        if (skipped) {
            return;
        }
        if (geometries.isEmpty()) {
            Logging.info("GmlReader: " + featureType + (featureId != null ? (' ' + featureId) : "") + " has no supported geometry, skipped");
            return;
        }
        for (OsmPrimitive p : geometries) {
            if (featureId != null) {
                p.put("gml:id", featureId);
            }
            p.put("source:featuretype", featureType);
            for (Map.Entry<String, String> tag : tags.entrySet()) {
                if (!p.hasKey(tag.getKey())) {
                    p.put(tag.getKey(), tag.getValue());
                }
            }
        }
    }

    /**
     * Consumes the element the parser is currently positioned at (a {@code START_ELEMENT} event),
     * through to its matching {@code END_ELEMENT}. Recognized GML geometries are parsed and added
     * to {@code geometries}; any other leaf element becomes an entry in {@code tags}; anything else
     * (e.g. an application-schema wrapper element like {@code <geometrie>}) is descended into
     * transparently so nested geometries/tags are still found.
     */
    private void parseElementContent(XMLStreamReader parser, Map<String, String> tags, List<OsmPrimitive> geometries)
            throws XMLStreamException, IllegalDataException {
        String namespace = parser.getNamespaceURI();
        String localName = parser.getLocalName();
        if (GML_NS.equals(namespace) && GEOMETRY_ELEMENTS.contains(localName)) {
            parseGeometry(parser, localName).ifPresent(geometries::add);
            return;
        }
        if (GML_NS.equals(namespace)) {
            skipSubtree(parser);
            return;
        }
        StringBuilder text = new StringBuilder();
        boolean hasChildElement = false;
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                hasChildElement = true;
                parseElementContent(parser, tags, geometries);
            } else if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) {
                text.append(parser.getText());
            }
        }
        if (!hasChildElement) {
            String value = text.toString().trim();
            if (!value.isEmpty()) {
                tags.putIfAbsent(localName, value);
            }
        }
    }

    private Optional<? extends OsmPrimitive> parseGeometry(XMLStreamReader parser, String localName)
            throws XMLStreamException, IllegalDataException {
        switch (localName) {
            case "Point":
                return parsePoint(parser);
            case "LineString":
                return parseLineString(parser);
            case "Polygon":
                return parsePolygon(parser);
            default:
                break;
        }
        // Multi-geometries: their srsDimension applies to the member geometries inside them
        // (e.g. BD TOPO sets srsDimension="3" only on gml:MultiSurface, not on each gml:Polygon).
        int outerDimension = inheritedDimension;
        inheritedDimension = getDimension(parser);
        try {
            switch (localName) {
                case "MultiSurface":
                    return parseMultiSurface(parser);
                case "MultiCurve":
                    return parseMultiCurve(parser);
                case "MultiPoint":
                    return parseMultiPoint(parser);
                default:
                    skipSubtree(parser);
                    return Optional.empty();
            }
        } finally {
            inheritedDimension = outerDimension;
        }
    }

    private Optional<Node> parsePoint(XMLStreamReader parser) throws XMLStreamException {
        warnIfUnverifiedCrs(parser.getAttributeValue(null, "srsName"));
        int dimension = getDimension(parser);
        LatLon coor = null;
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "pos")) {
                    List<LatLon> points = parsePosList(parser.getElementText(), dimension);
                    if (!points.isEmpty()) {
                        coor = points.get(0);
                    }
                } else {
                    skipSubtree(parser);
                }
            }
        }
        return coor != null ? Optional.of(createNode(coor)) : Optional.empty();
    }

    private Optional<Way> parseLineString(XMLStreamReader parser) throws XMLStreamException {
        warnIfUnverifiedCrs(parser.getAttributeValue(null, "srsName"));
        int dimension = getDimension(parser);
        List<LatLon> coords = new ArrayList<>();
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "posList")) {
                    coords = parsePosList(parser.getElementText(), dimension);
                } else {
                    skipSubtree(parser);
                }
            }
        }
        return coords.isEmpty() ? Optional.empty() : Optional.of(createWay(coords, false));
    }

    private Optional<? extends OsmPrimitive> parsePolygon(XMLStreamReader parser) throws XMLStreamException {
        warnIfUnverifiedCrs(parser.getAttributeValue(null, "srsName"));
        int dimension = getDimension(parser);
        List<LatLon> exterior = new ArrayList<>();
        List<List<LatLon>> interiors = new ArrayList<>();
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "exterior")) {
                    exterior = parseRingMember(parser, dimension);
                } else if (isElement(parser, GML_NS, "interior")) {
                    List<LatLon> ring = parseRingMember(parser, dimension);
                    if (!ring.isEmpty()) {
                        interiors.add(ring);
                    }
                } else {
                    skipSubtree(parser);
                }
            }
        }
        if (exterior.isEmpty()) {
            return Optional.empty();
        }
        Way outerWay = createWay(exterior, true);
        if (interiors.isEmpty()) {
            return Optional.of(outerWay);
        }
        Relation multipolygon = new Relation();
        multipolygon.addMember(new RelationMember("outer", outerWay));
        for (List<LatLon> ring : interiors) {
            multipolygon.addMember(new RelationMember("inner", createWay(ring, true)));
        }
        multipolygon.put("type", "multipolygon");
        getDataSet().addPrimitive(multipolygon);
        return Optional.of(multipolygon);
    }

    private List<LatLon> parseRingMember(XMLStreamReader parser, int dimension) throws XMLStreamException {
        List<LatLon> coords = new ArrayList<>();
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "LinearRing")) {
                    coords = parseLinearRing(parser, dimension);
                } else {
                    skipSubtree(parser);
                }
            }
        }
        return coords;
    }

    private List<LatLon> parseLinearRing(XMLStreamReader parser, int dimension) throws XMLStreamException {
        List<LatLon> coords = new ArrayList<>();
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "posList")) {
                    coords = parsePosList(parser.getElementText(), dimension);
                } else {
                    skipSubtree(parser);
                }
            }
        }
        return coords;
    }

    private Optional<? extends OsmPrimitive> parseMultiSurface(XMLStreamReader parser) throws XMLStreamException {
        List<OsmPrimitive> polygons = new ArrayList<>();
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "surfaceMember")) {
                    parseSurfaceMember(parser).ifPresent(polygons::add);
                } else {
                    skipSubtree(parser);
                }
            }
        }
        if (polygons.isEmpty()) {
            return Optional.empty();
        }
        if (polygons.size() == 1) {
            return Optional.of(polygons.get(0));
        }
        Relation multipolygon = new Relation();
        for (OsmPrimitive p : polygons) {
            multipolygon.addMember(new RelationMember("outer", p));
        }
        multipolygon.put("type", "multipolygon");
        getDataSet().addPrimitive(multipolygon);
        return Optional.of(multipolygon);
    }

    private Optional<? extends OsmPrimitive> parseSurfaceMember(XMLStreamReader parser) throws XMLStreamException {
        Optional<? extends OsmPrimitive> result = Optional.empty();
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "Polygon")) {
                    result = parsePolygon(parser);
                } else {
                    skipSubtree(parser);
                }
            }
        }
        return result;
    }

    private Optional<? extends OsmPrimitive> parseMultiCurve(XMLStreamReader parser) throws XMLStreamException {
        List<Way> ways = new ArrayList<>();
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "curveMember")) {
                    parseCurveMember(parser).ifPresent(ways::add);
                } else {
                    skipSubtree(parser);
                }
            }
        }
        if (ways.isEmpty()) {
            return Optional.empty();
        }
        if (ways.size() == 1) {
            return Optional.of(ways.get(0));
        }
        Relation relation = new Relation();
        for (Way w : ways) {
            relation.addMember(new RelationMember("", w));
        }
        getDataSet().addPrimitive(relation);
        return Optional.of(relation);
    }

    private Optional<Way> parseCurveMember(XMLStreamReader parser) throws XMLStreamException {
        Optional<Way> result = Optional.empty();
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "LineString")) {
                    result = parseLineString(parser);
                } else {
                    skipSubtree(parser);
                }
            }
        }
        return result;
    }

    private Optional<? extends OsmPrimitive> parseMultiPoint(XMLStreamReader parser) throws XMLStreamException {
        List<Node> nodes = new ArrayList<>();
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "pointMember")) {
                    parsePointMember(parser).ifPresent(nodes::add);
                } else {
                    skipSubtree(parser);
                }
            }
        }
        if (nodes.isEmpty()) {
            return Optional.empty();
        }
        if (nodes.size() == 1) {
            return Optional.of(nodes.get(0));
        }
        Relation relation = new Relation();
        for (Node n : nodes) {
            relation.addMember(new RelationMember("", n));
        }
        getDataSet().addPrimitive(relation);
        return Optional.of(relation);
    }

    private Optional<Node> parsePointMember(XMLStreamReader parser) throws XMLStreamException {
        Optional<Node> result = Optional.empty();
        while (true) {
            int event = parser.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                if (isElement(parser, GML_NS, "Point")) {
                    result = parsePoint(parser);
                } else {
                    skipSubtree(parser);
                }
            }
        }
        return result;
    }

    /** The geometry's own {@code srsDimension}, else the one of the multi-geometry it is in, else 2. */
    private int getDimension(XMLStreamReader parser) {
        String dim = parser.getAttributeValue(null, "srsDimension");
        if (dim != null) {
            try {
                return Integer.parseInt(dim);
            } catch (NumberFormatException e) {
                Logging.trace(e);
            }
        }
        return inheritedDimension;
    }

    /**
     * Parses a {@code gml:pos}/{@code gml:posList} text value into (lat, lon) pairs, ignoring any
     * further (e.g. elevation) ordinates per coordinate tuple.
     */
    private static List<LatLon> parsePosList(String text, int dimension) {
        String[] tokens = text.trim().isEmpty() ? new String[0] : text.trim().split("\\s+");
        int step = Math.max(dimension, 2);
        List<LatLon> points = new ArrayList<>(tokens.length / step);
        for (int i = 0; i + 1 < tokens.length; i += step) {
            double lat = Double.parseDouble(tokens[i]);
            double lon = Double.parseDouble(tokens[i + 1]);
            points.add(new LatLon(lat, lon));
        }
        return points;
    }

    private void warnIfUnverifiedCrs(String srsName) {
        if (srsName == null || warnedCrs.contains(srsName)) {
            return;
        }
        Matcher m = EPSG_CODE.matcher(srsName);
        String code = m.find() ? m.group(1) : null;
        if (!"4326".equals(code) && !"4258".equals(code)) {
            warnedCrs.add(srsName);
            Logging.warn("GmlReader: axis order for CRS '" + srsName + "' has not been verified; "
                    + "coordinates are being interpreted as (lat, lon), which is only confirmed correct "
                    + "for EPSG:4326 and EPSG:4258.");
        }
    }

    private Node createNode(LatLon latlon) {
        List<Node> existing = getDataSet().searchNodes(new BBox(latlon, latlon));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        Node node = new Node(latlon);
        getDataSet().addPrimitive(node);
        return node;
    }

    private Way createWay(List<LatLon> coords, boolean autoClose) {
        Way way = new Way();
        getDataSet().addPrimitive(way);
        List<Node> nodes = new ArrayList<>(coords.size() + 1);
        Node last = null;
        for (LatLon ll : coords) {
            Node n = createNode(ll);
            if (n != last) {
                nodes.add(n);
            }
            last = n;
        }
        if (autoClose && nodes.size() > 1 && nodes.get(0) != nodes.get(nodes.size() - 1)) {
            nodes.add(nodes.get(0));
        }
        way.setNodes(nodes);
        return way;
    }
}
