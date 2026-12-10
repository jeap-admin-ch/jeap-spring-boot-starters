package ch.admin.bit.jeap.postgresql.aws.config;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that binding a NULL without SQL type does not cause an extra DB roundtrip
 * ({@code PreparedStatement.getParameterMetaData()}) behind the AWS JDBC Wrapper.
 * <p>
 * Spring reads {@code spring.jdbc.getParameterType.ignore} only once, when {@code StatementCreatorUtils} is
 * initialized. Each scenario therefore runs {@link NullParameterProbe} in a fresh JVM.
 */
class NullParameterRoundtripTest {

    @Test
    void nullWithoutSqlType_withoutAutoConfig_causesParameterMetaDataRoundtrip() throws Exception {
        // Baseline: proves the probe reproduces the problem, so the other assertions are meaningful
        assertEquals("getParameterMetaData,setNull(NULL)", runProbe(false));
    }

    @Test
    void nullWithoutSqlType_withAutoConfigLoaded_causesNoParameterMetaDataRoundtrip() throws Exception {
        assertEquals("setNull(NULL)", runProbe(true));
    }

    @Test
    void nullWithoutSqlType_whenExplicitlyConfigured_isNotOverridden() throws Exception {
        assertEquals("getParameterMetaData,setNull(NULL)",
                runProbe(true, "-Dspring.jdbc.getParameterType.ignore=false"));
    }

    private static String runProbe(boolean loadAutoConfig, String... jvmArgs) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        command.addAll(List.of(jvmArgs));
        command.addAll(List.of("-cp", System.getProperty("java.class.path"), NullParameterProbe.class.getName()));
        if (loadAutoConfig) {
            command.add("loadAutoConfig");
        }

        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "Probe timed out: " + output);
        assertEquals(0, process.exitValue(), "Probe failed: " + output);

        return output.lines()
                .filter(line -> line.startsWith("CALLS="))
                .map(line -> line.substring("CALLS=".length()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No probe result in output: " + output));
    }
}
