// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.data;

import java.awt.geom.Path2D;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import org.openstreetmap.gui.jmapviewer.Coordinate;
import org.openstreetmap.josm.data.Bounds;
import org.openstreetmap.josm.data.StructUtils.StructEntry;
import org.openstreetmap.josm.data.coor.LatLon;
import org.openstreetmap.josm.data.imagery.Shape;
import org.openstreetmap.josm.data.sources.SourceBounds;
import org.openstreetmap.josm.tools.Utils;

/**
 * Describes one configured WFS source: a base URL, a feature type to request
 * from it, and the CRS to request coordinates in.
 * <p>
 * This is intentionally minimal (unlike {@link org.openstreetmap.josm.data.imagery.ImageryInfo})
 * since a WFS source has none of imagery's tiling/zoom-level concerns. The shape
 * mirrors how imagery sources are configured and persisted (see
 * {@link org.openstreetmap.josm.data.imagery.ImageryLayerInfo}) so that a future online source
 * list (e.g. mirroring the imagery editor layer index) can be added without reworking how
 * sources are stored or consumed.
 */
public class WFSSourceEntry {
    /** WFS request parameters (lower case; WFS parameter names are case-insensitive) set by the plugin itself. */
    private static final Set<String> WFS_PARAMETERS = new HashSet<>(Arrays.asList(
            "service", "version", "acceptversions", "request", "typename", "typenames", "srsname", "bbox",
            "outputformat", "count", "maxfeatures", "startindex", "resulttype", "propertyname", "filter"));

    /** Display name of this source */
    @StructEntry public String name = "";
    /** Base WFS URL, without any query string (e.g. {@code https://example.org/wfs}) */
    @StructEntry public String url = "";
    /** The {@code typeNames} value to request, e.g. {@code ave:GebaeudeBauwerk} */
    @StructEntry public String typeName = "";
    /**
     * The CRS to request coordinates in, e.g. {@code urn:ogc:def:crs:EPSG::4326}. Coordinates
     * are parsed by {@link org.openstreetmap.josm.plugins.wfslayers.io.GmlReader} as
     * (lat, lon), which has only been verified correct for EPSG:4326/4258.
     */
    @StructEntry public String crs = "urn:ogc:def:crs:EPSG::4326";

    /**
     * The area this source has data for, from the source index (see
     * {@link org.openstreetmap.josm.plugins.wfslayers.io.WfsSourceIndexReader}), or
     * {@code null} if it isn't limited to one. Not persisted: user-added sources have none.
     */
    private SourceBounds bounds;

    /**
     * Constructs a new, empty {@code WFSSourceEntry}. Required for {@link org.openstreetmap.josm.data.StructUtils}.
     */
    public WFSSourceEntry() {
        // See javadoc
    }

    /**
     * Constructs a new {@code WFSSourceEntry}.
     * @param name display name
     * @param url base WFS URL, without any query string
     * @param typeName the {@code typeNames} value to request
     * @param crs the CRS to request coordinates in
     */
    public WFSSourceEntry(String name, String url, String typeName, String crs) {
        this.name = name;
        this.url = url;
        this.typeName = typeName;
        this.crs = crs;
    }

    /**
     * Gets the area this source has data for.
     * @return the area, or {@code null} if it isn't limited to one
     */
    public SourceBounds getBounds() {
        return bounds;
    }

    /**
     * Sets the area this source has data for.
     * @param bounds the area, or {@code null} if it isn't limited to one
     */
    public void setBounds(SourceBounds bounds) {
        this.bounds = bounds;
    }

    /**
     * Whether this source has data at a position, i.e. it's inside the source's bounds and, if
     * the bounds have shapes, inside one of them.
     * @param pos the position
     * @return {@code true} if the source has data there (always, if it isn't limited to an area)
     */
    public boolean contains(LatLon pos) {
        if (bounds == null) {
            return true;
        }
        List<Shape> shapes = bounds.getShapes();
        return bounds.contains(pos) && (Utils.isEmpty(shapes) || shapes.stream().anyMatch(s -> s.contains(pos)));
    }

    /**
     * Whether this source may have data in an area, i.e. the area overlaps the source's bounds
     * and, if the bounds have shapes, one of them.
     * @param area the area
     * @return {@code true} if the source may have data there (always, if it isn't limited to an area)
     */
    public boolean covers(Bounds area) {
        if (bounds == null) {
            return true;
        }
        if (!bounds.intersects(area)) {
            return false;
        }
        List<Shape> shapes = bounds.getShapes();
        return Utils.isEmpty(shapes) || shapes.stream().anyMatch(s -> intersects(s, area));
    }

    private static boolean intersects(Shape shape, Bounds area) {
        // In plain lon/lat, like Shape itself - fine for the small, regional shapes of WFS sources.
        Path2D.Double path = new Path2D.Double();
        for (Coordinate c : shape.getPoints()) {
            if (path.getCurrentPoint() == null) {
                path.moveTo(c.getLon(), c.getLat());
            } else {
                path.lineTo(c.getLon(), c.getLat());
            }
        }
        path.closePath();
        return path.intersects(area.getMinLon(), area.getMinLat(), area.getWidth(), area.getHeight());
    }

    /**
     * Removes the standard WFS request parameters ({@code service}, {@code request},
     * {@code typeNames}, {@code bbox}, ...) from a URL, e.g. one pasted from a GetCapabilities
     * link, so the plugin's own parameters can be appended without conflicting. Other
     * parameters (an API key, a map name, ...) are kept.
     * @param url a WFS URL, with or without a query string
     * @return the URL without standard WFS parameters (and without a trailing {@code ?})
     */
    public static String toBaseUrl(String url) {
        int query = url.indexOf('?');
        if (query < 0) {
            return url;
        }
        StringBuilder kept = new StringBuilder();
        for (String param : url.substring(query + 1).split("&")) {
            String key = param.split("=", 2)[0].toLowerCase(Locale.ROOT);
            if (!param.isEmpty() && !WFS_PARAMETERS.contains(key)) {
                kept.append(kept.length() == 0 ? "" : "&").append(param);
            }
        }
        String path = url.substring(0, query);
        return kept.length() == 0 ? path : path + '?' + kept;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof WFSSourceEntry)) return false;
        WFSSourceEntry that = (WFSSourceEntry) o;
        return Objects.equals(name, that.name) && Objects.equals(url, that.url)
                && Objects.equals(typeName, that.typeName) && Objects.equals(crs, that.crs);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, url, typeName, crs);
    }

    @Override
    public String toString() {
        return "WFSSourceEntry{name=" + name + ", url=" + url + ", typeName=" + typeName + ", crs=" + crs + '}';
    }
}
