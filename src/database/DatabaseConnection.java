package database;

import java.io.*;
import java.sql.*;
import java.util.Scanner;

public class DatabaseConnection {
    public static boolean usesMySQL() {
        return !System.getenv().getOrDefault("TRACEFORGE_MYSQL_URL", "").isBlank();
    }

    public static Connection open() throws SQLException {
        if (usesMySQL()) {
            String url = System.getenv("TRACEFORGE_MYSQL_URL");
            if (!url.startsWith("jdbc:mysql://")) throw new SQLException("Expected a jdbc:mysql:// URL.");
            return DriverManager.getConnection(url, System.getenv("TRACEFORGE_MYSQL_USER"),
                    System.getenv("TRACEFORGE_MYSQL_PASSWORD"));
        }
        return DriverManager.getConnection("jdbc:h2:./database/traceforge", "sa", "");
    }

    public static void initialize() throws SQLException, IOException {
        try (Connection db = open();
             Statement statement = db.createStatement();
             Scanner sql = new Scanner(new File(usesMySQL() ? "database/schema-mysql.sql" : "database/schema.sql"), "UTF-8")) {
            sql.useDelimiter(";");
            while (sql.hasNext()) {
                String command = sql.next().trim();
                if (!command.isEmpty()) {
                    statement.executeUpdate(command);
                }
            }
            if (sql.ioException() != null) {
                throw sql.ioException();
            }
        }
    }
}
