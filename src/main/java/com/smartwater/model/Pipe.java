package com.smartwater.model;
/**
 * Pipe represents a directed connection (edge) between two Nodes.
 * Holds physical pipe flow data AND road driving distance data.
 */
public class Pipe {
    private int id; // Pipe ID in database
    private Node fromNode; // Starting location
    private Node toNode; // Ending location
    private double lengthKm; // Weight for Dijkstra Shortest Path (km)
    private double capacityLitersPerHour; // Weight for Edmonds-Karp Max Flow (L/h)
    private double currentFlow; // Current water volume passing through
    private boolean isBurst; // True = Damaged pipe / Blocked road
    private boolean isFloodChannel; // True = Rainy season drainage canal

    public Pipe(int id, Node fromNode, Node toNode, double lengthKm, double capacityLitersPerHour, boolean isBurst, boolean isFloodChannel) {
        this.id = id;
        this.fromNode = fromNode;
        this.toNode = toNode;
        this.lengthKm = lengthKm;
        this.capacityLitersPerHour = capacityLitersPerHour;
        this.currentFlow = 0.0; // Default flow starts at 0
        this.isBurst = isBurst;
        this.isFloodChannel = isFloodChannel;
    }
    // Getters and Setters
    public int getId() { return id; }
    public Node getFromNode() { return fromNode; }
    public Node getToNode() { return toNode; }
    public double getLengthKm() { return lengthKm; }
    public double getCapacityLitersPerHour() { return capacityLitersPerHour; }
    public double getCurrentFlow() { return currentFlow; }
    public boolean isBurst() { return isBurst; }
    public boolean isFloodChannel() { return isFloodChannel; }
    public void setCurrentFlow(double flow) { this.currentFlow = flow; }
    public void setBurst(boolean burst) { isBurst = burst; } // Toggles burst state live!

    @Override
    public String toString() {
        return String.format("%s -> %s [Dist: %.2fkm, Cap: %.0fL/h, Status: %s]",
                fromNode.getName(), toNode.getName(), lengthKm, capacityLitersPerHour,
                isBurst ? "BURST" : "OK");
    }
}