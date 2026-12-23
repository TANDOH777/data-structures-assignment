package com.smartwater.service;

import com.smartwater.datastructures.Graph;
import com.smartwater.model.Node;
import com.smartwater.model.Pipe;
import com.smartwater.model.Report;
import com.smartwater.model.Tanker;

import java.util.List;

/**
 * Creates a reproducible Greater Accra demo network with geographic locations,
 * weighted road/pipeline corridors, and starter operations for the Swing dashboard.
 */
public final class AccraNetworkFactory {
    /**
     * Prevents construction of this utility class because its public operations are static.
     */
    private AccraNetworkFactory() {
    }

    /**
     * Creates the live application service, persists its physical graph, and adds
     * sample relief and complaint data for the first dashboard presentation.
     *
     * @return service initialized with the Accra demonstration network
     */
    public static WaterNetworkService createDemoService() {
        // Create the domain service first so node and pipe additions use its dual-update persistence.
        WaterNetworkService service = new WaterNetworkService();
        // Build a pure in-memory topology so the exact same network can be tested independently.
        Graph demoGraph = createDemoGraph();
        // Copy each physical vertex into the service and its SQLite-backed repository.
        for (Node node : demoGraph.getAllNodes()) {
            service.addNode(node);
        }
        // Copy every directed road edge, including both directions of each modeled corridor.
        for (Node node : demoGraph.getAllNodes()) {
            for (Pipe pipe : demoGraph.getOutgoingPipes(node)) {
                service.addPipe(pipe);
            }
        }
        // Retrieve the known treatment plants and facilities for initial live-demo records.
        Node kpong = findNode(demoGraph, "Kpong Water Treatment Plant");
        Node achimota = findNode(demoGraph, "Achimota Regional Hospital");
        Node ridge = findNode(demoGraph, "Ridge Hospital & Clinic Complex");
        Node madina = findNode(demoGraph, "Madina Zongo Residential Block");
        // Register a relief tanker at Kpong so the default route begins at the primary plant.
        service.addTanker(new Tanker(1, "GT-4052-22", kpong, 10000, true));
        // Seed complaints across the community and both hospitals for priority demonstrations.
        long reportTime = System.currentTimeMillis();
        service.submitReport(new Report(1, madina, 5, 2,
                "Water outage affecting Madina residents", reportTime, "PENDING"));
        service.submitReport(new Report(2, achimota, 4, 3,
                "Surgery ward water shortage", reportTime, "PENDING"));
        service.submitReport(new Report(3, ridge, 4, 1,
                "Clinic reserve tank running low", reportTime, "PENDING"));
        // Return the fully configured service as the single source of live application state.
        return service;
    }

    /**
     * Builds the geographic network without creating a database connection, allowing
     * tests and other callers to inspect its vertices and weighted edges safely.
     *
     * @return graph containing ten physical locations and fifteen two-way corridors
     */
    public static Graph createDemoGraph() {
        // Create the two water plants with coordinates and role-specific display data.
        Node kpong = new Node(1, "Kpong Water Treatment Plant", Node.NodeType.SOURCE,
                6.0500, 0.0700, 0, 0, 1.0);
        Node weija = new Node(2, "Weija Dam Treatment Facility", Node.NodeType.SOURCE,
                5.5900, -0.3400, 0, 0, 1.0);
        // Create the three major road junctions used to branch and merge shortest routes.
        Node circle = new Node(3, "Kwame Nkrumah Circle Interchange", Node.NodeType.JUNCTION,
                5.5586, -0.2070, 0, 0, 1.0);
        Node tettehQuarshie = new Node(4, "Tetteh Quarshie Interchange", Node.NodeType.JUNCTION,
                5.6250, -0.1710, 0, 0, 1.0);
        Node lapaz = new Node(5, "Lapaz Motorway Junction", Node.NodeType.JUNCTION,
                5.6030, -0.2450, 0, 0, 1.0);
        // Add Tesano as an intermediate valve so dispatches can show realistic multi-hop routes.
        Node tesano = new Node(6, "Tesano Transport Hub", Node.NodeType.JUNCTION,
                5.5940, -0.2180, 0, 0, 1.0);
        // Create the two high-priority health facilities with population-independent demand values.
        Node achimota = new Node(7, "Achimota Regional Hospital", Node.NodeType.PRIORITY_HOSPITAL,
                5.6128, -0.2241, 1200, 50000, 10.0);
        Node ridge = new Node(8, "Ridge Hospital & Clinic Complex", Node.NodeType.PRIORITY_HOSPITAL,
                5.5650, -0.1960, 950, 42000, 9.0);
        // Represent Madina as the residential demand location that operators can elevate.
        Node madina = new Node(9, "Madina Zongo Residential Block", Node.NodeType.COMMUNITY,
                5.6683, -0.1662, 15000, 120000, 3.0);
        // Keep the marine basin as the terminal drainage location on the southern coast.
        Node marineBasin = new Node(10, "Gulf of Guinea Marine Drainage Basin",
                Node.NodeType.DRAINAGE_BASIN, 5.5300, -0.2000, 0, 0, 1.0);

        // Store the ten physical nodes in one list so graph creation and review use one inventory.
        List<Node> nodes = List.of(kpong, weija, circle, tettehQuarshie, lapaz,
                tesano, achimota, ridge, madina, marineBasin);
        // Create the graph and register every location before connecting its road network.
        Graph graph = new Graph();
        for (Node node : nodes) {
            graph.addNode(node);
        }

        // Start directed pipe identifiers at 101, retaining stable IDs for database updates.
        int nextPipeId = 101;
        // Connect Kpong into the eastern corridor and provide a competing Kpong-to-Madina route.
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, kpong, tettehQuarshie, 31.0, 150000, false);
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, kpong, madina, 35.0, 110000, false);
        // Link the eastern interchange to Madina and Achimota through separate route choices.
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, tettehQuarshie, madina, 8.0, 90000, false);
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, tettehQuarshie, achimota, 9.0, 85000, false);
        // Give Madina multiple westbound paths and connect the hospital to the Tesano valve.
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, madina, achimota, 12.0, 75000, false);
        // Connect both hospitals directly so Ridge-to-Achimota routing has a real alternate corridor.
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, ridge, achimota, 9.0, 60000, false);
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, achimota, tesano, 5.0, 85000, false);
        // Join the western motorway corridor to Tesano and Circle using independent alternatives.
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, tesano, lapaz, 6.0, 80000, false);
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, lapaz, weija, 18.0, 110000, false);
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, weija, circle, 15.0, 95000, false);
        // Add central shortcuts through Circle and Ridge to produce competing multi-hop paths.
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, circle, tesano, 6.0, 75000, false);
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, circle, ridge, 5.0, 75000, false);
        // Keep the demonstration burst control connected while preserving the shorter Tesano route.
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, circle, achimota, 16.0, 70000, false);
        // Connect the Gulf outlet to Circle and Weija so both locations have competing drainage routes.
        nextPipeId = addTwoWayCorridor(graph, nextPipeId, circle, marineBasin, 4.0, 200000, true);
        addTwoWayCorridor(graph, nextPipeId, weija, marineBasin, 20.0, 125000, true);
        // Return the fully connected graph; every selected physical node can route to every other.
        return graph;
    }

    /**
     * Adds one weighted road corridor in both directions so any selected node can
     * serve as a route origin or destination without losing its capacity metadata.
     *
     * @param graph graph receiving the two directed pipe objects
     * @param firstPipeId stable ID assigned to the forward edge
     * @param first one geographic endpoint
     * @param second the other geographic endpoint
     * @param distanceKm Dijkstra weight in kilometers shared by both directions
     * @param capacityLitersPerHour Edmonds-Karp edge capacity shared by both directions
     * @param floodChannel whether this corridor provides a drainage outlet
     * @return next unused pipe ID after both directional edges have been added
     */
    private static int addTwoWayCorridor(Graph graph, int firstPipeId, Node first, Node second,
                                         double distanceKm, double capacityLitersPerHour,
                                         boolean floodChannel) {
        // Add the first direction as a normal weighted edge from the first location to the second.
        graph.addPipe(new Pipe(firstPipeId, first, second, distanceKm,
                capacityLitersPerHour, false, floodChannel));
        // Add the reverse direction with a distinct ID so both route directions remain independently addressable.
        graph.addPipe(new Pipe(firstPipeId + 1, second, first, distanceKm,
                capacityLitersPerHour, false, floodChannel));
        // Reserve the next two IDs for the following physical corridor.
        return firstPipeId + 2;
    }

    /**
     * Finds a known location by its stable display name while assembling demo-only records.
     *
     * @param graph graph containing the physical node inventory
     * @param name exact node name to retrieve
     * @return matching node, or null when the factory's inventory is inconsistent
     */
    private static Node findNode(Graph graph, String name) {
        // Scan the small fixed node inventory and return the shared graph instance.
        for (Node node : graph.getAllNodes()) {
            if (node.getName().equals(name)) {
                return node;
            }
        }
        // Returning null allows service-level validation to expose a bad factory reference.
        return null;
    }
}