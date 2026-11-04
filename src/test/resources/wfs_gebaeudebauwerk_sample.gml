<?xml version="1.0" encoding="utf-8"?>
<!--
SPDX-FileCopyrightText: josm-wfs-layers contributors

SPDX-License-Identifier: GPL-2.0-or-later
-->
<!--
  Made-up sample in the structure of a WFS 2.0 GetFeature response for ALKIS
  ave:GebaeudeBauwerk (as served by Geobasis NRW): two invented buildings, each a gml:MultiSurface
  with one polygon, plus the usual ALKIS attributes.
-->
<wfs:FeatureCollection timeStamp="2026-01-01T12:00:00.000+01:00" numberReturned="2" numberMatched="unknown" xmlns="http://repository.gdi-de.org/schemas/adv/produkt/alkis-vereinfacht/2.0" xmlns:gml="http://www.opengis.net/gml/3.2" xmlns:wfs="http://www.opengis.net/wfs/2.0">
<wfs:boundedBy>
<gml:Envelope srsName="urn:ogc:def:crs:EPSG::4326" srsDimension="2">
<gml:lowerCorner>51.0001 7.0001</gml:lowerCorner>
<gml:upperCorner>51.0004 7.0009</gml:upperCorner>
</gml:Envelope>
</wfs:boundedBy>
<wfs:member>
<GebaeudeBauwerk gml:id="DENW00TEST000001">
<gml:identifier codeSpace="urn:adv:oid:">urn:adv:oid:DENW00TEST000001</gml:identifier>
<oid>DENW00TEST000001</oid>
<aktualit>2026-01-01Z</aktualit>
<geometrie>
<gml:MultiSurface gml:id="gebbau.id.1.geometrie.Geom_0" srsName="urn:ogc:def:crs:EPSG::4326" srsDimension="2">
<gml:surfaceMember>
<gml:Polygon gml:id="gebbau.id.1.geometrie.Geom_1">
<gml:exterior>
<gml:LinearRing>
<gml:posList>51.0001 7.0001 51.0001 7.0003 51.0003 7.0003 51.0003 7.0001 51.0001 7.0001</gml:posList>
</gml:LinearRing>
</gml:exterior>
</gml:Polygon>
</gml:surfaceMember>
</gml:MultiSurface>
</geometrie>
<gebnutzbez>Gebäude</gebnutzbez>
<funktion>Wohnhaus</funktion>
<gfkzshh>31001_1010</gfkzshh>
<gmdschl>00000000</gmdschl>
</GebaeudeBauwerk>
</wfs:member>
<wfs:member>
<GebaeudeBauwerk gml:id="DENW00TEST000002">
<gml:identifier codeSpace="urn:adv:oid:">urn:adv:oid:DENW00TEST000002</gml:identifier>
<oid>DENW00TEST000002</oid>
<aktualit>2026-01-01Z</aktualit>
<geometrie>
<gml:MultiSurface gml:id="gebbau.id.2.geometrie.Geom_0" srsName="urn:ogc:def:crs:EPSG::4326" srsDimension="2">
<gml:surfaceMember>
<gml:Polygon gml:id="gebbau.id.2.geometrie.Geom_1">
<gml:exterior>
<gml:LinearRing>
<gml:posList>51.0002 7.0006 51.0002 7.0009 51.0004 7.0009 51.0004 7.0006 51.0002 7.0006</gml:posList>
</gml:LinearRing>
</gml:exterior>
</gml:Polygon>
</gml:surfaceMember>
</gml:MultiSurface>
</geometrie>
<gebnutzbez>Gebäude</gebnutzbez>
<funktion>Garage</funktion>
<gfkzshh>31001_2463</gfkzshh>
<gmdschl>00000000</gmdschl>
</GebaeudeBauwerk>
</wfs:member>
</wfs:FeatureCollection>
