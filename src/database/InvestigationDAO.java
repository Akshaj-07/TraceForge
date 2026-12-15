package database;

import java.sql.*;
import java.util.*;
import investigation.*;

public class InvestigationDAO {
    private final LogEventDAO events = new LogEventDAO();
    private final IncidentDAO incidents = new IncidentDAO();

    public void save(Connection db, Investigation item) throws SQLException {
        String sql = "INSERT INTO investigations (name, status, warnings) VALUES (?, ?, ?)";
        try (PreparedStatement insert = db.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            insert.setString(1, item.name);
            insert.setString(2, item.status.name());
            insert.setString(3, String.join("\n", item.warnings));
            insert.executeUpdate();
            try (ResultSet keys = insert.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("Missing investigation ID");
                }
                item.id = keys.getInt(1);
            }
            incidents.save(db, item);
            events.save(db, item);
        }
    }

    private Investigation readCase(ResultSet rows) throws SQLException {
        Investigation item = new Investigation(rows.getString("name"));
        item.id = rows.getInt("id");
        item.status = InvestigationStatus.valueOf(rows.getString("status"));
        return item;
    }

    public List<Investigation> list() throws SQLException {
        List<Investigation> cases = new ArrayList<>();
        String sql = "SELECT id, name, status FROM investigations ORDER BY id DESC";
        try (Connection db = DatabaseConnection.open();
             Statement query = db.createStatement();
             ResultSet rows = query.executeQuery(sql)) {
            while (rows.next()) {
                cases.add(readCase(rows));
            }
        }
        return cases;
    }

    public Investigation find(int id) throws SQLException {
        try (Connection db = DatabaseConnection.open();
             PreparedStatement query = db.prepareStatement("SELECT * FROM investigations WHERE id = ?")) {
            query.setInt(1, id);
            Investigation item;
            try (ResultSet rows = query.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                item = readCase(rows);
                String warnings = rows.getString("warnings");
                if (!warnings.isEmpty()) {
                    item.warnings.addAll(Arrays.asList(warnings.split("\n")));
                }
            }
            incidents.load(db, item);
            events.load(db, item);
            return item;
        }
    }

    public boolean delete(int id) throws SQLException {
        try (Connection db = DatabaseConnection.open();
             PreparedStatement delete = db.prepareStatement("DELETE FROM investigations WHERE id = ?")) {
            delete.setInt(1, id);
            return delete.executeUpdate() == 1;
        }
    }
}
