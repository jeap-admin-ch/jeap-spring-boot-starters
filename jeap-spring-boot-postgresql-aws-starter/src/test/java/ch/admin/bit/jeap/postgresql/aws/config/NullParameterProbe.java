package ch.admin.bit.jeap.postgresql.aws.config;

import org.springframework.jdbc.core.SqlTypeValue;
import org.springframework.jdbc.core.StatementCreatorUtils;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs in a forked JVM (see {@link NullParameterRoundtripTest}), because Spring reads
 * {@code spring.jdbc.getParameterType.ignore} once in a static initializer of {@link StatementCreatorUtils}.
 * <p>
 * Binds a NULL without SQL type to a statement whose connection reports the AWS JDBC Wrapper as driver
 * (as it does behind the wrapper, where Spring cannot detect the PostgreSQL driver), and prints the JDBC calls
 * made on the statement.
 */
public class NullParameterProbe {

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("loadAutoConfig")) {
            Class.forName(JeapPostgreSQLAWSDataSourceAutoConfig.class.getName());
        }

        List<String> calls = new ArrayList<>();
        PreparedStatement ps = statement(calls);

        StatementCreatorUtils.setParameterValue(ps, 1, SqlTypeValue.TYPE_UNKNOWN, null);

        System.out.println("CALLS=" + String.join(",", calls));
    }

    private static PreparedStatement statement(List<String> calls) {
        DatabaseMetaData metaData = proxy(DatabaseMetaData.class, (method, args) -> switch (method) {
            case "getDriverName" -> "Amazon Web Services (AWS) Advanced JDBC Wrapper";
            case "getDatabaseProductName" -> "PostgreSQL";
            default -> null;
        });
        Connection connection = proxy(Connection.class, (method, args) -> method.equals("getMetaData") ? metaData : null);
        return proxy(PreparedStatement.class, (method, args) -> {
            switch (method) {
                case "getConnection" -> {
                    return connection;
                }
                case "getParameterMetaData" -> {
                    calls.add("getParameterMetaData");
                    throw new SQLException("simulated roundtrip");
                }
                case "setNull" -> {
                    calls.add("setNull(" + (args[1].equals(Types.NULL) ? "NULL" : args[1]) + ")");
                    return null;
                }
                default -> {
                    return null;
                }
            }
        });
    }

    private interface Handler {
        Object handle(String method, Object[] args) throws Throwable;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Handler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (p, method, args) -> handler.handle(method.getName(), args));
    }
}
