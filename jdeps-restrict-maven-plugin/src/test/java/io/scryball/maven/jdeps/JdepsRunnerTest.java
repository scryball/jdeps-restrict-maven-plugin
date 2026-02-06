package io.scryball.maven.jdeps;

import io.smallrye.config.SmallRyeConfig;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.maven.plugin.logging.Log;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.net.URISyntaxException;
import java.net.URL;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class JdepsRunnerTest {

    private JdepsRunner runner;

    @BeforeEach
    void setUp() {
        // Use a no-op log for testing
        runner = new JdepsRunner(new NoOpLog());
    }

    @Test
    void parseModulesShouldParseSimpleModuleList() {
        String output = "java.base,java.sql,java.logging";

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactlyInAnyOrder("java.base", "java.sql", "java.logging");
    }

    @Test
    void parseModulesShouldHandleSingleModule() {
        String output = "java.base";

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactly("java.base");
    }

    @Test
    void parseModulesShouldTrimLeadingAndTrailingWhitespace() {
        // jdeps output doesn't have spaces around commas, but may have leading/trailing whitespace
        String output = "  java.base,java.sql,java.logging  ";

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactlyInAnyOrder("java.base", "java.sql", "java.logging");
    }

    @Test
    void parseModulesShouldHandleSpacesAroundCommas() {
        // jdeps might output spaces around commas on some systems
        String output = "java.base, java.sql, java.logging";

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactlyInAnyOrder("java.base", "java.sql", "java.logging");
    }

    @Test
    void parseModulesShouldSkipSentencesWithSpaces() {
        // Lines that look like sentences (spaces within words/phrases) should be skipped
        String output = "This is a sentence with spaces";

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).isEmpty();
    }

    @Test
    void parseModulesShouldReturnEmptySetForNullOutput() {
        Set<String> modules = runner.parseModules(null);

        assertThat(modules).isEmpty();
    }

    @Test
    void parseModulesShouldReturnEmptySetForEmptyOutput() {
        Set<String> modules = runner.parseModules("");

        assertThat(modules).isEmpty();
    }

    @Test
    void parseModulesShouldReturnEmptySetForBlankOutput() {
        Set<String> modules = runner.parseModules("   \n  \n  ");

        assertThat(modules).isEmpty();
    }

    @Test
    void parseModulesShouldIgnoreWarningLines() {
        String output = """
                Warning: split package: java.xml between jdk.xml.dom and java.xml
                Warning: some other warning
                java.base,java.xml
                """;

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactlyInAnyOrder("java.base", "java.xml");
    }

    @Test
    void parseModulesShouldFindModuleLineFromMultiLineOutput() {
        String output = """
                some header line with spaces
                another line here
                java.base,java.logging,java.sql
                """;

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactlyInAnyOrder("java.base", "java.logging", "java.sql");
    }

    @Test
    void parseModulesShouldIgnoreLinesWithSpaces() {
        // Lines with spaces are not the module deps line
        String output = """
                jdeps output for version 17
                java.base,java.sql
                """;

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactlyInAnyOrder("java.base", "java.sql");
    }

    @Test
    void parseModulesShouldIgnoreEmptyModules() {
        String output = "java.base,,java.sql,";

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactlyInAnyOrder("java.base", "java.sql");
    }

    @Test
    void parseModulesShouldHandleJdk9PlusModuleNames() {
        // Real module names from JDK
        String output = "java.base,java.logging,java.sql,jdk.unsupported,java.xml.crypto";

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactlyInAnyOrder(
                "java.base", "java.logging", "java.sql", "jdk.unsupported", "java.xml.crypto");
    }

    @Test
    void parseModulesShouldRejectInvalidModuleNames() {
        // Lines that don't look like valid module names
        String output = "some-invalid,module-names,with-dashes";

        Set<String> modules = runner.parseModules(output);

        // Dashes are not valid in Java module names
        assertThat(modules).isEmpty();
    }

    @Test
    void parseModulesShouldHandleModuleNamesWithUnderscores() {
        // Underscores are valid in module names
        String output = "java.base,my_module,some_other_module";

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactlyInAnyOrder("java.base", "my_module", "some_other_module");
    }

    @Test
    void parseModulesShouldSkipLinesWithInvalidModuleNamesThenFindValidLine() {
        String output = """
                Error: some error message here
                java.base,java.sql
                """;

        Set<String> modules = runner.parseModules(output);

        assertThat(modules).containsExactlyInAnyOrder("java.base", "java.sql");
    }

    // --- isModularJar tests ---

    @Test
    void isModularJarShouldReturnTrueForCommonsLang3() throws URISyntaxException {
        // Commons Lang3 3.14.0 is a modular JAR (has module-info.class)
        File jar = getJarForClass(StringUtils.class);

        assertThat(jar).isNotNull();
        assertThat(jar.getName()).contains("commons-lang3");
        assertThat(runner.isModularJar(jar))
                .as("Commons Lang3 3.14.0 should be detected as modular")
                .isTrue();
    }

    @Test
    void isModularJarShouldReturnFalseForCommonsIo26() throws URISyntaxException {
        // Commons IO 2.6 predates Java modules (no module-info.class)
        File jar = getJarForClass(FileUtils.class);

        assertThat(jar).isNotNull();
        assertThat(jar.getName()).contains("commons-io");
        assertThat(runner.isModularJar(jar))
                .as("Commons IO 2.6 should NOT be detected as modular")
                .isFalse();
    }

    @Test
    void isModularJarShouldReturnFalseForNonExistentFile() {
        File nonExistent = new File("/non/existent/file.jar");

        assertThat(runner.isModularJar(nonExistent)).isFalse();
    }

    @Test
    void isModularJarShouldReturnFalseForNonJarFile() {
        File notAJar = new File("pom.xml");

        assertThat(runner.isModularJar(notAJar)).isFalse();
    }

    // --- hasValidAutomaticModuleName tests ---

    @Test
    void hasValidAutomaticModuleNameShouldReturnTrueForModularJar() throws URISyntaxException {
        // Modular JARs always have valid module names (defined in module-info)
        File jar = getJarForClass(StringUtils.class);

        assertThat(runner.hasValidAutomaticModuleName(jar))
                .as("Modular JAR should have valid module name")
                .isTrue();
    }

    @Test
    void hasValidAutomaticModuleNameShouldReturnTrueForNonModularJarWithValidName() throws URISyntaxException {
        // commons-io-2.6.jar -> automatic module name "commons.io" is valid
        File jar = getJarForClass(FileUtils.class);

        assertThat(runner.hasValidAutomaticModuleName(jar))
                .as("commons-io-2.6.jar should have valid automatic module name")
                .isTrue();
    }

    @Test
    void hasValidAutomaticModuleNameShouldReturnFalseForJarStartingWithNumber() {
        // A JAR like "999-SNAPSHOT.jar" would have automatic module name starting with "999"
        // which is not a valid Java identifier
        File jar = new File("/fake/path/999-something.jar");

        // This file doesn't exist, so it should return false
        assertThat(runner.hasValidAutomaticModuleName(jar)).isFalse();
    }

    @Test
    void hasValidAutomaticModuleNameShouldHandleQuarkusBootstrapCore() {
        // quarkus-bootstrap-core-999-SNAPSHOT.jar
        // After removing version: quarkus-bootstrap-core
        // As module name: quarkus.bootstrap.core -> valid
        // This simulates a real scenario but the file doesn't exist
        File jar = new File("/fake/path/quarkus-bootstrap-core-999-SNAPSHOT.jar");

        // File doesn't exist, returns false
        assertThat(runner.hasValidAutomaticModuleName(jar)).isFalse();
    }

    // --- SmallRye Config tests (automatic module name derived from filename) ---

    @Test
    void isModularJarShouldReturnFalseForSmallRyeConfig() throws URISyntaxException {
        // SmallRye Config 3.5.0 does NOT have module-info.class
        // It relies on automatic module name derived from filename
        File jar = getJarForClass(SmallRyeConfig.class);

        assertThat(jar).isNotNull();
        assertThat(jar.getName()).contains("smallrye-config");
        assertThat(runner.isModularJar(jar))
                .as("SmallRye Config 3.5.0 should NOT be detected as modular (no module-info.class)")
                .isFalse();
    }

    @Test
    void hasValidAutomaticModuleNameShouldReturnTrueForSmallRyeConfig() throws URISyntaxException {
        // SmallRye Config JAR has no module-info.class and no Automatic-Module-Name manifest entry.
        // Its automatic module name is derived from filename: smallrye-config-3.5.0.jar
        // After stripping version suffix: smallrye-config -> smallrye.config (valid)
        File jar = getJarForClass(SmallRyeConfig.class);

        assertThat(jar).isNotNull();
        assertThat(runner.hasValidAutomaticModuleName(jar))
                .as("SmallRye Config should have valid automatic module name (derived from filename without version)")
                .isTrue();
    }

    // --- resolveModulePath tests ---

    @Test
    void resolveModulePathShouldKeepModularJarWithSatisfiedRequires() throws URISyntaxException {
        // commons-lang3 is modular and only requires java.base (always available)
        File commonsLang3 = getJarForClass(StringUtils.class);
        assertThat(commonsLang3).isNotNull();

        List<File> result = runner.resolveModulePath(List.of(commonsLang3));

        assertThat(result).containsExactly(commonsLang3);
    }

    @Test
    void resolveModulePathShouldExcludeModularJarWithUnsatisfiedRequires() throws URISyntaxException {
        // junit-jupiter is modular and requires org.junit.jupiter.engine,
        // org.junit.jupiter.api, and org.junit.jupiter.params.
        // When passed alone, those modules aren't available, so it should be excluded.
        File junitJupiter = getJarForClass(org.junit.jupiter.api.Test.class);
        // We need the aggregator JAR (junit-jupiter), not junit-jupiter-api.
        // Let's find it via the maven repo path.
        File junitJupiterAggregator = findJunitJupiterAggregator();
        assertThat(junitJupiterAggregator).isNotNull();

        List<File> result = runner.resolveModulePath(List.of(junitJupiterAggregator));

        assertThat(result)
                .as("junit-jupiter should be excluded when its required modules are not available")
                .doesNotContain(junitJupiterAggregator);
    }

    @Test
    void resolveModulePathShouldKeepNonModularJars() throws URISyntaxException {
        // commons-io 2.6 is not modular (no module-info.class), so it becomes
        // an automatic module with no explicit requires - should stay on module-path
        File commonsIo = getJarForClass(FileUtils.class);
        assertThat(commonsIo).isNotNull();

        List<File> result = runner.resolveModulePath(List.of(commonsIo));

        assertThat(result).containsExactly(commonsIo);
    }

    @Test
    void resolveModulePathShouldHandleMixedJars() throws URISyntaxException {
        // Mix of modular JARs with satisfied requires and unsatisfied requires
        File commonsLang3 = getJarForClass(StringUtils.class);
        File commonsIo = getJarForClass(FileUtils.class);
        File junitJupiterAggregator = findJunitJupiterAggregator();
        assertThat(commonsLang3).isNotNull();
        assertThat(commonsIo).isNotNull();
        assertThat(junitJupiterAggregator).isNotNull();

        List<File> input = new ArrayList<>(List.of(commonsLang3, junitJupiterAggregator, commonsIo));
        List<File> result = runner.resolveModulePath(input);

        assertThat(result)
                .as("Should keep commons-lang3 and commons-io, exclude junit-jupiter")
                .contains(commonsLang3, commonsIo)
                .doesNotContain(junitJupiterAggregator);
    }

    @Test
    void resolveModulePathShouldHandleEmptyList() {
        List<File> result = runner.resolveModulePath(List.of());

        assertThat(result).isEmpty();
    }

    private File findJunitJupiterAggregator() {
        // The junit-jupiter aggregator JAR is in the maven repository
        String m2Repo = System.getProperty("user.home") + "/.m2/repository";
        File jar = new File(m2Repo + "/org/junit/jupiter/junit-jupiter/5.10.2/junit-jupiter-5.10.2.jar");
        if (jar.exists()) {
            return jar;
        }
        return null;
    }

    /**
     * Helper to get the JAR file containing a given class.
     */
    private File getJarForClass(Class<?> clazz) throws URISyntaxException {
        CodeSource codeSource = clazz.getProtectionDomain().getCodeSource();
        if (codeSource != null) {
            URL location = codeSource.getLocation();
            if (location != null) {
                return new File(location.toURI());
            }
        }
        return null;
    }

    /**
     * A no-op implementation of Maven's Log interface for testing.
     */
    private static class NoOpLog implements Log {
        @Override public boolean isDebugEnabled() { return false; }
        @Override public void debug(CharSequence content) { }
        @Override public void debug(CharSequence content, Throwable error) { }
        @Override public void debug(Throwable error) { }
        @Override public boolean isInfoEnabled() { return false; }
        @Override public void info(CharSequence content) { }
        @Override public void info(CharSequence content, Throwable error) { }
        @Override public void info(Throwable error) { }
        @Override public boolean isWarnEnabled() { return false; }
        @Override public void warn(CharSequence content) { }
        @Override public void warn(CharSequence content, Throwable error) { }
        @Override public void warn(Throwable error) { }
        @Override public boolean isErrorEnabled() { return false; }
        @Override public void error(CharSequence content) { }
        @Override public void error(CharSequence content, Throwable error) { }
        @Override public void error(Throwable error) { }
    }
}
