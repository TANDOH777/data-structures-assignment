package com.smartwater.model;
/**
 * Models an Emergency Shortage Complaint submitted by citizens/institutions.
 */
public class Report {
    private int id;
    private Node locationNode;
    private int severity; // Scale 1 (Minor) to 5 (Critical Emergency)
    private int daysWithoutWater;
    private String description;
    private long timestamp;
    private String status; // PENDING, DISPATCHED, RESOLVED

    public Report(int id, Node locationNode, int severity, int daysWithoutWater,
                  String description, long timestamp, String status) {
        this.id = id;
        this.locationNode = locationNode;
        this.severity = severity;
        this.daysWithoutWater = daysWithoutWater;
        this.description = description;
        this.timestamp = timestamp;
        this.status = status;
    }
    /**
     * DYNAMIC PRIORITY SCORE FORMULA:
     * Score = (Severity * 2.5) + (LocationUrgencyWeight * 3.0) + (DaysWithoutWater * 4.0)
     * Ensures hospitals outrank residential complaints automatically.
     */
    public double calculatePriorityScore() {
        double weight = (locationNode != null) ? locationNode.getUrgencyWeight() : 1.0;
        return (severity * 2.5) + (weight * 3.0) + (daysWithoutWater * 4.0);
    }
    public int getId() { return id; }
    public Node getLocationNode() { return locationNode; }
    public int getSeverity() { return severity; }
    public int getDaysWithoutWater() { return daysWithoutWater; }
    public String getDescription() { return description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    @Override
    public String toString() {
        return String.format("Report #%d at %s | Score: %.1f | Status: %s",
                id, locationNode.getName(), calculatePriorityScore(), status);
    }
}