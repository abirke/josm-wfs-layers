# josm-wfs-layers

Add read-only WFS layers to JOSM and snap existing OSM ways onto their shapes.

Many authorities publish official building footprints and other geometries through a WFS
(Web Feature Service). In OSM, the same buildings are often traced roughly from imagery, a little
off or with outdated shapes. This JOSM plugin loads the reference data as a separate, locked layer
next to your OSM data. You then reshape an existing OSM way onto the reference geometry with one
click. You don't have to redraw it, so the way keeps its id, tags and history.

<p>
  <img src="docs/snap-offset-building.gif" width="400" alt="Snapping a slightly offset building onto its reference outline">
  <img src="docs/snap-rough-building.gif" width="400" alt="Snapping a roughly drawn building onto a larger, rotated reference outline">
</p>

## Features

- **WFS layer:** loads features from a WFS 2.0 server (GML 3.2) into a locked layer,
  which can't be edited or merged into your OSM data by accident. JOSM also warns you if you try to
  upload it.
- **Auto-load when panning:** like an imagery layer, the reference layer loads data for the
  visible area as you move the map, from zoom level 16 up. You can switch this off in the layer's
  context menu.
- **Snap to reference:** reshapes an OSM way onto a reference way's geometry. It moves existing
  nodes as little as possible, keeps tagged or shared nodes (entrances, walls shared with a
  neighbour) and moves them onto the new outline. It only adds or deletes nodes where needed.
  Each snap is a single step you can undo.
- **Snap to reference mode (shortcut V):** click the reference way, then the OSM way. You can also drag
  from one to the other. The mode stays active, so you can work through a street building by
  building.
- **GML import:** WFS responses saved as `.gml` files (also gzip/bzip2/xz/zip-compressed) can be
  opened directly with **File → Open**.

## Using it

1. Open or download some OSM data, then choose **File → Add WFS layer...**.
2. The first time, add a source: a name, the WFS base URL (a GetCapabilities link works too, since
   the standard WFS parameters are stripped) and the CRS. The plugin then offers the server's
   feature types to choose from. Sources are saved for next time.
3. Press **V** (or pick the "Snap to reference" icon in the mode toolbar), click a reference way,
   then click the OSM way to reshape. **Tools → Snap to reference** does the same for a way you've selected in
   each layer.

Coordinate axis order has only been verified for EPSG:4326 and EPSG:4258 so far, so prefer one of
those as the CRS.

## WFS sources in the Imagery menu

Like imagery, WFS sources can come from an index file. The Imagery menu then lists the ones
available at the center of the map, and each layer only loads data inside its source's area.

The index uses the same format as JOSM's imagery index
([josm.openstreetmap.de/maps](https://josm.openstreetmap.de/maps)), with `<type>wfs</type>`.
JOSM core skips such entries, so WFS and imagery entries can even share a file:

```xml
<imagery xmlns="http://josm.openstreetmap.de/maps-1.0">
  <entry>
    <name>NRW buildings</name>
    <type>wfs</type>
    <url><![CDATA[https://www.wfs.nrw.de/geobasis/wfs_nw_alkis_vereinfacht]]></url>
    <default-layers>
      <layer name="ave:GebaeudeBauwerk"/>   <!-- the feature type; several give several sources -->
    </default-layers>
    <projections>
      <code>EPSG:4326</code>                <!-- the CRS to request; default EPSG:4326 -->
    </projections>
    <bounds min-lat="50.3" min-lon="5.8" max-lat="52.6" max-lon="9.5">
      <shape>                               <!-- optional, as for imagery -->
        <point lat="50.3" lon="5.8"/>
        ...
      </shape>
    </bounds>
  </entry>
</imagery>
```

An entry without `<bounds>` is offered everywhere. Other elements, such as attribution or
mirrors, are ignored for now.

WFS sources are read from the same index files as imagery: the `imagery.layers.sites` list in
**Edit → Preferences → Advanced Preferences**, by default just JOSM's own index. To add your own
index, add its URL (or a local file name) to that list and restart JOSM. Keep the default entry
in the list too, or JOSM loses its own imagery sources. Like the imagery index, it's cached for a
day, and an index JOSM already downloaded for imagery isn't downloaded again.

## Data licensing

Only use reference data whose licence allows using it in OpenStreetMap, or for which you have
explicit permission. Check the
[OSM wiki on import/source compatibility](https://wiki.openstreetmap.org/wiki/Import/ODbL_Compatibility)
before you start, and name the source in your changeset's `source` tag. Snapping ways onto a
geometry copies that geometry into OSM just as much as importing it would.

## Installing into your JOSM

1. Build the plugin jar. This needs Gradle 8.x (not 9), for example from Homebrew:
   ```
   brew install gradle@8
   $(brew --prefix gradle@8)/bin/gradle build
   ```
   (Gradle needs a JDK it supports to run itself - if `java -version` shows newer than 24,
   `export JAVA_HOME=/path/to/a/jdk-17-or-similar` first.)
2. Copy the jar into your JOSM plugins folder:
   ```
   cp build/dist/wfslayers.jar ~/.josm/plugins/
   ```
3. Restart JOSM, then open **Edit → Preferences → Plugins**, find **wfslayers** in the list,
   tick it, and click OK (restart again if it asks).

You should now have "Add WFS layer..." in the File menu (below "Download parent
ways/relations..."), "Snap to reference" in the Tools menu, plus the same as a tool in the mode toolbar
(shortcut: V).

While a locked WFS layer is shown, dragging a single node with the normal select/move
mode also snaps it onto reference nodes: bring a node within 10 screen pixels of a WFS node and
it jumps onto it (the snap releases again as soon as you drag out of range). The whole drag
remains a single undo step.

## Development

With Gradle 8 (see above):

- `gradle test` runs the unit tests.
- `gradle runJosm` starts a separate JOSM with the freshly built plugin enabled. It uses temporary
  preferences under `build/.josm/`, so your own JOSM profile isn't touched.

## Releasing

Push a version tag, e.g. `git tag v1.0.0 && git push origin v1.0.0`. The release workflow builds
the plugin with `Plugin-Version: 1.0.0`, runs the tests and publishes a GitHub release with
`wfslayers.jar` attached. JOSM's plugin list picks up the latest release through this line on
[PluginsSource](https://josm.openstreetmap.de/wiki/PluginsSource):

```
* https://github.com/<owner>/josm-wfs-layers/releases/latest/download/wfslayers.jar
```

## Translations

User-facing texts go through JOSM's `tr()`, and translations live in `src/main/po/` as gettext
`.po` files (so far: German). The build compiles them into the plugin jar, including the
translated plugin description.

To add a language, or update one after texts changed (with Gradle 8 and GNU gettext installed):

1. `gradle generatePot` extracts all texts into `build/i18n/pot/josm-plugin_wfslayers.pot`.
2. For a new language, `msginit -l xx -i build/i18n/pot/josm-plugin_wfslayers.pot -o src/main/po/xx.po`;
   for an existing one, `msgmerge -U src/main/po/xx.po build/i18n/pot/josm-plugin_wfslayers.pot`.
3. Translate, then run `gradle shortenPoFiles` (drops source line references) and `gradle build`.

## How this was made

This plugin was developed with AI coding assistants.

## License

GPL-2.0-or-later, see [LICENSES/](LICENSES/). Licensing is tracked per file following the
[REUSE](https://reuse.software) specification; `reuse lint` checks it, and so does CI.
