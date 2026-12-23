package com.smartwater.repository;
import com.smartwater.model.Node;
import com.smartwater.model.Pipe;
import java.sql.*;
/**
 * SQLite Database Manager implementing Dual-Update Storage.
 */
public class DatabaseManager {
    private static final String DB_URL = "jdbc:sqlite:smart_water.db";
    public DatabaseManager() {
        initSchema();
    }
    private Connection connect() throws SQLException {
        return DriverManager.getConnection(DB_URL);
    }
    private void initSchema() {
        try (Connection conn = connect(); Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS nodes (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT UNIQUE, type TEXT, latitude REAL, longitude REAL, population INTEGER, demand_liters_per_day REAL, urgency_weight REAL);");
            stmt.execute("CREATE TABLE IF NOT EXISTS pipes (id INTEGER PRIMARY KEY AUTOINCREMENT, from_node_id INTEGER, to_node_id INTEGER, length_km REAL, capacity_liters_per_hour REAL, is_burst INTEGER, is_flood_channel INTEGER);");
            stmt.execute("CREATE TABLE IF NOT EXISTS reports (id INTEGER PRIMARY KEY AUTOINCREMENT, node_id INTEGER, severity INTEGER, days_without_water INTEGER, description TEXT, timestamp INTEGER, status TEXT);");
            stmt.execute("CREATE TABLE IF NOT EXISTS tankers (id INTEGER PRIMARY KEY AUTOINCREMENT, license_plate TEXT UNIQUE, location_node_id INTEGER, capacity_liters REAL, is_available INTEGER);");
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }
    public void insertNode(Node node) {
        String sql = "INSERT OR REPLACE INTO nodes(id, name, type, latitude, longitude, population, "
                + "demand_liters_per_day, urgency_weight) VALUES(?,?,?,?,?,?,?,?)";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, node.getId());
            pstmt.setString(2, node.getName());
            pstmt.setString(3, node.getType().name());
            pstmt.setDouble(4, node.getLatitude());
            pstmt.setDouble(5, node.getLongitude());
            pstmt.setInt(6, node.getPopulation());
            pstmt.setDouble(7, node.getDemandLitersPerDay());
            pstmt.setDouble(8, node.getUrgencyWeight());
            pstmt.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }
    public void insertPipe(Pipe pipe) {
        String sql = "INSERT OR REPLACE INTO pipes(id, from_node_id, to_node_id, length_km, "
                + "capacity_liters_per_hour, is_burst, is_flood_channel) VALUES(?,?,?,?,?,?,?)";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, pipe.getId());
            pstmt.setInt(2, pipe.getFromNode().getId());
            pstmt.setInt(3, pipe.getToNode().getId());
            pstmt.setDouble(4, pipe.getLengthKm());
            pstmt.setDouble(5, pipe.getCapacityLitersPerHour());
            pstmt.setInt(6, pipe.isBurst() ? 1 : 0);
            pstmt.setInt(7, pipe.isFloodChannel() ? 1 : 0);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }
    public void updatePipeStatus(int pipeId, boolean isBurst) {
        String sql = "UPDATE pipes SET is_burst = ? WHERE id = ?";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, isBurst ? 1 : 0);
            pstmt.setInt(2, pipeId);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }
}
