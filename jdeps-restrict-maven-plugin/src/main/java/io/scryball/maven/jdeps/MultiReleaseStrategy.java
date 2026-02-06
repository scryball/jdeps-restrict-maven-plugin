package io.scryball.maven.jdeps;

/**
 * Strategy for handling multi-release JARs during jdeps analysis.
 */
public enum MultiReleaseStrategy {
    /**
     * Use the current JDK's version for multi-release analysis.
     */
    RUNTIME,

    /**
     * Analyze all versions found in multi-release JARs.
     * Requires the current JDK to be at least as new as the highest version found.
     */
    ALL,

    /**
     * Use a specific Java version (set via {@code multiReleaseVersion} parameter).
     */
    SPECIFIC
}
