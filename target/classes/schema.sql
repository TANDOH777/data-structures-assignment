CREATE TABLE IF NOT EXISTS nodes (
                                     id INTEGER PRIMARY KEY AUTOINCREMENT,
                                     name TEXT UNIQUE NOT NULL,
                                     type TEXT NOT NULL,
                                     latitude REAL NOT NULL,
                                     longitude REAL NOT NULL,
                                     population INTEGER DEFAULT 0,
                                     demand_liters_per_day REAL DEFAULT 0.0,
                                     urgency_weight REAL DEFAULT 1.0
);
CREATE TABLE IF NOT EXISTS pipes (
                                     id INTEGER PRIMARY KEY AUTOINCREMENT,
                                     from_node_id INTEGER NOT NULL,
                                     to_node_id INTEGER NOT NULL,
                                     length_km REAL NOT NULL,
                                     capacity_liters_per_hour REAL NOT NULL,
                                     is_burst INTEGER DEFAULT 0,
                                     is_flood_channel INTEGER DEFAULT 0,
                                     FOREIGN KEY(from_node_id) REFERENCES nodes(id),
    FOREIGN KEY(to_node_id) REFERENCES nodes(id)
    );
CREATE TABLE IF NOT EXISTS reports (
                                       id INTEGER PRIMARY KEY AUTOINCREMENT,
                                       node_id INTEGER NOT NULL,
                                       severity INTEGER NOT NULL,
                                       days_without_water INTEGER NOT NULL,
                                       description TEXT,
                                       timestamp INTEGER NOT NULL,
                                       status TEXT DEFAULT 'PENDING',
                                       FOREIGN KEY(node_id) REFERENCES nodes(id)
    );
CREATE TABLE IF NOT EXISTS tankers (
                                       id INTEGER PRIMARY KEY AUTOINCREMENT,
                                       license_plate TEXT UNIQUE NOT NULL,
                                       location_node_id INTEGER NOT NULL,
                                       capacity_liters REAL NOT NULL,
                                       is_available INTEGER DEFAULT 1,
                                       FOREIGN KEY(location_node_id) REFERENCES nodes(id)
    );