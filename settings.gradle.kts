// SPDX-FileCopyrightText: josm-wfs-layers contributors
//
// SPDX-License-Identifier: GPL-2.0-or-later

rootProject.name = "josm-wfs-layers"

// gradle-josm-plugin 0.8.2 uses a Gradle API removed in Gradle 9. Without a wrapper to pin the
// version, stop here with a clear message instead of failing later with an obscure plugin error.
val gradleMajor = org.gradle.util.GradleVersion.current().baseVersion.version.substringBefore('.')
if (gradleMajor != "8") {
    throw GradleException("This build needs Gradle 8.x (found ${gradle.gradleVersion}). "
            + "E.g. `brew install gradle@8`, then run `\$(brew --prefix gradle@8)/bin/gradle build`.")
}
