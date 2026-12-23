package com.smartwater;

import com.smartwater.algorithms.EdmondsKarpMaxFlow;
import com.smartwater.datastructures.Graph;
import com.smartwater.model.Node;
import com.smartwater.model.Pipe;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Checks that flood-mode edges carry inland runoff toward the marine outlet.
 */
class FloodRoutingTest {
    /**
     * Builds a small hospital-to-junction-to-basin network and confirms that flood
     * mode reverses the inland supply edge while preserving the outlet direction.
     */
    @Test
    void floodFlowReachesTheDrainageBasinThroughReversedInlandPipe() {
        // Define the three geographic roles needed for the flood drainage path.
        Node circle = new Node(1, "Circle", Node.NodeType.JUNCTION,
                5.5, -0.2, 0, 0, 1.0);
        Node hospital = new Node(2, "Hospital", Node.NodeType.PRIORITY_HOSPITAL,
                5.6, -0.2, 100, 100, 1.0);
        Node basin = new Node(3, "Marine Basin", Node.NodeType.DRAINAGE_BASIN,
                5.4, -0.2, 0, 0, 1.0);
        // Model the ordinary supply direction into the hospital and the outlet into the sea.
        Graph graph = new Graph();
        graph.addPipe(new Pipe(1, circle, hospital, 1.0, 100.0, false, false));
        graph.addPipe(new Pipe(2, circle, basin, 1.0, 60.0, false, true));

        // Run Edmonds-Karp in flood mode, which should route runoff hospital -> circle -> basin.
        EdmondsKarpMaxFlow.FlowResult result = EdmondsKarpMaxFlow.computeMaxFlow(graph, true);

        // The outlet is the narrowest edge, so its capacity limits the total discharge.
        assertEquals(60.0, result.getMaxFlow(), 0.0001);
    }
}