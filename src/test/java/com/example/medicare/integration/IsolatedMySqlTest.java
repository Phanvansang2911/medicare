package com.example.medicare.integration;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Checks the actual server and schema before Spring can initialize Hibernate. */
public abstract class IsolatedMySqlTest {
    @DynamicPropertySource
    static void legacyDatasource(DynamicPropertyRegistry registry) throws SQLException {
        configure(registry, "legacy");
    }

    public static void configure(DynamicPropertyRegistry registry, String scope) throws SQLException {
        String url = required("MEDICARE_TEST_DB_URL");
        String user = required("MEDICARE_TEST_DB_USERNAME");
        String password = required("MEDICARE_TEST_DB_PASSWORD");
        String uuid = required("MEDICARE_TEST_DB_SERVER_UUID");
        String schema = "medicare_phase2_" + scope;
        Matcher target = Pattern.compile("jdbc:mysql://127\\.0\\.0\\.1:(\\d+)/" + schema
                + "(?:\\?[A-Za-z0-9_=&%+./-]+)?").matcher(url);
        if (!target.matches() || "3306".equals(target.group(1)) || !user.equals("p2_" + scope)) {
            throw new IllegalStateException("MySQL test URL or account is outside the disposable schema");
        }
        try (Connection connection = DriverManager.getConnection(url, user, password);
             var statement = connection.createStatement();
             ResultSet server = statement.executeQuery("SELECT @@port, DATABASE(), @@server_uuid, VERSION()")) {
            if (!server.next() || !target.group(1).equals(server.getString(1)) || !schema.equals(server.getString(2))
                    || !uuid.equals(server.getString(3)) || !server.getString(4).startsWith("8.")) {
                throw new IllegalStateException("Unexpected MySQL server identity or schema");
            }
        }
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> user);
        registry.add("spring.datasource.password", () -> password);
    }

    private static String required(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Configure the isolated MySQL test environment: missing " + key);
        }
        return value;
    }
}
