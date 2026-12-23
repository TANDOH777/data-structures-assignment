package com.smartwater.model;
import java.util.Objects;
/**
 * Node represents a location (vertex) in our Accra water and flood graph.
 */
public class Node {
    // enum defines a fixed set of constants (types of locations)
    public enum NodeType {
        SOURCE, // Water treatment plant or reservoir
        JUNCTION, // Pipe intersection / valve point
        COMMUNITY, // Residential neighbourhood (e.g. Madina)
        PRIORITY_HOSPITAL, // Critical facility (e.g. Achimota Hospital)
        PRIORITY_SCHOOL, // Educational institution
        DRAINAGE_BASIN, // Sea / lagoon outlet for flood water
        SUPER_SOURCE, // Virtual source node for Max-Flow algorithm
        SUPER_SINK // Virtual destination node for Max-Flow algorithm
    }
    // Private instance fields (Encapsulation: variables hidden from direct external modification)
    private int id; // Unique database identifier
    private String name; // Display name (e.g., 'Achimota Hospital')
    private NodeType type; // Category from our enum above
    private double latitude; // Real-world GPS Latitude
    private double longitude; // Real-world GPS Longitude
    private int population; // Number of residents
    private double demandLitersPerDay; // Daily water needed
    private double urgencyWeight; // Hospital=10.0, School=7.0, Residential=3.0

    // Constructor: Runs when we create a new Node with 'new Node(...)'
    public Node(int id, String name, NodeType type, double latitude, double longitude,
                int population, double demandLitersPerDay, double urgencyWeight) {
        this.id = id; // 'this.id' refers to the private field above
        this.name = name; // 'name' refers to the parameter passed in
        this.type = type;
        this.latitude = latitude;
        this.longitude = longitude;
        this.population = population;
        this.demandLitersPerDay = demandLitersPerDay;
        this.urgencyWeight = urgencyWeight;
    }
    // Getter methods: Allow other classes to READ private fields safely
    public int getId() { return id; }
    public String getName() { return name; }
    public NodeType getType() { return type; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
    public int getPopulation() { return population; }
    public double getDemandLitersPerDay() { return demandLitersPerDay; }
    public double getUrgencyWeight() { return urgencyWeight; }
    // Setter method: Allows controlled updating of demand
    public void setDemandLitersPerDay(double demand) { this.demandLitersPerDay = demand; }
    /**
     * Updates the node's urgency multiplier so operators can raise a location's
     * importance during a live emergency; reports at this node use the new value
     * the next time their priority scores are calculated.
     *
     * @param urgencyWeight replacement urgency multiplier used by shortage reports
     */
    public void setUrgencyWeight(double urgencyWeight) { this.urgencyWeight = urgencyWeight; }
    // equals() method: Teaches Java how to check if two Node objects are identical
    @Override
    public boolean equals(Object o) {
        if (this == o) return true; // Same memory location?
        if (o == null || getClass() != o.getClass()) return false; // Null or wrong class?
        Node node = (Node) o; // Cast object to Node
        return id == node.id || Objects.equals(name, node.name); // Compare IDs or Names
    }
    // hashCode(): Used by HashMap to quickly find nodes in memory
    @Override
    public int hashCode() { return Objects.hash(id, name); }
    // toString(): Formats node information nicely when printed to screen
    @Override
    public String toString() { return String.format("%s (%s)", name, type); }
}