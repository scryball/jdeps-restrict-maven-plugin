package com.example;

import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.apache.commons.io.FileUtils;

import java.io.File;

/**
 * App that uses both modular and non-modular dependencies.
 *
 * This test verifies that the plugin can analyze:
 * - Modular JARs (SmallRye Config) via --module-path
 * - Non-modular JARs (Commons IO 2.6) via --class-path
 *
 * SmallRye Config requires org.eclipse.microprofile.config and other modules
 * which must be resolvable via the module path.
 */
public class App {
    public static void main(String[] args) {
        // Use modular dependency (SmallRye Config)
        SmallRyeConfig config = new SmallRyeConfigBuilder().build();
        System.out.println("Config sources: " + config.getConfigSources());

        // Use non-modular dependency (Commons IO 2.6 - predates Java modules)
        File tempDir = FileUtils.getTempDirectory();
        System.out.println("Temp dir: " + tempDir);
    }
}
