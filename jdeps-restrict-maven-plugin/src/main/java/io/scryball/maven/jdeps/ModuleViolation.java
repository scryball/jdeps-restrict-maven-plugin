package io.scryball.maven.jdeps;

/**
 * Represents a module dependency violation - a required module that is not in the allowed list.
 *
 * @param moduleName the name of the disallowed module
 * @param source     the source that requires this module (JAR or class path), may be null if undetermined
 */
public record ModuleViolation(String moduleName, String source) {

    @Override
    public String toString() {
        if (source != null && !source.isEmpty()) {
            return "Module '" + moduleName + "' (required by " + source + ")";
        }
        return "Module '" + moduleName + "'";
    }
}
