package com.smartwater.model;
/**
 * Represents a Mobile Water Delivery Truck.
 */
public class Tanker {
    private int id;
    private String licensePlate;
    private Node currentLocationNode;
    private double capacityLiters;
    private boolean available;
    public Tanker(int id, String licensePlate, Node currentLocationNode, double capacityLiters, boolean
            available) {
        this.id = id;
        this.licensePlate = licensePlate;
        this.currentLocationNode = currentLocationNode;
        this.capacityLiters = capacityLiters;
        this.available = available;
    }

    public int getId() { return id; }
    public String getLicensePlate() { return licensePlate; }
    public Node getCurrentLocationNode() { return currentLocationNode; }
    public double getCapacityLiters() { return capacityLiters; }
    public boolean isAvailable() { return available; }
    public void setCurrentLocationNode(Node node) { this.currentLocationNode = node; }
    public void setAvailable(boolean available) { this.available = available; }

    @Override
    public String toString() {
        return String.format("Tanker %s at %s [%.0fL] - %s",
                licensePlate, currentLocationNode.getName(), capacityLiters, available ? "Ready" :
                        "Dispatched");
    }
}