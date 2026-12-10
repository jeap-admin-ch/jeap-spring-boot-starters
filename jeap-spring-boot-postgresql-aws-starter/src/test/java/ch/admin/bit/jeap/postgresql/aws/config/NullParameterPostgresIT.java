package ch.admin.bit.jeap.postgresql.aws.config;

import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs against a real PostgreSQL behind the AWS JDBC Wrapper (as configured by the starter) and verifies that
 * binding a NULL without SQL type does not cause an additional roundtrip to the database.
 * <p>
 * Without the starter's {@code spring.jdbc.getParameterType.ignore=true}, Spring JDBC does not recognize the
 * PostgreSQL driver behind the wrapper and calls {@code PreparedStatement.getParameterMetaData()} for each NULL
 * without SQL type. The PostgreSQL driver then sends an additional Parse/Describe(statement)/Sync roundtrip to
 * the server. The roundtrips are counted through the driver's protocol-level logging, see
 * {@link NullParameterRoundtripProbe}.
 * <p>
 * Spring reads the property only once, so each scenario runs in its own JVM.
 */
@Testcontainers
class NullParameterPostgresIT {

    // More than the driver's prepareThreshold, to cover unnamed and named server-side statements
    private static final int STATEMENTS = 10;
    private static final int NULL_PARAMETERS_PER_STATEMENT = 2;

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("postgres:17-alpine").asCompatibleSubstituteFor("postgres"));

    @Test
    void insertWithNullValues_withStarter_causesOneRoundtripPerStatement() throws Exception {
        long roundtrips = runProbe(true);

        assertThat(roundtrips).isEqualTo(STATEMENTS);
    }

    @Test
    void insertWithNullValues_withoutStarter_causesAdditionalRoundtripPerNullValue() throws Exception {
        // Negative test: proves the measurement detects the problem, so the positive test is meaningful
        long roundtrips = runProbe(false);

        assertThat(roundtrips).isEqualTo((long) STATEMENTS * (1 + NULL_PARAMETERS_PER_STATEMENT));
    }

    @Test
    void insertWithNullValues_withStarterButPropertyExplicitlyDisabled_isNotOverridden() throws Exception {
        long roundtrips = runProbe(true, "-Dspring.jdbc.getParameterType.ignore=false");

        assertThat(roundtrips).isEqualTo((long) STATEMENTS * (1 + NULL_PARAMETERS_PER_STATEMENT));
    }

    private static long runProbe(boolean loadAutoConfig, String... jvmArgs) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        command.addAll(List.of(jvmArgs));
        command.addAll(List.of("-cp", System.getProperty("java.class.path"), NullParameterRoundtripProbe.class.getName(),
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), String.valueOf(STATEMENTS)));
        if (loadAutoConfig) {
            command.add("loadAutoConfig");
        }

        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertThat(process.waitFor(120, TimeUnit.SECONDS)).as("Probe timed out: " + output).isTrue();
        assertThat(process.exitValue()).as("Probe failed: " + output).isZero();

        return output.lines()
                .filter(line -> line.startsWith("ROUNDTRIPS="))
                .map(line -> Long.parseLong(line.substring("ROUNDTRIPS=".length())))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No probe result in output: " + output));
    }
}
