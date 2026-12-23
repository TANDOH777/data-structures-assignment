package com.smartwater.algorithms;
import com.smartwater.model.Node;
import com.smartwater.model.Pipe;
import java.util.*;
public class DijkstraShortestPath {
    // Inner helper class to hold path results for display on GUI
    public static class PathResult {
        private final List<Node> path;
        private final double totalDistanceKm;
        private final double estimatedTimeMinutes;
        public PathResult(List<Node> path, double totalDistanceKm, double estimatedTimeMinutes) {
            this.path = path;
            this.totalDistanceKm = totalDistanceKm;
            this.estimatedTimeMinutes = estimatedTimeMinutes;
        }
        public List<Node> getPath() { return path; }
        public double getTotalDistanceKm() { return totalDistanceKm; }
        public double getEstimatedTimeMinutes() { return estimatedTimeMinutes; }
    @Override
    public String toString() {
        if (path.isEmpty()) return "No valid path found (Road Blocked or Disconnected).";
        StringBuilder sb = new StringBuilder();
        sb.append("Path: ");
        for (int i = 0; i < path.size(); i++) {
            sb.append(path.get(i).getName());
            if (i < path.size() - 1) sb.append(" -> ");
        }
        sb.append(String.format("\nTotal Distance: %.1f km", totalDistanceKm));
        sb.append(String.format("\nEst. Driving Time: %.1f minutes", estimatedTimeMinutes));
        return sb.toString();
    }
}
// NodeDistance helper for PriorityQueue state tracking in Dijkstra

    private static class NodeDistance implements Comparable<NodeDistance> {
        final Node node;
        final double distance;
        NodeDistance(Node node, double distance) { this.node = node; this.distance = distance; }
        @Override public int compareTo(NodeDistance o)
        {
            return Double.compare(this.distance, o.distance);
        }
    }
    /**
     * Finds shortest open road path using Dijkstra's Algorithm and calculates driving time.
     */
    public static PathResult findShortestPath(Map<Node, List<Pipe>> graph, Node start, Node destination, double avgSpeedKmH)
    {
        Map<Node, Double> distances = new HashMap<>(); // Stores shortest known distance to each node
        Map<Node, Node> previousNodes = new HashMap<>(); // Stores predecessor node to reconstruct path
        PriorityQueue<NodeDistance> pq = new PriorityQueue<>();
        Set<Node> visited = new HashSet<>();
// 1. Initialize all distances to Infinity
        for (Node node : graph.keySet()) {
            distances.put(node, Double.MAX_VALUE);
        }
        distances.put(start, 0.0);
        pq.add(new NodeDistance(start, 0.0));

        while (!pq.isEmpty()) {
            NodeDistance current = pq.poll();
            Node currentNode = current.node;

            if (visited.contains(currentNode)) continue;
            visited.add(currentNode);

            if (currentNode.equals(destination)) break; // Reached goal!

            // Traverse outgoing pipes
            for (Pipe edge : graph.getOrDefault(currentNode, Collections.emptyList())) {
                if (edge.isBurst()) continue; // SKIP BURST PIPES / BLOCKED ROADS!
                Node neighbor = edge.getToNode();
                double weight = edge.getLengthKm();
                double newDist = distances.get(currentNode) + weight;
                if (newDist < distances.getOrDefault(neighbor, Double.MAX_VALUE)) {
                    distances.put(neighbor, newDist);
                    previousNodes.put(neighbor, currentNode);
                    pq.add(new NodeDistance(neighbor, newDist));
                }
            }
        }
        if (distances.get(destination) == Double.MAX_VALUE) {
            return new PathResult(Collections.emptyList(), 0.0, 0.0); // Path blocked
        }
// Reconstruct path backward from destination to start
        List<Node> path = new ArrayList<>();
        Node curr = destination;
        while (curr != null) { path.add(0, curr); curr = previousNodes.get(curr); }
// BASIC MATH: Time = (Distance / Speed) * 60 + Traffic Overhead
        double totalDist = distances.get(destination);
        int junctionsCount = Math.max(0, path.size() - 2);
        double travelTimeMinutes = (totalDist / avgSpeedKmH) * 60.0 + (junctionsCount * 2.0);
        return new PathResult(path, totalDist, travelTimeMinutes);
    }
}