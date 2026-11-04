// SPDX-FileCopyrightText: josm-wfs-layers contributors
//
// SPDX-License-Identifier: GPL-2.0-or-later

// Built with gradle-josm-plugin (github.com/floscher/gradle-josm-plugin).
//
// gradle-josm-plugin 0.8.2 (2022) uses a Gradle API removed in Gradle 9, so it needs a Gradle
// 8.x to run (settings.gradle.kts stops right away with any other). There's deliberately no
// Gradle wrapper (no binaries in the repo), so install one, e.g. `brew install gradle@8` and run
// `$(brew --prefix gradle@8)/bin/gradle build`. Gradle 8.14 also needs a JDK it supports (up to
// Java 24): if your default `java` is newer than that (check with `java -version`), point
// JAVA_HOME at an older JDK first, e.g.:
//   export JAVA_HOME=/opt/homebrew/opt/openjdk@17

import java.net.URI

plugins {
    java
    `java-library`
    id("org.openstreetmap.josm") version "0.8.2"
}

group = "org.openstreetmap.josm.plugins"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

repositories {
    mavenCentral()
}

josm {
    pluginName = "wfslayers"
    // Compile/test against the current JOSM release, the one people actually run. Compiling
    // against an older one can bind calls to methods newer JOSM has removed -
    // e.g. LatLon.greatCircleDistance(LatLon), gone by 19613 - which only fails at runtime.
    josmCompileVersion = "19613"

    manifest {
        description = "Add read-only WFS layers (e.g. building footprints) and snap existing OSM ways onto their shapes"
        mainClass = "org.openstreetmap.josm.plugins.wfslayers.WfsLayersPlugin"
        minJosmVersion = "19067"
        // Everything the plugin sets up also works in an already running JOSM (map-dependent parts
        // attach via mapFrameInitialized, which core fires right away for an open map).
        canLoadAtRuntime = true
        // Compiled for Java 17 (see the toolchain above), while JOSM itself still runs on Java 11.
        minJavaVersion = 17
        author = "josm-wfs-layers contributors"
        iconPath = "images/mapmode/snaptoreference.svg"
        // The release workflow passes the repository's URL (-PpluginWebsite=...).
        findProperty("pluginWebsite")?.let { website = URI(it.toString()).toURL() }
    }
}

testing {
    suites {
        val test by getting(JvmTestSuite::class) {
            useJUnitJupiter()
        }
    }
}
