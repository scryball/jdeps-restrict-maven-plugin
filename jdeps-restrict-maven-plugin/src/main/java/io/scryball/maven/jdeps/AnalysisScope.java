package io.scryball.maven.jdeps;

/**
 * Defines the scope of dependency analysis for the jdeps check.
 */
public enum AnalysisScope {
    /**
     * Analyze only the project's own classes.
     */
    PROJECT_ONLY,

    /**
     * Analyze project classes and direct dependencies.
     */
    DIRECT_DEPS,

    /**
     * Analyze project classes and all transitive dependencies.
     */
    ALL
}
