package io.scryball.maven.jdeps;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Maven plugin goal that analyzes Java module dependencies using jdeps
 * and fails the build if any disallowed modules are used.
 */
@Mojo(
        name = "check",
        defaultPhase = LifecyclePhase.VERIFY,
        requiresDependencyResolution = ResolutionScope.COMPILE_PLUS_RUNTIME,
        threadSafe = true
)
public class JdepsRestrictMojo extends AbstractMojo {

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    /**
     * List of allowed modules. Use {@code combine.children="append"} in child POMs
     * to accumulate modules across the hierarchy.
     */
    @Parameter(property = "jdeps.allowedModules")
    private List<String> allowedModules;

    /**
     * The scope of analysis.
     * <ul>
     *   <li>PROJECT_ONLY - Only analyze the project's own classes</li>
     *   <li>DIRECT_DEPS - Analyze project classes and direct dependencies</li>
     *   <li>ALL - Analyze project classes and all transitive dependencies (default)</li>
     * </ul>
     */
    @Parameter(property = "jdeps.scope", defaultValue = "ALL")
    private AnalysisScope scope;

    /**
     * Skip the jdeps check.
     */
    @Parameter(property = "jdeps.skip", defaultValue = "false")
    private boolean skip;

    /**
     * Strategy for handling multi-release JARs.
     * <ul>
     *   <li>RUNTIME - Use the current JDK's version (default)</li>
     *   <li>ALL - Analyze all versions found in multi-release JARs</li>
     *   <li>SPECIFIC - Use a specific version (requires multiReleaseVersion)</li>
     * </ul>
     */
    @Parameter(property = "jdeps.multiReleaseStrategy", defaultValue = "RUNTIME")
    private MultiReleaseStrategy multiReleaseStrategy;

    /**
     * Specific Java version to use for multi-release analysis.
     * Only used when multiReleaseStrategy is SPECIFIC.
     */
    @Parameter(property = "jdeps.multiReleaseVersion")
    private Integer multiReleaseVersion;

    /**
     * Whether to fail the build when jdeps encounters an error (e.g., missing modules).
     * When set to false, jdeps errors are logged as warnings and the check continues
     * with whatever modules were successfully detected.
     */
    @Parameter(property = "jdeps.failOnJdepsError", defaultValue = "true")
    private boolean failOnJdepsError;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip) {
            getLog().info("Skipping jdeps-restrict check");
            return;
        }

        if ("pom".equals(project.getPackaging())) {
            getLog().info("Skipping jdeps-restrict check for POM packaging");
            return;
        }

        File classesDir = new File(project.getBuild().getOutputDirectory());
        if (!classesDir.exists()) {
            getLog().warn("Classes directory does not exist: " + classesDir + ". Skipping check.");
            return;
        }

        Set<String> allowedModuleSet = allowedModules != null
                ? new HashSet<>(allowedModules)
                : new HashSet<>();

        if (allowedModuleSet.isEmpty()) {
            getLog().warn("No allowed modules configured. All modules will be considered violations.");
        } else {
            getLog().debug("Allowed modules: " + allowedModuleSet);
        }

        // Collect dependency JARs based on scope
        List<File> dependencyJars = collectDependencyJars();
        getLog().info("Analyzing with scope " + scope + ": " + dependencyJars.size() + " dependency JARs");

        // Run jdeps
        JdepsRunner runner = new JdepsRunner(getLog(), failOnJdepsError);
        Set<String> requiredModules = runner.run(classesDir, dependencyJars, multiReleaseStrategy, multiReleaseVersion);
        getLog().info("Required modules: " + requiredModules);

        // Check for violations
        List<ModuleViolation> violations = findViolations(requiredModules, allowedModuleSet);

        if (!violations.isEmpty()) {
            getLog().error("Module dependency violations found:");
            for (ModuleViolation violation : violations) {
                getLog().error("  - " + violation);
            }
            getLog().error("");
            getLog().error("Allowed modules: " + allowedModuleSet);
            getLog().error("");
            getLog().error("To fix this, either:");
            getLog().error("  1. Remove the code that requires the disallowed module(s)");
            getLog().error("  2. Add the module(s) to <allowedModules> in the appropriate POM");
            getLog().error("     Use combine.children=\"append\" in child POMs to extend the parent list");

            throw new MojoFailureException("Found " + violations.size() +
                    " module dependency violation(s). See above for details.");
        }

        getLog().info("jdeps-restrict check passed. All " + requiredModules.size() +
                " required modules are allowed.");
    }

    private List<File> collectDependencyJars() {
        List<File> jars = new ArrayList<>();

        if (scope == AnalysisScope.PROJECT_ONLY) {
            return jars;
        }

        Set<Artifact> artifacts = project.getArtifacts();
        // Get direct deps once outside the loop for efficiency
        Set<Artifact> directDeps = (scope == AnalysisScope.DIRECT_DEPS)
                ? project.getDependencyArtifacts()
                : null;

        for (Artifact artifact : artifacts) {
            if (artifact.getFile() != null && artifact.getFile().exists()
                    && artifact.getFile().getName().endsWith(".jar")) {
                if (scope == AnalysisScope.DIRECT_DEPS) {
                    // For DIRECT_DEPS, only include direct dependencies
                    if (directDeps != null && directDeps.contains(artifact)) {
                        jars.add(artifact.getFile());
                    }
                } else {
                    // ALL scope - include everything
                    jars.add(artifact.getFile());
                }
            }
        }

        return jars;
    }

    private List<ModuleViolation> findViolations(Set<String> requiredModules, Set<String> allowedModules) {
        return requiredModules.stream()
                .filter(module -> !allowedModules.contains(module))
                .map(module -> new ModuleViolation(module, null))
                .collect(Collectors.toList());
    }
}
