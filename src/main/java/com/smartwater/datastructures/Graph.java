package com.smartwater.datastructures;
import com.smartwater.model.Node;
import com.smartwater.model.Pipe;
import java.util.*;
/**
 * Graph models the entire water network using an Adjacency List.
 * Storage Complexity: O(V + E) where V = Vertices (Nodes) and E = Edges (Pipes).
 */
public class Graph {
    // Map key = Starting Node; Map value = List of outgoing Pipes from that node
    private final Map<Node, List<Pipe>> adjacencyList;
    public Graph() {
        this.adjacencyList = new HashMap<>(); // Initialize empty HashMap in memory
    }
    // Adds a node to the graph if it doesn't already exist
    public void addNode(Node node) {
        adjacencyList.putIfAbsent(node, new ArrayList<>());
    }
    // Connects two nodes with a Pipe edge
    public void addPipe(Pipe pipe) {
        addNode(pipe.getFromNode()); // Ensure start node exists
        addNode(pipe.getToNode()); // Ensure end node exists
        adjacencyList.get(pipe.getFromNode()).add(pipe); // Append pipe to outgoing list
    }
    // Returns read-only view of adjacency list to prevent external corruption
    public Map<Node, List<Pipe>> getAdjacencyList() {
        return Collections.unmodifiableMap(adjacencyList);
    }
    public Set<Node> getAllNodes() { return adjacencyList.keySet(); }

    public List<Pipe> getOutgoingPipes(Node node) {
        return adjacencyList.getOrDefault(node, Collections.emptyList());
    }
/**
 * Builds a residual graph containing virtual SUPER_SOURCE and SUPER_SINK nodes.
 * Needed for running multi-source, multi-sink Edmonds-Karp Max Flow algorithm.
 */
public Graph buildResidualGraphWithSuperNodes(boolean isFloodMode) {
    Graph copy = new Graph();
    for (Node n : getAllNodes()) {
        copy.addNode(n);
    }
    for (Map.Entry<Node, List<Pipe>> entry : adjacencyList.entrySet()) {
        for (Pipe p : entry.getValue()) {
            if (!p.isBurst()) {
                if (isFloodMode && p.getToNode().getType() != Node.NodeType.DRAINAGE_BASIN) {
                    // Floodwater drains opposite the normal supply direction on inland pipes.
                    copy.addPipe(new Pipe(p.getId(), p.getToNode(), p.getFromNode(),
                            p.getLengthKm(), p.getCapacityLitersPerHour(), false, p.isFloodChannel()));
                } else {
                    // Keep the final outlet direction flowing into the marine drainage basin.
                    copy.addPipe(p);
                }
            }
        }
    }
    Node superSource = new Node(-999, "SUPER_SOURCE", Node.NodeType.SUPER_SOURCE, 0, 0, 0, 0, 0);
    Node superSink = new Node(-9999, "SUPER_SINK", Node.NodeType.SUPER_SINK, 0, 0, 0, 0, 0);
    copy.addNode(superSource);
    copy.addNode(superSink);
    if (!isFloodMode) {
// Supply Mode: Super-Source -> Water Plants | Communities -> Super-Sink
        for (Node n : getAllNodes()) {
            if (n.getType() == Node.NodeType.SOURCE) {
                copy.addPipe(new Pipe(-1, superSource, n, 0.1, 1_000_000, false, false));
            } else if (n.getType() == Node.NodeType.COMMUNITY ||
                    n.getType() == Node.NodeType.PRIORITY_HOSPITAL ||
                    n.getType() == Node.NodeType.PRIORITY_SCHOOL) {
                copy.addPipe(new Pipe(-2, n, superSink, 0.1, n.getDemandLitersPerDay() /
                        24.0, false, false));
            }
        }
    } else {
// Flood Mode: Inundated Communities -> Super-Source | Drainage Basins -> Super-Sink
        for (Node n : getAllNodes()) {
            if (n.getType() == Node.NodeType.COMMUNITY ||
                    n.getType() == Node.NodeType.PRIORITY_HOSPITAL ||
                    n.getType() == Node.NodeType.JUNCTION) {
                // Communities, critical facilities, and junctions can all contribute runoff.
                copy.addPipe(new Pipe(-1, superSource, n, 0.1, 500_000, false, true));
            } else if (n.getType() == Node.NodeType.DRAINAGE_BASIN) {
                copy.addPipe(new Pipe(-2, n, superSink, 0.1, 1_000_000, false, true));
            }
        }
    }
    return copy;
}
}