package ch.admin.bit.jeap.postgresql.aws.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Counts the server roundtrips caused by inserts with NULL values without SQL type, using the real AWS JDBC
 * Wrapper (as configured by the starter) and the PostgreSQL driver's protocol-level logging.
 * <p>
 * Also has a main method, so that the measurement can be run in a fresh JVM: Spring reads
 * {@code spring.jdbc.getParameterType.ignore} only once, therefore scenarios with different settings of that
 * property need separate JVMs.
 */
public class NullParameterRoundtripProbe {

    private static final String TABLE = "null_param_roundtrip_test";
    private static final String QUERY_EXECUTOR_LOGGER = "org.postgresql.core.v3.QueryExecutorImpl";

    /**
     * Args: jdbcUrl, username, password, number of inserts, "loadAutoConfig" (optional)
     */
    public static void main(String[] args) {
        if (args.length > 4 && args[4].equals("loadAutoConfig")) {
            forceLoadAutoConfig();
        }
        System.out.println("ROUNDTRIPS=" + measureInsertRoundtrips(args[0], args[1], args[2], Integer.parseInt(args[3])));
    }

    /**
     * Loads the auto-configuration class, which sets the Spring property when loaded (before any JDBC use).
     */
    public static void forceLoadAutoConfig() {
        try {
            Class.forName(JeapPostgreSQLAWSDataSourceAutoConfig.class.getName());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * @return number of roundtrips (extended protocol Sync messages) caused by the given number of inserts with
     * two NULL values each.
     */
    public static long measureInsertRoundtrips(String jdbcUrl, String username, String password, int statements) {
        WrapperTargetDataSourceProperties wrapperProperties = new WrapperTargetDataSourceProperties();
        wrapperProperties.setProperty("user", username);
        wrapperProperties.setProperty("password", password);
        // No IAM/failover plugins, there is no AWS here, but the real wrapper driver is used as in production
        wrapperProperties.setProperty("wrapperPlugins", "");
        wrapperProperties.setProperty("wrapperDialect", "pg");

        List<String> protocolMessages = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord logRecord) {
                protocolMessages.add(logRecord.getMessage());
            }

            @Override
            public void flush() {
                // Nothing to flush, messages are collected in memory in publish()
            }

            @Override
            public void close() {
                // Nothing to release, the handler holds no resources
            }
        };
        Logger driverLogger = Logger.getLogger(QUERY_EXECUTOR_LOGGER);

        try (HikariDataSource dataSource = HikariDataSourceFactory.create(new DataSourceProperties(), wrapperProperties, username, jdbcUrl)) {
            if (!dataSource.getDataSourceClassName().contains("AwsWrapperDataSource")) {
                throw new IllegalStateException("AWS JDBC Wrapper not in use");
            }
            JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
            jdbcTemplate.execute("create table " + TABLE + " (id int, name text, note text)");

            driverLogger.setLevel(Level.FINEST);
            handler.setLevel(Level.FINEST);
            driverLogger.addHandler(handler);

            for (int i = 0; i < statements; i++) {
                // Two NULLs without SQL type per statement
                jdbcTemplate.update("insert into " + TABLE + " (id, name, note) values (?, ?, ?)", i, null, null);
            }
            driverLogger.removeHandler(handler);

            Integer inserted = jdbcTemplate.queryForObject(
                    "select count(*) from " + TABLE + " where name is null and note is null", Integer.class);
            if (inserted == null || inserted != statements) {
                throw new IllegalStateException("Unexpected number of rows: " + inserted);
            }
            jdbcTemplate.execute("drop table " + TABLE);
        }

        return protocolMessages.stream().filter(message -> message.contains("FE=> Sync")).count();
    }
}
