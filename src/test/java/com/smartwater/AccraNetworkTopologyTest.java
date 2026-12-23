package com.smartwater;

import com.smartwater.algorithms.DijkstraShortestPath;
import com.smartwater.algorithms.EdmondsKarpMaxFlow;
import com.smartwater.datastructures.Graph;
import com.smartwater.model.Node;
import com.smartwater.service.AccraNetworkFactory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the demo map includes the requested Accra locations and offers
 * several weighted route choices to the Dijkstra shortest-path implementation.
 */
class AccraNetworkTopologyTest {
    /**
     * Ensures all ten physical landmarks and both directional weights are present
     * without opening or writing to the application's SQLite database.
     */
    @Test
    void demoGraphContainsTenLocationsAndThirtyWeightedDirectedEdges() {
        // Build the pure graph representation so the test cannot alter persisted demo data.
        Graph graph = AccraNetworkFactory.createDemoGraph();
        // Count all directional Pipe objects stored in the graph's adjacency lists.
        int edgeCount = graph.getAdjacencyList().values().stream().mapToInt(List::size).sum();

        // The network contains ten locations and fifteen corridors with one edge in each direction.
        assertEquals(10, graph.getAllNodes().size());
        assertEquals(30, edgeCount);
        // Each Pipe must have positive distance and capacity weights for its two algorithms.
        assertTrue(graph.getAdjacencyList().values().stream().flatMap(List::stream)
                .allMatch(pipe -> pipe.getLengthKm() > 0.0 && pipe.getCapacityLitersPerHour() > 0.0));
    }

    /**
     * Confirms Dijkstra chooses the 11 km Circle-to-Achimota route through Tesano
     * instead of the longer alternative through Ridge or Madina.
     */
    @Test
    void dijkstraSelectsShortestOfMultipleMultiHopRoutes() {
        // Build the graph and resolve route endpoints from the same vertex set used by the UI.
        Graph graph = AccraNetworkFactory.createDemoGraph();
        Node circle = findNode(graph, "Kwame Nkrumah Circle Interchange");
        Node tesano = findNode(graph, "Tesano Transport Hub");
        Node achimota = findNode(graph, "Achimota Regional Hospital");
        Node ridge = findNode(graph, "Ridge Hospital & Clinic Complex");

        // Run the production shortest-path implementation using the road-distance edge weights.
        DijkstraShortestPath.PathResult result = DijkstraShortestPath.findShortestPath(
                graph.getAdjacencyList(), circle, achimota, 40.0);

        // The best path traverses the intermediate valve; a different valid branch goes through Ridge.
        assertEquals(List.of(circle, tesano, achimota), result.getPath());
        assertEquals(11.0, result.getTotalDistanceKm(), 0.0001);
        assertTrue(graph.getOutgoingPipes(circle).stream()
                .anyMatch(pipe -> pipe.getToNode().equals(ridge) && pipe.getLengthKm() == 5.0));
    }

    /**
     * Confirms a failed direct corridor is ignored and the open multi-hop pipeline bypass is selected.
     */
    @Test
    void dijkstraUsesOpenPipelineBypassWhenDirectPipeIsBurst() {
        // Build an isolated demonstration graph and resolve the direct-corridor endpoints.
        Graph graph = AccraNetworkFactory.createDemoGraph();
        Node kpong = findNode(graph, "Kpong Water Treatment Plant");
        Node tettehQuarshie = findNode(graph, "Tetteh Quarshie Interchange");
        Node madina = findNode(graph, "Madina Zongo Residential Block");
        // Mark only Kpong's direct-to-Madina direction as failed, just like the selected UI pipe action.
        graph.getOutgoingPipes(kpong).stream()
                .filter(pipe -> pipe.getToNode().equals(madina))
                .findFirst().orElseThrow().setBurst(true);

        // The production Dijkstra routine must choose the operational Tetteh Quarshie bypass instead.
        DijkstraShortestPath.PathResult result = DijkstraShortestPath.findShortestPath(
                graph.getAdjacencyList(), kpong, madina, 40.0);

        // Verify the exact bypass and its summed road distance.
        assertEquals(List.of(kpong, tettehQuarshie, madina), result.getPath());
        assertEquals(39.0, result.getTotalDistanceKm(), 0.0001);
        // Check each selected hop has an operational directed pipe in the graph.
        for (int index = 0; index < result.getPath().size() - 1; index++) {
            Node from = result.getPath().get(index);
            Node to = result.getPath().get(index + 1);
            assertTrue(graph.getOutgoingPipes(from).stream()
                    .anyMatch(pipe -> pipe.getToNode().equals(to) && !pipe.isBurst()));
        }
    }

    /**
     * Checks every physical location can be used as either route endpoint because
     * all road corridors are represented in both directions.
     */
    @Test
    void everyPhysicalNodeCanReachEveryOtherPhysicalNode() {
        // Obtain the pure graph and visit every ordered pair of physical locations.
        Graph graph = AccraNetworkFactory.createDemoGraph();
        for (Node source : graph.getAllNodes()) {
            for (Node destination : graph.getAllNodes()) {
                // Calculate each route independently so the source-equals-target case is covered too.
                DijkstraShortestPath.PathResult result = DijkstraShortestPath.findShortestPath(
                        graph.getAdjacencyList(), source, destination, 40.0);
                // A missing path would mean the dropdown permits a selection the graph cannot route.
                assertFalse(result.getPath().isEmpty(), source.getName() + " cannot reach " + destination.getName());
            }
        }
    }

    /**
     * Verifies each ordered pair can still connect after either of the source's
     * first-hop corridors is removed, demonstrating competing route branches.
     */
    @Test
    void everyDistinctEndpointPairHasTwoIndependentFirstHopChoices() {
        // Build one shared source graph whose edges are filtered into temporary route views.
        Graph graph = AccraNetworkFactory.createDemoGraph();
        for (Node source : graph.getAllNodes()) {
            for (Node destination : graph.getAllNodes()) {
                // A zero-length route needs no alternate first hop, so only check distinct endpoints.
                if (source.equals(destination)) {
                    continue;
                }
                // Count outgoing source corridors that can be removed while a route still exists.
                long survivingFirstHops = graph.getOutgoingPipes(source).stream()
                        .filter(pipe -> hasRouteWithoutPipe(graph, source, destination, pipe.getId()))
                        .count();
                // Require two distinct starting corridors so a direct edge is never the only option.
                assertTrue(survivingFirstHops >= 2,
                        source.getName() + " has fewer than two route choices to " + destination.getName());
            }
        }
    }

    /**
     * Rebuilds a temporary graph without one directed edge and asks Dijkstra whether
     * the requested destination remains reachable through another source corridor.
     *
     * @param graph original topology to copy
     * @param source selected route start
     * @param destination selected route end
     * @param excludedPipeId identifier of the directed edge omitted from the copy
     * @return true when the remaining edges contain a valid route
     */
    private boolean hasRouteWithoutPipe(Graph graph, Node source, Node destination, int excludedPipeId) {
        // Create a separate adjacency structure so the original fixture remains unchanged across checks.
        Graph alternateGraph = new Graph();
        for (Node node : graph.getAllNodes()) {
            alternateGraph.addNode(node);
        }
        // Copy every edge except the chosen first hop, preserving its original Dijkstra and flow weights.
        for (Node node : graph.getAllNodes()) {
            for (var pipe : graph.getOutgoingPipes(node)) {
                if (pipe.getId() != excludedPipeId) {
                    alternateGraph.addPipe(pipe);
                }
            }
        }
        // A non-empty result proves another first-hop branch still reaches the requested destination.
        return !DijkstraShortestPath.findShortestPath(alternateGraph.getAdjacencyList(),
                source, destination, 40.0).getPath().isEmpty();
    }

    /**
     * Confirms the full Accra topology produces usable flood discharge and at least
     * one saturated physical edge for the storm-mode metric and choke-point banner.
     */
    @Test
    void floodAnalysisReportsDischargeAndChokePointsForTheDemoNetwork() {
        // Build the same pure topology as the UI without creating persistence side effects.
        Graph graph = AccraNetworkFactory.createDemoGraph();
        // Run Edmonds-Karp in flood mode so inland runoff is directed toward the Gulf outlet.
        EdmondsKarpMaxFlow.FlowResult result = EdmondsKarpMaxFlow.computeMaxFlow(graph, true);

        // A connected drainage graph must report flow and at least one capacity-limiting corridor.
        assertTrue(result.getMaxFlow() > 0.0);
        assertFalse(result.getBottleneckPipes().isEmpty());
    }

    /**
     * Finds a graph vertex by name for concise route assertions.
     *
     * @param graph topology under test
     * @param name display name to find
     * @return matching graph node
     */
    private Node findNode(Graph graph, String name) {
        // Return the matching node instance so equality and adjacency use the graph's own keys.
        return graph.getAllNodes().stream().filter(node -> node.getName().equals(name)).findFirst().orElseThrow();
    }
}