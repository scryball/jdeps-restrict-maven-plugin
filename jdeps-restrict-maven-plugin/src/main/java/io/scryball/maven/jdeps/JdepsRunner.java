package io.scryball.maven.jdeps;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.Log;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.module.ModuleDescriptor;
import java.lang.module.ModuleFinder;
import java.lang.module.ModuleReference;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;
import java.util.stream.Collectors;

/**
 * Executes the jdeps tool to analyze module dependencies.
 * Uses {@link ToolProvider} to invoke jdeps directly in-process.
 */
public class JdepsRunner {

    private static final String MULTI_RELEASE_PREFIX = "META-INF/versions/";

    // JDK's pattern for detecting version suffix in JAR filenames (from ModulePath.java)
    // Matches: -${VERSION} where VERSION is digits optionally followed by dot and more chars, at end of string
    // Examples that match: -1.0, -3.5.0, -2.6, -17
    // Examples that DON'T match: -999-SNAPSHOT (because -SNAPSHOT comes after, not at end)
    private static final Pattern DASH_VERSION = Pattern.compile("-(\\d+(\\..*)?)$");

    private final Log log;
    private final boolean failOnJdepsError;

    public JdepsRunner(Log log) {
        this(log, true);
    }

    public JdepsRunner(Log log, boolean failOnJdepsError) {
        this.log = log;
        this.failOnJdepsError = failOnJdepsError;
    }

    /**
     * Runs jdeps on the specified paths and returns the set of required modules.
     *
     * @param classesDir           the project's compiled classes directory
     * @param dependencyJars       list of dependency JAR files to include in analysis
     * @param strategy             the multi-release handling strategy
     * @param specificVersion      the specific version to use (only for SPECIFIC strategy)
     * @return the set of required module names
     * @throws MojoExecutionException if jdeps execution fails
     */
    public Set<String> run(File classesDir, List<File> dependencyJars,
                           MultiReleaseStrategy strategy, Integer specificVersion) throws MojoExecutionException {

        int currentJdkVersion = Runtime.version().feature();
        List<Integer> versionsToCheck = determineVersionsToCheck(
                classesDir, dependencyJars, strategy, specificVersion, currentJdkVersion);

        log.debug("Multi-release versions to check: " + versionsToCheck);

        Set<String> allModules = new HashSet<>();

        for (int version : versionsToCheck) {
            String output = runJdepsForVersion(classesDir, dependencyJars, version);
            Set<String> modules = parseModules(output);
            allModules.addAll(modules);
        }

        return allModules;
    }

    private List<Integer> determineVersionsToCheck(File classesDir, List<File> dependencyJars,
                                                    MultiReleaseStrategy strategy, Integer specificVersion,
                                                    int currentJdkVersion) throws MojoExecutionException {
        switch (strategy) {
            case RUNTIME:
                return List.of(currentJdkVersion);

            case SPECIFIC:
                if (specificVersion == null) {
                    throw new MojoExecutionException(
                            "multiReleaseVersion must be set when using SPECIFIC strategy");
                }
                if (specificVersion > currentJdkVersion) {
                    throw new MojoExecutionException(String.format(
                            "Cannot analyze for Java %d: current JDK is %d. " +
                            "Either use a newer JDK or set multiReleaseVersion to %d or lower.",
                            specificVersion, currentJdkVersion, currentJdkVersion));
                }
                return List.of(specificVersion);

            case ALL:
                Set<Integer> versions = findAllMultiReleaseVersions(dependencyJars);
                versions.add(currentJdkVersion); // Always include base version

                int maxVersion = versions.stream().max(Integer::compareTo).orElse(currentJdkVersion);
                if (maxVersion > currentJdkVersion) {
                    throw new MojoExecutionException(String.format(
                            "Cannot analyze all multi-release versions: found version %d but current JDK is %d.%n" +
                            "Options:%n" +
                            "  1. Use JDK %d or newer%n" +
                            "  2. Set <multiReleaseStrategy>RUNTIME</multiReleaseStrategy> to only check current JDK version%n" +
                            "  3. Set <multiReleaseStrategy>SPECIFIC</multiReleaseStrategy> with " +
                            "<multiReleaseVersion>%d</multiReleaseVersion>",
                            maxVersion, currentJdkVersion, maxVersion, currentJdkVersion));
                }

                return new ArrayList<>(new TreeSet<>(versions));

            default:
                throw new MojoExecutionException("Unknown strategy: " + strategy);
        }
    }

    private Set<Integer> findAllMultiReleaseVersions(List<File> jars) {
        Set<Integer> versions = new TreeSet<>();

        for (File jar : jars) {
            if (!jar.getName().endsWith(".jar")) {
                continue;
            }
            try (JarFile jarFile = new JarFile(jar)) {
                Enumeration<JarEntry> entries = jarFile.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (name.startsWith(MULTI_RELEASE_PREFIX)) {
                        String remainder = name.substring(MULTI_RELEASE_PREFIX.length());
                        int slashIndex = remainder.indexOf('/');
                        if (slashIndex > 0) {
                            String versionStr = remainder.substring(0, slashIndex);
                            try {
                                versions.add(Integer.parseInt(versionStr));
                            } catch (NumberFormatException e) {
                                // Ignore non-numeric directories
                            }
                        }
                    }
                }
            } catch (IOException e) {
                log.debug("Could not read JAR " + jar + ": " + e.getMessage());
            }
        }

        return versions;
    }

    /**
     * Checks if a JAR would have a valid automatic module name when placed on the module path.
     * Non-modular JARs become "automatic modules" with names derived from the filename.
     * This can fail if the name contains invalid Java identifiers (e.g., version numbers like "999").
     */
    // Package-private for testing
    boolean hasValidAutomaticModuleName(File jar) {
        if (!jar.getName().endsWith(".jar") || !jar.exists()) {
            return false;
        }

        // If it's a modular JAR (has module-info.class), it always has a valid module name
        if (isModularJar(jar)) {
            return true;
        }

        // Check for Automatic-Module-Name in manifest
        try (JarFile jarFile = new JarFile(jar)) {
            java.util.jar.Manifest manifest = jarFile.getManifest();
            if (manifest != null) {
                String autoModuleName = manifest.getMainAttributes().getValue("Automatic-Module-Name");
                if (autoModuleName != null && !autoModuleName.isEmpty()) {
                    // Has explicit automatic module name - validate it
                    return isValidModuleName(autoModuleName);
                }
            }
        } catch (IOException e) {
            log.debug("Could not read manifest from JAR: " + jar + ": " + e.getMessage());
        }

        // For non-modular JARs without Automatic-Module-Name, derive from filename
        // Java's algorithm (from ModulePath.java in JDK):
        // 1. Remove .jar extension
        // 2. Remove version suffix using DASH_VERSION pattern (must be at END of string)
        // 3. Replace non-alphanumeric with dots
        // 4. Collapse consecutive dots and remove leading/trailing dots
        // 5. Validate that each segment is a valid Java identifier
        String name = jar.getName();
        name = name.substring(0, name.length() - 4); // Remove .jar

        // Strip version suffix using JDK's pattern: -(digits(.*)?)$ at END of string
        // This matches: -1.0, -3.5.0, -2.6 but NOT -999-SNAPSHOT (SNAPSHOT comes after)
        Matcher matcher = DASH_VERSION.matcher(name);
        if (matcher.find()) {
            name = name.substring(0, matcher.start());
        }

        // Replace all non-alphanumeric chars with dots (matching JDK behavior)
        StringBuilder sb = new StringBuilder();
        for (char c : name.toCharArray()) {
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
            } else {
                sb.append('.');
            }
        }
        name = sb.toString();

        // Collapse consecutive dots and remove leading/trailing dots
        name = name.replaceAll("\\.+", ".").replaceAll("^\\.|\\.$", "");

        return isValidModuleName(name);
    }

    /**
     * Filters module-path JARs to exclude those that would cause jdeps to fail.
     * Handles two scenarios:
     * <ol>
     *   <li>Modular JARs with unsatisfied 'requires' (non-static) - jdeps fails with
     *       "Module X not found"</li>
     *   <li>Split packages - two modules contain the same package, which the Java module
     *       system doesn't allow on the module-path</li>
     * </ol>
     * Excluded JARs remain on class-path for type resolution but are not placed on
     * the module-path and not passed as direct arguments to jdeps.
     */
    // Package-private for testing
    List<File> resolveModulePath(List<File> candidateJars) {
        // Get available system module names
        Set<String> systemModules = ModuleLayer.boot().modules().stream()
                .map(Module::getName)
                .collect(Collectors.toSet());

        // Read module descriptors for all candidate JARs
        Map<File, ModuleDescriptor> jarDescriptors = new LinkedHashMap<>();
        Map<File, String> jarModuleNames = new LinkedHashMap<>();

        Set<File> excluded = new HashSet<>();

        for (File jar : candidateJars) {
            try {
                ModuleFinder finder = ModuleFinder.of(jar.toPath());
                for (ModuleReference ref : finder.findAll()) {
                    ModuleDescriptor desc = ref.descriptor();
                    jarDescriptors.put(jar, desc);
                    jarModuleNames.put(jar, desc.name());
                }
            } catch (Exception e) {
                // JARs that can't derive a module descriptor (e.g., invalid service
                // provider configurations) must be excluded from the module-path
                // since jdeps would also fail to process them.
                log.info("  Excluding from module-path (cannot derive module descriptor): " +
                        jar.getName());
                log.debug("    Reason: " + e.getMessage());
                excluded.add(jar);
            }
        }

        // Phase 1: Detect and exclude JARs involved in split packages.
        // The Java module system does not allow two modules on the module-path
        // to contain the same package.
        Map<String, List<File>> packageToJars = new LinkedHashMap<>();
        for (Map.Entry<File, ModuleDescriptor> entry : jarDescriptors.entrySet()) {
            File jar = entry.getKey();
            ModuleDescriptor desc = entry.getValue();
            for (String pkg : desc.packages()) {
                packageToJars.computeIfAbsent(pkg, k -> new ArrayList<>()).add(jar);
            }
        }

        for (Map.Entry<String, List<File>> entry : packageToJars.entrySet()) {
            List<File> jars = entry.getValue();
            if (jars.size() > 1) {
                for (File jar : jars) {
                    if (excluded.add(jar)) {
                        log.info("  Excluding from module-path (split package " +
                                entry.getKey() + "): " + jar.getName());
                    }
                }
            }
        }

        // Phase 2: Iteratively exclude JARs with unsatisfied requires.
        // This also cascades: if module A is excluded (e.g., split package),
        // and module B requires A, then B is also excluded.
        boolean changed = true;

        while (changed) {
            changed = false;

            // Compute currently available modules
            Set<String> availableModules = new HashSet<>(systemModules);
            for (Map.Entry<File, String> entry : jarModuleNames.entrySet()) {
                if (!excluded.contains(entry.getKey())) {
                    availableModules.add(entry.getValue());
                }
            }

            // Check each non-excluded modular JAR
            for (Map.Entry<File, ModuleDescriptor> entry : jarDescriptors.entrySet()) {
                File jar = entry.getKey();
                if (excluded.contains(jar)) {
                    continue;
                }

                ModuleDescriptor desc = entry.getValue();
                // Automatic modules don't have explicit requires that could fail
                if (desc.isAutomatic()) {
                    continue;
                }

                for (ModuleDescriptor.Requires req : desc.requires()) {
                    // Skip static (optional) requires - they don't cause jdeps failures
                    if (req.modifiers().contains(ModuleDescriptor.Requires.Modifier.STATIC)) {
                        continue;
                    }
                    if (!availableModules.contains(req.name())) {
                        log.info("  Excluding from module-path (requires missing module " +
                                req.name() + "): " + jar.getName());
                        excluded.add(jar);
                        changed = true;
                        break;
                    }
                }
            }
        }

        return candidateJars.stream()
                .filter(jar -> !excluded.contains(jar))
                .collect(Collectors.toList());
    }

    /**
     * Checks if a module name is valid (each segment is a valid Java identifier).
     */
    private boolean isValidModuleName(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        for (String segment : name.split("\\.")) {
            if (segment.isEmpty()) {
                continue;
            }
            // First character must be a letter or underscore (not a digit!)
            char first = segment.charAt(0);
            if (!Character.isLetter(first) && first != '_') {
                return false;
            }
            // Remaining characters must be letters, digits, or underscores
            for (int i = 1; i < segment.length(); i++) {
                char c = segment.charAt(i);
                if (!Character.isLetterOrDigit(c) && c != '_') {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Checks if a JAR file is a modular JAR (contains module-info.class).
     */
    // Package-private for testing
    boolean isModularJar(File jar) {
        if (!jar.getName().endsWith(".jar") || !jar.exists()) {
            return false;
        }
        try (JarFile jarFile = new JarFile(jar)) {
            // Check for module-info.class at the root
            if (jarFile.getEntry("module-info.class") != null) {
                return true;
            }
            // Also check in multi-release versions
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.startsWith(MULTI_RELEASE_PREFIX) && name.endsWith("/module-info.class")) {
                    return true;
                }
            }
        } catch (IOException e) {
            log.debug("Could not check if JAR is modular: " + jar + ": " + e.getMessage());
        }
        return false;
    }

    private String runJdepsForVersion(File classesDir, List<File> dependencyJars, int version)
            throws MojoExecutionException {

        ToolProvider jdeps = ToolProvider.findFirst("jdeps")
                .orElseThrow(() -> new MojoExecutionException(
                        "jdeps tool not found. Ensure you are using a JDK (not JRE) with the jdk.jdeps module."));

        List<String> args = new ArrayList<>();
        args.add("--print-module-deps");
        args.add("--ignore-missing-deps");
        args.add("--multi-release");
        args.add(String.valueOf(version));

        // Put JARs on both module-path and class-path, but exclude JARs from module-path
        // if they would have invalid automatic module names (e.g., version numbers like "999").
        // Modular JARs need their required modules on the module-path, so we include as many
        // JARs as possible on the module-path.
        // JARs excluded due to unsatisfied module requires are also excluded from direct
        // analysis (positional args), since jdeps would fail trying to resolve their module graph.
        Set<File> excludedFromAnalysis = new HashSet<>();

        if (!dependencyJars.isEmpty()) {
            List<File> modulePathJars = new ArrayList<>();
            List<File> excludedFromModulePath = new ArrayList<>();

            for (File jar : dependencyJars) {
                if (hasValidAutomaticModuleName(jar)) {
                    modulePathJars.add(jar);
                } else {
                    excludedFromModulePath.add(jar);
                    log.debug("Excluding from module-path (invalid automatic module name): " + jar.getName());
                }
            }

            // Further filter: exclude modular JARs with unsatisfied requires.
            // These JARs can't be analyzed by jdeps (module resolution would fail),
            // so they are excluded from both module-path and positional arguments.
            List<File> resolvedModulePathJars = resolveModulePath(modulePathJars);
            Set<File> resolvedSet = new HashSet<>(resolvedModulePathJars);
            for (File jar : modulePathJars) {
                if (!resolvedSet.contains(jar)) {
                    excludedFromAnalysis.add(jar);
                }
            }
            modulePathJars = resolvedModulePathJars;

            // All JARs go on class path (for type resolution)
            String classPath = dependencyJars.stream()
                    .map(File::getAbsolutePath)
                    .collect(Collectors.joining(File.pathSeparator));
            args.add("--class-path");
            args.add(classPath);

            // JARs with valid module names and satisfiable requires go on module path
            int totalExcluded = dependencyJars.size() - modulePathJars.size();
            if (!modulePathJars.isEmpty()) {
                String modulePath = modulePathJars.stream()
                        .map(File::getAbsolutePath)
                        .collect(Collectors.joining(File.pathSeparator));
                args.add("--module-path");
                args.add(modulePath);
                log.info("JARs on module-path: " + modulePathJars.size() +
                        ", excluded: " + totalExcluded);
            }
            for (File excluded : excludedFromModulePath) {
                log.info("  Excluded from module-path: " + excluded.getName());
            }
        }

        // Add the classes directory to analyze
        if (classesDir.exists()) {
            args.add(classesDir.getAbsolutePath());
        }

        // Add dependency JARs to analyze, excluding those with unsatisfied module requires
        for (File jar : dependencyJars) {
            if (!excludedFromAnalysis.contains(jar)) {
                args.add(jar.getAbsolutePath());
            }
        }

        log.debug("Running jdeps for Java " + version + " (multi-release analysis) with args: " + args);

        StringWriter outWriter = new StringWriter();
        StringWriter errWriter = new StringWriter();

        int exitCode;
        try {
            exitCode = jdeps.run(new PrintWriter(outWriter), new PrintWriter(errWriter),
                    args.toArray(new String[0]));
        } catch (Throwable t) {
            // jdeps can crash with uncaught exceptions (e.g., ClassFileError when
            // scanning JARs with bytecode too new for the current JDK).
            // Log the JAR list so users can identify the problematic artifact.
            String message = "jdeps crashed with " + t.getClass().getSimpleName() +
                    " for Java " + version + ": " + t.getMessage();
            if (failOnJdepsError) {
                log.error(message);
                logJarDiagnostics(dependencyJars, excludedFromAnalysis);
                throw new MojoExecutionException(
                        "jdeps crashed: " + t.getMessage() + ". " +
                        "This is usually caused by a dependency JAR containing class files " +
                        "with bytecode too new for the current JDK (Java " + version + "). " +
                        "See the JAR list above to identify the problematic artifact. " +
                        "Set failOnJdepsError=false to skip this error.", t);
            } else {
                log.warn(message);
                log.warn("Continuing with no results (failOnJdepsError=false)");
                return "";
            }
        }

        String output = outWriter.toString();
        String errors = errWriter.toString();

        if (exitCode != 0) {
            String message = "jdeps exited with code " + exitCode + " for Java " + version + " (multi-release analysis)";
            if (failOnJdepsError) {
                log.error(message);
                if (!errors.isBlank()) {
                    log.error("jdeps error output:");
                    for (String line : errors.split("\n")) {
                        log.error("  " + line);
                    }
                }
                if (!output.isBlank()) {
                    log.error("jdeps output: " + output.trim());
                }
                throw new MojoExecutionException(
                        "jdeps failed with exit code " + exitCode + ". See error output above. " +
                        "This often indicates missing modules on the module path. " +
                        "Ensure all required dependencies are available, or set failOnJdepsError=false to continue anyway.");
            } else {
                log.warn(message);
                if (!errors.isBlank()) {
                    log.warn("jdeps error output:");
                    for (String line : errors.split("\n")) {
                        log.warn("  " + line);
                    }
                }
                log.warn("Continuing with partial results (failOnJdepsError=false)");
            }
        }

        if (!errors.isBlank()) {
            // jdeps succeeded but had warnings on stderr
            log.debug("jdeps stderr: " + errors);
        }

        return output;
    }

    /**
     * Logs the list of JARs being analyzed and their bytecode versions to help
     * identify which JAR caused jdeps to crash.
     */
    private void logJarDiagnostics(List<File> dependencyJars, Set<File> excludedFromAnalysis) {
        log.error("JARs passed to jdeps for analysis:");
        for (File jar : dependencyJars) {
            if (!excludedFromAnalysis.contains(jar)) {
                String classVersion = getMaxClassVersion(jar);
                log.error("  " + jar.getName() +
                        (classVersion != null ? " (bytecode: " + classVersion + ")" : ""));
            }
        }
    }

    /**
     * Returns the maximum class file major version found in a JAR, or null if it can't be read.
     * Helps identify JARs with bytecode too new for the current JDK.
     */
    private String getMaxClassVersion(File jar) {
        if (!jar.getName().endsWith(".jar") || !jar.exists()) {
            return null;
        }
        int maxVersion = 0;
        try (JarFile jarFile = new JarFile(jar)) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                // Only check root-level class files (not multi-release) for speed
                if (name.endsWith(".class") && !name.startsWith("META-INF/") && !name.contains("$")) {
                    try (java.io.InputStream is = jarFile.getInputStream(entry)) {
                        // Read magic number (4 bytes) + minor version (2 bytes) + major version (2 bytes)
                        byte[] header = new byte[8];
                        int read = is.readNBytes(header, 0, 8);
                        if (read == 8) {
                            int magic = ((header[0] & 0xFF) << 24) | ((header[1] & 0xFF) << 16) |
                                    ((header[2] & 0xFF) << 8) | (header[3] & 0xFF);
                            if (magic == 0xCAFEBABE) {
                                int majorVersion = ((header[6] & 0xFF) << 8) | (header[7] & 0xFF);
                                maxVersion = Math.max(maxVersion, majorVersion);
                            }
                        }
                    } catch (IOException e) {
                        // Skip unreadable entries
                    }
                    // Stop after checking a few classes for performance
                    if (maxVersion > 0) {
                        break;
                    }
                }
            }
        } catch (IOException e) {
            return null;
        }
        if (maxVersion > 0) {
            // Map major version to Java version: 52=Java8, 55=Java11, 61=Java17, 65=Java21, 67=Java23
            int javaVersion = maxVersion - 44;
            return "Java " + javaVersion + " (major " + maxVersion + ")";
        }
        return null;
    }

    // Package-private for testing
    Set<String> parseModules(String output) {
        if (output == null || output.isBlank()) {
            return new HashSet<>();
        }
        // Extract just the module deps line (last non-empty line typically)
        // The module line is comma-separated and each module name matches java module naming
        String[] lines = output.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("Warning")) {
                continue;
            }
            // Try to parse as comma-separated module list
            // Valid module names contain only letters, digits, dots, and underscores
            Set<String> modules = new HashSet<>();
            boolean validModuleLine = true;
            for (String part : line.split(",")) {
                String trimmed = part.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                // Check if this looks like a valid module name (no spaces within the name)
                if (trimmed.contains(" ") || !isValidModuleName(trimmed)) {
                    validModuleLine = false;
                    break;
                }
                modules.add(trimmed);
            }
            if (validModuleLine && !modules.isEmpty()) {
                return modules;
            }
        }
        return new HashSet<>();
    }
}
