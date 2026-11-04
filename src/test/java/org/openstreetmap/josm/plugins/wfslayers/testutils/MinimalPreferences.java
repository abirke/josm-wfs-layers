// SPDX-FileCopyrightText: josm-wfs-layers contributors
// SPDX-License-Identifier: GPL-2.0-or-later
package org.openstreetmap.josm.plugins.wfslayers.testutils;

import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.openstreetmap.josm.data.Preferences;
import org.openstreetmap.josm.data.preferences.JosmBaseDirectories;
import org.openstreetmap.josm.data.preferences.JosmUrls;
import org.openstreetmap.josm.data.projection.ProjectionRegistry;
import org.openstreetmap.josm.data.projection.Projections;
import org.openstreetmap.josm.spi.preferences.Config;

/**
 * Initializes a throwaway, in-memory {@link Preferences} instance and a projection (Mercator)
 * before each test.
 * <p>
 * Needed because {@link org.openstreetmap.josm.data.osm.OsmPrimitive}'s static initializer
 * (via {@code compileDirectionKeys}) reads {@code Config.getPref()}, and commands like
 * {@link org.openstreetmap.josm.command.MoveCommand} need {@link ProjectionRegistry#getProjection()}
 * - so even tests that never touch preferences/projection directly fail with a
 * {@code NullPointerException}/{@code ExceptionInInitializerError} if neither is ever set up,
 * which they aren't outside a full JOSM instance. Standalone equivalent of JOSM core's internal
 * {@code @BasicPreferences}/{@code @Projection} test annotations, which aren't available to
 * this project.
 */
public class MinimalPreferences implements BeforeEachCallback {
    @Override
    public void beforeEach(ExtensionContext context) {
        if (Config.getPref() == null) {
            Preferences pref = Preferences.main();
            pref.enableSaveOnPut(false);
            pref.resetToInitialState();
            Config.setPreferencesInstance(pref);
            Config.setBaseDirectoriesProvider(JosmBaseDirectories.getInstance());
            Config.setUrlsProvider(JosmUrls.getInstance());
        }
        if (ProjectionRegistry.getProjection() == null) {
            ProjectionRegistry.setProjection(Projections.getProjectionByCode("EPSG:3857"));
        }
    }
}
