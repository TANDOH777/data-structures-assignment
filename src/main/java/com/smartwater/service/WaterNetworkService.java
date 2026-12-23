package com.smartwater.service;
import com.smartwater.algorithms.DijkstraShortestPath;
import com.smartwater.algorithms.EdmondsKarpMaxFlow;
import com.smartwater.datastructures.Graph;
import com.smartwater.datastructures.ReportPriorityQueue;
import com.smartwater.model.*;
import com.smartwater.repository.DatabaseManager;
import java.util.*;
/**
 * Service Layer enforcing Dual-Updates across SQLite database & in-memory graph.
 */
public class WaterNetworkService {
    private final Graph networkGraph;
    private final ReportPriorityQueue priorityQueue;
    private final DatabaseManager dbManager;
    private final List<Tanker> tankers;
    private boolean isFloodMode;
    public WaterNetworkService() {
        this.networkGraph = new Graph();
        this.priorityQueue = new ReportPriorityQueue();
        this.dbManager = new DatabaseManager();
        this.tankers = new ArrayList<>();
        this.isFloodMode = false;
    }
    // Dual-Update: Saves Node to DB AND adds to Graph memory
    public void addNode(Node node) {
        dbManager.insertNode(node);
        networkGraph.addNode(node);
    }
    // Dual-Update: Saves Pipe to DB AND adds to Graph memory
    public void addPipe(Pipe pipe) {
        dbManager.insertPipe(pipe);
        networkGraph.addPipe(pipe);
    }
    // Dual-Update: Updates Pipe status in DB AND Graph memory
    public void togglePipeBurst(Pipe pipe, boolean isBurst) {
        pipe.setBurst(isBurst);
        dbManager.updatePipeStatus(pipe.getId(), isBurst);
    }
    public void submitReport(Report report) {
        priorityQueue.addReport(report);
    }
    public void addTanker(Tanker tanker) {
        tankers.add(tanker);
    }
    public void setFloodMode(boolean floodMode) {
        this.isFloodMode = floodMode;
    }
    public boolean isFloodMode() { return isFloodMode; }
    public Graph getNetworkGraph() { return networkGraph; }
    public ReportPriorityQueue getPriorityQueue() { return priorityQueue; }

    /**
     * Resolves the most urgent queued report at a location after a tanker reaches it.
     * The report is removed from the live max-heap and marked RESOLVED for the
     * completion notification; callers then rebuild their displayed queue snapshot.
     *
     * @param destination node where the tanker delivered water
     * @return resolved report, or null when no queued complaint matches the destination
     */
    public Report resolveHighestPriorityReportAt(Node destination) {
        // Ask the heap to remove the most urgent report for this exact destination node.
        Report resolvedReport = priorityQueue.removeHighestPriorityForNode(destination);
        // Preserve an explicit final state on the returned report for audit messages and tests.
        if (resolvedReport != null) {
            resolvedReport.setStatus("RESOLVED");
        }
        // Null tells the UI that arrival occurred without a matching queued complaint to clear.
        return resolvedReport;
    }

    /**
     * Finds a Dijkstra route from the operator-selected source to target without
     * changing tanker availability, allowing the Swing canvas to animate the plan.
     *
     * @param source selected starting node for the route
     * @param destination selected emergency target node
     * @return shortest open route, or an empty result when either endpoint is missing
     */
    public DijkstraShortestPath.PathResult findRoute(Node source, Node destination) {
        // Reject incomplete selector state rather than passing null endpoints into Dijkstra.
        if (source == null || destination == null) {
            return new DijkstraShortestPath.PathResult(Collections.emptyList(), 0.0, 0.0);
        }
        // Run the established shortest-path calculation using the application's road-speed assumption.
        return DijkstraShortestPath.findShortestPath(networkGraph.getAdjacencyList(), source, destination, 40.0);
    }

    /**
     * Calculates a pipeline-only bypass using currently operational pipes and never
     * allocates or moves a tanker; Dijkstra itself excludes every edge marked burst.
     *
     * @param source active water-source node chosen by the operator
     * @param destination affected node the open pipeline should reach
     * @return shortest available route, or an empty result if endpoints are missing or isolated
     */
    public DijkstraShortestPath.PathResult findPipelineReroute(Node source, Node destination) {
        // Reuse the same null-safe route calculation used by dispatch while leaving tanker state untouched.
        return findRoute(source, destination);
    }

    /**
     * Raises a selected node's urgency and refreshes the heap so all reports at that
     * location immediately receive the new score and ordering.
     *
     * @param node location the operator selected on the map
     * @param increment positive amount added to its urgency multiplier
     * @return number of existing complaints associated with the selected location
     */
    public int elevateNodePriority(Node node, double increment) {
        // Ignore invalid or non-positive requests so accidental clicks cannot lower urgency.
        if (node == null || increment <= 0.0) {
            return 0;
        }
        // Count affected complaints before changing the shared node urgency value.
        int affectedReports = (int) priorityQueue.getRawHeap().stream()
                .filter(report -> node.equals(report.getLocationNode())).count();
        // Update the score input used by every report for this location.
        node.setUrgencyWeight(node.getUrgencyWeight() + increment);
        // Reinsert reports because mutating the score input does not reorder an existing heap.
        priorityQueue.refreshPriorities();
        // Give the UI a useful count for its status banner and event log.
        return affectedReports;
    }

    public DijkstraShortestPath.PathResult dispatchNearestTanker(Node destinationNode) {
        Tanker nearestTanker = null;
        DijkstraShortestPath.PathResult bestRoute = null;
        double shortestTime = Double.MAX_VALUE;
        for (Tanker t : tankers) {
            if (t.isAvailable()) {
                DijkstraShortestPath.PathResult result = DijkstraShortestPath.findShortestPath(
                        networkGraph.getAdjacencyList(), t.getCurrentLocationNode(),
                        destinationNode, 40.0
                );
                if (!result.getPath().isEmpty() && result.getEstimatedTimeMinutes() < shortestTime) {
                    shortestTime = result.getEstimatedTimeMinutes();
                    bestRoute = result;
                    nearestTanker = t;
                }
            }
        }
        if (nearestTanker != null) {
            nearestTanker.setAvailable(false);
            nearestTanker.setCurrentLocationNode(destinationNode);
        }
        return bestRoute;

    }
    public EdmondsKarpMaxFlow.FlowResult analyzeNetworkFlow() {
        return EdmondsKarpMaxFlow.computeMaxFlow(networkGraph, isFloodMode);
    }
}