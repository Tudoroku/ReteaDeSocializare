package repository.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/** Provides one PostgreSQL connection per operation with defaults for interactive use. */
final class JdbcConnections {
    private JdbcConnections() {
    }

    /**
     * Bounds connection establishment and socket reads, and lets PostgreSQL cancel lock waits
     * and slow statements first. Explicit JDBC URL properties can override these defaults.
     * @param url the PostgreSQL JDBC URL
     * @param user the database account
     * @param password the database password
     * @return the connection owned by the caller
     * @throws SQLException if a connection cannot be established
     */
    static Connection open(String url, String user, String password) throws SQLException {
        var properties = new Properties();
        if (user != null) {
            properties.setProperty("user", user);
        }
        if (password != null) {
            properties.setProperty("password", password);
        }
        properties.setProperty("loginTimeout", "5");
        properties.setProperty("connectTimeout", "5");
        properties.setProperty("socketTimeout", "12");
        properties.setProperty("options", "-c lock_timeout=3s -c statement_timeout=8s");
        return DriverManager.getConnection(url, properties);
    }
}
