package com.smartwater.algorithms;
import com.smartwater.datastructures.Graph;
import com.smartwater.model.Node;
import com.smartwater.model.Pipe;

import java.util.*;
/**
 * Edmonds-Karp Algorithm using BFS to compute Maximum Network Flow & Bottlenecks.
 */
public class EdmondsKarpMaxFlow {
    public static class FlowResult {
        private final double maxFlow;
        private final List<Pipe> bottleneckPipes;
        public FlowResult(double maxFlow, List<Pipe> bottleneckPipes) {
            this.maxFlow = maxFlow;
            this.bottleneckPipes = bottleneckPipes;
        }
        public double getMaxFlow() { return maxFlow; }
        public List<Pipe> getBottleneckPipes() { return bottleneckPipes; }
    }
    public static FlowResult computeMaxFlow(Graph networkGraph, boolean isFloodMode) {
        Graph residualGraph = networkGraph.buildResidualGraphWithSuperNodes(isFloodMode);
        Node source = null, sink = null;
        for (Node n : residualGraph.getAllNodes()) {
            if (n.getType() == Node.NodeType.SUPER_SOURCE) source = n;
            if (n.getType() == Node.NodeType.SUPER_SINK) sink = n;
        }
        if (source == null || sink == null) return new FlowResult(0.0, Collections.emptyList());
        double maxFlow = 0.0;
        Map<Pipe, Double> residualCapacities = new HashMap<>();
        for (Node n : residualGraph.getAllNodes()) {
            for (Pipe p : residualGraph.getOutgoingPipes(n)) {
                residualCapacities.put(p, p.getCapacityLitersPerHour());
            }
        }
        while (true) {
            Map<Node, Pipe> parentEdge = new HashMap<>();
            Queue<Node> queue = new ArrayDeque<>();
            queue.add(source);
            while (!queue.isEmpty() && !parentEdge.containsKey(sink)) {
                Node curr = queue.poll();
                for (Pipe edge : residualGraph.getOutgoingPipes(curr)) {
                    Node next = edge.getToNode();
                    if (!parentEdge.containsKey(next) && !next.equals(source) && residualCapacities.get(edge) > 0) {
                        parentEdge.put(next, edge);
                        queue.add(next);
                    }
                }
            }
            if (!parentEdge.containsKey(sink)) break; // Stop when no augmenting path exists
            double bottleneck = Double.MAX_VALUE;

            for (Node curr = sink; !curr.equals(source); curr = parentEdge.get(curr).getFromNode()) {
                Pipe edge = parentEdge.get(curr);
                bottleneck = Math.min(bottleneck, residualCapacities.get(edge));
            }
            for (Node curr = sink; !curr.equals(source); curr = parentEdge.get(curr).getFromNode()) {
                Pipe edge = parentEdge.get(curr);
                residualCapacities.put(edge, residualCapacities.get(edge) - bottleneck);
            }
            maxFlow += bottleneck;
        }
// Bottlenecks are pipes operating at 100% capacity (0 residual capacity)
        List<Pipe> bottlenecks = new ArrayList<>();
        for (Map.Entry<Pipe, Double> entry : residualCapacities.entrySet()) {
            Pipe p = entry.getKey();
            if (entry.getValue() == 0 && p.getFromNode().getType() != Node.NodeType.SUPER_SOURCE
                    && p.getToNode().getType() != Node.NodeType.SUPER_SINK) {
                bottlenecks.add(p);
            }
        }
        return new FlowResult(maxFlow, bottlenecks);
    }
}