package com.smartwater.ui;

import com.smartwater.algorithms.DijkstraShortestPath;
import com.smartwater.algorithms.EdmondsKarpMaxFlow;
import com.smartwater.model.Node;
import com.smartwater.model.Pipe;
import com.smartwater.model.Report;
import com.smartwater.service.WaterNetworkService;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Main operator window for the Accra water network, routing, flood analysis,
 * emergency complaint queue, and live status notifications.
 */
public class MainFrame extends JFrame {
    // Keep one service reference so UI actions and the map use the same live graph state.
    private final WaterNetworkService service;
    // Draw the map and host map-click, route, tanker, and flood interactions.
    private GraphCanvasPanel canvasPanel;
    // Hold user-selected route endpoints so dispatch is not tied to a hard-coded hospital.
    private JComboBox<Node> sourceSelector;
    private JComboBox<Node> targetSelector;
    // Let operators target any directed graph edge for burst simulation or repair.
    private JComboBox<Pipe> pipeSelector;
    // Store JTable rows independently from the domain heap so they can be rebuilt after updates.
    private DefaultTableModel priorityTableModel;
    // Render one card per complaint with visual severity and live priority details.
    private JPanel complaintCardsPanel;
    // Show timestamped operator actions and algorithm results in the Operations tab.
    private JTextArea logTextArea;
    // Communicate the current application mode and retain the latest tanker-arrival status.
    private JLabel modeStatusLabel;

    /**
     * Creates and lays out the command-center window around the shared application service.
     *
     * @param service initialized network service containing Accra nodes and reports
     */
    public MainFrame(WaterNetworkService service) {
        // Retain the application's single source of truth for nodes, pipes, and reports.
        this.service = service;
        // Build Swing components before the application launcher makes this frame visible.
        initUI();
    }

    /**
     * Creates the responsive split layout, wires map callbacks, and fills the complaint desk.
     */
    private void initUI() {
        // Give the window a clear title identifying its city and operational purpose.
        setTitle("Smart Water & Flood Management System - Accra Command Center");
        // Exit cleanly when the operator closes the command center.
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        // Set a spacious initial size while allowing the map/control split to resize.
        setSize(1320, 850);
        // Protect button labels and complaint cards from being crushed at tiny window sizes.
        setMinimumSize(new Dimension(1080, 700));
        // Center the first frame on the operator's screen.
        setLocationRelativeTo(null);
        // Build the map component using the same service as the control panels.
        canvasPanel = new GraphCanvasPanel(service);
        // Forward node clicks to the priority action, where scores and the JTable are refreshed.
        canvasPanel.setNodeClickListener(this::handleNodePriorityClick);
        // Display the destination and calculated trip metrics after the animated vehicle arrives.
        canvasPanel.setArrivalListener(pathResult -> {
            // Read the final route vertex so the banner and dialog name the same destination.
            Node destination = pathResult.getPath().get(pathResult.getPath().size() - 1);
            // Fulfill the most urgent complaint at this location by removing it from the live max-heap.
            Report resolvedReport = service.resolveHighestPriorityReportAt(destination);
            // Rebuild both the JTable and complaint cards so the completed crisis disappears immediately.
            refreshPriorityDisplay();
            // Format the algorithm's Dijkstra distance and estimated travel time for the operator.
            String resolutionStatus = resolvedReport == null
                    ? "NO QUEUED COMPLAINT" : "COMPLAINT CLEARED";
            String arrivalSummary = String.format("TANKER ARRIVED  •  %.1f km  •  %.1f min  •  %s",
                    pathResult.getTotalDistanceKm(), pathResult.getEstimatedTimeMinutes(), resolutionStatus);
            // Keep the arrival state visible after the dialog is dismissed.
            setModeStatus(arrivalSummary, new Color(21, 112, 82));
            // Record the destination and route metrics in the operations log.
            appendLog(String.format("TANKER ARRIVAL CONFIRMED: %s  •  %.1f km  •  %.1f min  •  %s",
                    destination.getName(), pathResult.getTotalDistanceKm(),
                    pathResult.getEstimatedTimeMinutes(), resolvedReport == null
                            ? "no matching queued complaint" : "Report #" + resolvedReport.getId() + " resolved"));
            // Show a Swing notification containing the complete route result.
            JOptionPane.showMessageDialog(this,
                    String.format("Tanker arrived at %s.%nRoute distance: %.1f km%nEstimated travel time: %.1f minutes%n%s",
                            destination.getName(), pathResult.getTotalDistanceKm(), pathResult.getEstimatedTimeMinutes(),
                            resolvedReport == null
                                    ? "No queued shortage complaint was associated with this destination."
                                    : "Complaint fulfilled and cleared: Report #" + resolvedReport.getId()),
                    "Tanker Arrival Confirmed", JOptionPane.INFORMATION_MESSAGE);
        });
        // Create the main side-by-side map and operator controls layout.
        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        // Allocate most width to the map while keeping controls readable at the minimum size.
        splitPane.setResizeWeight(0.69);
        splitPane.setDividerLocation(850);
        splitPane.setContinuousLayout(true);
        // Put the geographic canvas on the left and the tabbed operator workspace on the right.
        splitPane.setLeftComponent(canvasPanel);
        splitPane.setRightComponent(createRightControlPanel());
        // Add the map/control split to the frame's center region.
        add(splitPane, BorderLayout.CENTER);
        // Add the title and high-visibility mode indicator above the main workspace.
        add(createTopHeaderBar(), BorderLayout.NORTH);
        // Populate rows and rich cards from the current max-heap snapshot at startup.
        refreshPriorityDisplay();
    }

    /**
     * Builds the dark header with dashboard title and a contrasting live-state banner.
     *
     * @return header panel used at the top of the main frame
     */
    private JPanel createTopHeaderBar() {
        // Use a border layout to keep title and status banner separated at varying widths.
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setBackground(new Color(15, 23, 42));
        header.setBorder(BorderFactory.createEmptyBorder(12, 18, 12, 18));
        // Create a bold, readable dashboard title for the live presentation.
        JLabel titleLabel = new JLabel("ACCRA MUNICIPAL WATER & FLOOD COMMAND CENTER");
        titleLabel.setFont(new Font("SansSerif", Font.BOLD, 18));
        titleLabel.setForeground(Color.WHITE);
        // Create the initial status banner before a route or flood mode is active.
        modeStatusLabel = new JLabel("OPERATIONAL SUPPLY MODE  •  READY", SwingConstants.CENTER);
        modeStatusLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        modeStatusLabel.setForeground(Color.WHITE);
        modeStatusLabel.setOpaque(true);
        modeStatusLabel.setBackground(new Color(35, 108, 83));
        modeStatusLabel.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(new Color(103, 226, 164), 2, true),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));
        // Keep the title left aligned and the active-state banner visible on the right.
        header.add(titleLabel, BorderLayout.WEST);
        header.add(modeStatusLabel, BorderLayout.EAST);
        return header;
    }

    /**
     * Creates the two-tab operator panel so controls and complaint cards have usable space.
     *
     * @return tabbed workspace containing operations and shortage management
     */
    private JTabbedPane createRightControlPanel() {
        // Separate live operations from complaint triage to avoid crowding the map controls.
        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(new Font("SansSerif", Font.BOLD, 13));
        // Add source/target selectors, action buttons, and the event log to the first tab.
        tabs.addTab("LIVE OPERATIONS", createOperationsTab());
        // Add a sortable-by-priority snapshot and rich complaint cards to the second tab.
        tabs.addTab("SHORTAGE DESK", createComplaintManagementTab());
        return tabs;
    }

    /**
     * Creates source/target selectors, high-visibility action buttons, and a live event log.
     *
     * @return operations tab panel
     */
    private JPanel createOperationsTab() {
        // Place route selectors and actions above a growing log area.
        JPanel panel = new JPanel(new BorderLayout(10, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        // Create three labeled rows for route endpoints and the specific pipe under maintenance.
        JPanel selectorPanel = new JPanel(new GridLayout(3, 2, 8, 8));
        selectorPanel.setBorder(BorderFactory.createTitledBorder("ROUTE ENDPOINTS & PIPE MAINTENANCE"));
        sourceSelector = new JComboBox<>();
        targetSelector = new JComboBox<>();
        sourceSelector.setFont(new Font("SansSerif", Font.BOLD, 13));
        targetSelector.setFont(new Font("SansSerif", Font.BOLD, 13));
        // Keep only physical graph nodes so virtual max-flow nodes cannot be selected as stops.
        List<Node> selectableNodes = new ArrayList<>(service.getNetworkGraph().getAllNodes());
        selectableNodes.removeIf(node -> node.getType() == Node.NodeType.SUPER_SOURCE
                || node.getType() == Node.NodeType.SUPER_SINK);
        // Sort names alphabetically so endpoint options are easy to scan during the presentation.
        selectableNodes.sort(Comparator.comparing(Node::getName));
        // Fill both selectors from the exact node instances owned by the graph.
        for (Node node : selectableNodes) {
            sourceSelector.addItem(node);
            targetSelector.addItem(node);
        }
        // Select Kpong as the named primary plant rather than relying on hash-map iteration order.
        Node defaultSource = findNodeByName("Kpong Water Treatment Plant");
        // Fall back to any configured source if a customized graph does not include Kpong.
        if (defaultSource == null) {
            defaultSource = findNodeByType(Node.NodeType.SOURCE);
        }
        if (defaultSource != null) {
            sourceSelector.setSelectedItem(defaultSource);
        }
        // Select Achimota by default because it represents the primary sample hospital complaint.
        Node defaultTarget = findNodeByName("Achimota Regional Hospital");
        // Fall back to another hospital when the dashboard is supplied with a custom network.
        if (defaultTarget == null) {
            defaultTarget = findNodeByType(Node.NodeType.PRIORITY_HOSPITAL);
        }
        if (defaultTarget != null) {
            targetSelector.setSelectedItem(defaultTarget);
        }
        // Gather all directed pipe objects so either direction of every corridor can be selected.
        pipeSelector = new JComboBox<>();
        List<Pipe> selectablePipes = new ArrayList<>();
        for (Node node : service.getNetworkGraph().getAllNodes()) {
            // Each adjacency list contains the outgoing directed edges owned by this node.
            selectablePipes.addAll(service.getNetworkGraph().getOutgoingPipes(node));
        }
        // Sort by endpoint names so operators can locate a pipe predictably in the dropdown.
        selectablePipes.sort(Comparator.comparing((Pipe pipe) -> pipe.getFromNode().getName())
                .thenComparing(pipe -> pipe.getToNode().getName()));
        // Insert the actual graph edges so burst changes affect the same objects Dijkstra traverses.
        for (Pipe pipe : selectablePipes) {
            pipeSelector.addItem(pipe);
        }
        // Use concise landmark names so direction, weight, and failure status fit the selector popup.
        pipeSelector.setRenderer(new DefaultListCellRenderer() {
            /**
             * Formats each graph edge as a compact maintenance choice while preserving Swing selection styling.
             */
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean isSelected, boolean cellHasFocus) {
                // Let Swing paint focus and selection state before adding the pipe's operator-facing summary.
                JLabel label = (JLabel) super.getListCellRendererComponent(
                        list, value, index, isSelected, cellHasFocus);
                if (value instanceof Pipe pipe) {
                    // Display endpoints, distance, capacity, and current status without the long full names.
                    label.setText(String.format("#%d  %s → %s  •  %.1f km  •  %.0f kL/h  •  %s",
                            pipe.getId(), getShortPipeNodeName(pipe.getFromNode()),
                            getShortPipeNodeName(pipe.getToNode()), pipe.getLengthKm(),
                            pipe.getCapacityLitersPerHour() / 1000.0,
                            pipe.isBurst() ? "BURST" : "OPEN"));
                }
                // Return Swing's configured cell so keyboard navigation and popup rendering remain standard.
                return label;
            }
        });
        // Keep the familiar Circle-to-Achimota corridor selected initially when it exists.
        selectablePipes.stream()
                .filter(pipe -> pipe.getFromNode().getName().equals("Kwame Nkrumah Circle Interchange")
                        && pipe.getToNode().getName().equals("Achimota Regional Hospital"))
                .findFirst().ifPresent(pipeSelector::setSelectedItem);
        // Put visible labels beside each editable route selector.
        selectorPanel.add(createSelectorLabel("WATER SOURCE / DEPOT"));
        selectorPanel.add(sourceSelector);
        selectorPanel.add(createSelectorLabel("EMERGENCY DESTINATION"));
        selectorPanel.add(targetSelector);
        selectorPanel.add(createSelectorLabel("PIPE TO BURST / REPAIR"));
        selectorPanel.add(pipeSelector);
        // Update the map endpoint rings as soon as either dropdown changes.
        sourceSelector.addActionListener(event -> updateSelectedMapNodes());
        targetSelector.addActionListener(event -> updateSelectedMapNodes());
        // Emphasize the exact directed pipe currently chosen for maintenance.
        pipeSelector.addActionListener(event -> canvasPanel.setSelectedPipe((Pipe) pipeSelector.getSelectedItem()));
        // Apply the initial default selections to the map before the first user interaction.
        updateSelectedMapNodes();
        // Lay out large, color-coded controls with enough vertical padding for live operation.
        JPanel buttonsPanel = new JPanel(new GridLayout(6, 1, 9, 9));
        buttonsPanel.setBorder(BorderFactory.createEmptyBorder(10, 0, 10, 0));
        buttonsPanel.add(createControlButton("SIMULATE BURST ON SELECTED PIPE",
                new Color(255, 202, 205), this::handleBurstSelectedPipe));
        buttonsPanel.add(createControlButton("REPAIR SELECTED PIPE / STOP BURST",
                new Color(196, 235, 208), this::handleRepairSelectedPipe));
        buttonsPanel.add(createControlButton("DISPATCH TANKER  •  DIJKSTRA ROUTE",
                new Color(173, 211, 255), this::handleDispatchTanker));
        buttonsPanel.add(createControlButton("SHOW PIPELINE REROUTE  •  NO TANKER",
                new Color(172, 229, 244), this::handlePipelineReroute));
        buttonsPanel.add(createControlButton("RUN EDMONDS–KARP FLOW ANALYSIS",
                new Color(183, 231, 197), this::handleMaxFlowAnalysis));
        buttonsPanel.add(createControlButton("TOGGLE RAINY-SEASON FLOOD MODE",
                new Color(218, 227, 239), this::handleToggleFloodMode));
        // Combine dropdowns and controls into a compact top region.
        JPanel controls = new JPanel(new BorderLayout());
        controls.add(selectorPanel, BorderLayout.NORTH);
        controls.add(buttonsPanel, BorderLayout.CENTER);
        panel.add(controls, BorderLayout.NORTH);
        // Create a readable, scrollable log so long live demos do not hide recent events.
        logTextArea = new JTextArea(12, 30);
        logTextArea.setEditable(false);
        logTextArea.setLineWrap(true);
        logTextArea.setWrapStyleWord(true);
        logTextArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        JScrollPane logScrollPane = new JScrollPane(logTextArea);
        logScrollPane.setBorder(BorderFactory.createTitledBorder("SYSTEM EVENT LOG"));
        panel.add(logScrollPane, BorderLayout.CENTER);
        // Display the chosen endpoints on the map once their initial values have been set.
        updateSelectedMapNodes();
        return panel;
    }

    /**
     * Maps long domain names to concise labels for the pipe-maintenance dropdown.
     *
     * @param node endpoint whose label will be shown in a compact selector row
     * @return a short landmark name, or the full name for an unrecognized location
     */
    private String getShortPipeNodeName(Node node) {
        // Preserve familiar place identities while keeping two endpoints readable in one control row.
        return switch (node.getName()) {
            case "Kpong Water Treatment Plant" -> "Kpong Plant";
            case "Weija Dam Treatment Facility" -> "Weija Dam";
            case "Kwame Nkrumah Circle Interchange" -> "Circle";
            case "Tetteh Quarshie Interchange" -> "Tetteh Q.";
            case "Lapaz Motorway Junction" -> "Lapaz";
            case "Tesano Transport Hub" -> "Tesano";
            case "Achimota Regional Hospital" -> "Achimota Hosp.";
            case "Ridge Hospital & Clinic Complex" -> "Ridge Hosp.";
            case "Madina Zongo Residential Block" -> "Madina";
            case "Gulf of Guinea Marine Drainage Basin" -> "Marine Basin";
            default -> node.getName();
        };
    }

    /**
     * Creates the complaint table and colored summary cards for emergency triage.
     *
     * @return complaint-management tab panel
     */
    private JPanel createComplaintManagementTab() {
        // Keep the table and cards in a vertical split so either view can be resized interactively.
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        String[] columns = {"ID", "Location", "Severity", "Days", "Priority Score"};
        // The JTable is a read-only projection; all score changes flow through the service.
        priorityTableModel = new DefaultTableModel(columns, 0) {

            @Override
            public boolean isCellEditable(int row, int column) {
                // Keep all displayed cells read-only so the report queue remains authoritative.
                return false;
            }
        };
        // Create a high-contrast table for the max-heap's current priority order.
        JTable priorityTable = new JTable(priorityTableModel);
        priorityTable.setRowHeight(28);
        priorityTable.setFont(new Font("SansSerif", Font.PLAIN, 12));
        priorityTable.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 12));
        priorityTable.setFillsViewportHeight(true);
        JScrollPane tableScrollPane = new JScrollPane(priorityTable);
        tableScrollPane.setBorder(BorderFactory.createTitledBorder("MAX-HEAP  •  HIGHEST PRIORITY FIRST"));
        // Create a vertical panel that will receive refreshed severity cards.
        complaintCardsPanel = new JPanel();
        complaintCardsPanel.setLayout(new BoxLayout(complaintCardsPanel, BoxLayout.Y_AXIS));
        complaintCardsPanel.setBackground(new Color(246, 248, 251));
        // Put cards in a scroll pane so the view remains usable as more reports arrive.
        JScrollPane cardsScrollPane = new JScrollPane(complaintCardsPanel);
        cardsScrollPane.setBorder(BorderFactory.createTitledBorder("SHORTAGE COMPLAINT CARDS"));
        // Split table and cards while preserving enough space for both at common screen sizes.
        JSplitPane complaintSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
                tableScrollPane, cardsScrollPane);
        complaintSplit.setResizeWeight(0.43);
        complaintSplit.setDividerLocation(260);
        complaintSplit.setContinuousLayout(true);
        panel.add(complaintSplit, BorderLayout.CENTER);
        return panel;
    }


    private JLabel createSelectorLabel(String text) {
        // Use a dark blue-gray label so selector prompts remain legible on a light panel.
        JLabel label = new JLabel(text);
        label.setFont(new Font("SansSerif", Font.BOLD, 11));
        label.setForeground(new Color(44, 58, 71));
        return label;
    }


    private JButton createControlButton(String text, Color background, Runnable action) {
        // Configure a bold font and minimum height so controls are easy to read and hit.
        JButton button = new JButton(text);
        button.setFont(new Font("SansSerif", Font.BOLD, 14));
        // Use black bold typography on deliberately light backgrounds for high contrast.
        button.setForeground(Color.BLACK);
        button.setBackground(background);
        button.setOpaque(true);
        button.setFocusPainted(false);
        button.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(background.darker(), 2, true),
                BorderFactory.createEmptyBorder(11, 12, 11, 12)));
        button.setMargin(new Insets(10, 12, 10, 12));
        button.setPreferredSize(new Dimension(360, 56));
        // Keep all actions on Swing's Event Dispatch Thread, as Swing listeners normally run there.
        button.addActionListener(event -> action.run());
        return button;
    }

    /*
      Marks the exact dropdown-selected pipe as burst and lets Dijkstra avoid that edge.
     */
    private void handleBurstSelectedPipe() {
        // Read the selected graph edge once so the map, service update, and log refer to one pipe.
        Pipe pipe = (Pipe) pipeSelector.getSelectedItem();
        // Explain an empty selector instead of attempting a database update with no pipe ID.
        if (pipe == null) {
            setModeStatus("SELECT A PIPE TO SIMULATE A BURST", new Color(145, 74, 30));
            appendLog("ERROR: No pipe is available for burst simulation.");
            return;
        }
        // Avoid rewriting database state when the selected pipe is already visibly failed.
        if (pipe.isBurst()) {
            setModeStatus("PIPE #" + pipe.getId() + " IS ALREADY BURST", new Color(164, 40, 50));
            return;
        }
        // Persist and apply the burst through the service's coordinated database/graph update.
        service.togglePipeBurst(pipe, true);
        // Clear any old bypass whose path may have included the newly failed edge.
        canvasPanel.setPipelineReroute(null);
        // Refresh combo rendering because Pipe.toString() includes its live operational status.
        pipeSelector.repaint();
        setModeStatus("ALERT  •  PIPE #" + pipe.getId() + " BURST", new Color(164, 40, 50));
        appendLog("ALERT: " + pipe + " • rerouting will avoid this edge.");
        // repaint() redraws the failed edge with its red dashed style and selection outline.
        canvasPanel.repaint();
    }

    /*
      Repairs the selected burst pipe, synchronizes its operational state, and refreshes the map.
     */
    private void handleRepairSelectedPipe() {
        // Use the same chosen edge as the burst action so repair cannot affect a different corridor.
        Pipe pipe = (Pipe) pipeSelector.getSelectedItem();
        // A missing selection is a safe no-op with a visible explanation for the operator.
        if (pipe == null) {
            setModeStatus("SELECT A PIPE TO REPAIR", new Color(145, 74, 30));
            appendLog("ERROR: No pipe is available for repair.");
            return;
        }
        // Avoid unnecessary writes and tell the operator that the chosen corridor is already open.
        if (!pipe.isBurst()) {
            setModeStatus("PIPE #" + pipe.getId() + " IS ALREADY OPERATIONAL", new Color(21, 112, 82));
            return;
        }
        // Restore the edge in both in-memory routing and persistent SQLite status.
        service.togglePipeBurst(pipe, false);
        // Remove a potentially stale bypass; the operator can calculate a fresh route on demand.
        canvasPanel.setPipelineReroute(null);
        // Refresh the selector text and map so repaired status appears immediately.
        pipeSelector.repaint();
        canvasPanel.repaint();
        setModeStatus("PIPE #" + pipe.getId() + " REPAIRED  •  NETWORK OPEN", new Color(21, 112, 82));
        appendLog("REPAIR CONFIRMED: " + pipe);
    }

    /*
     Calculates an open-pipe Dijkstra bypass and starts its blue pulse animation without a tanker.
     */
    private void handlePipelineReroute() {
        // Read the current selectors so the fixed network routes between the operator's chosen nodes.
        Node source = (Node) sourceSelector.getSelectedItem();
        Node destination = (Node) targetSelector.getSelectedItem();
        // Dijkstra ignores every burst pipe, and this service call does not allocate any tanker.
        DijkstraShortestPath.PathResult result = service.findPipelineReroute(source, destination);
        // Set the canvas route even when empty so an older valid bypass cannot remain misleadingly visible.
        canvasPanel.setPipelineReroute(result);
        if (result.getPath().isEmpty()) {
            setModeStatus("NO OPEN PIPELINE BYPASS AVAILABLE", new Color(164, 40, 50));
            appendLog("PIPELINE REROUTE FAILED: no open pipe path connects the selected endpoints.");
            return;
        }
        // Identify the non-tanker view and the route distance in the high-visibility status banner.
        setModeStatus(String.format("PIPELINE REROUTE ACTIVE  •  %.1f km  •  NO TANKER",
                result.getTotalDistanceKm()), new Color(15, 123, 167));
        appendLog("PIPELINE BYPASS: " + source.getName() + " → " + destination.getName()
                + "\n" + result);
    }

    /*
     Calculates a route from the selected source to target and launches the tanker animation.
     */
    private void handleDispatchTanker() {
        // Read dropdown values once so the route and status refer to the same selections.
        Node source = (Node) sourceSelector.getSelectedItem();
        Node destination = (Node) targetSelector.getSelectedItem();
        // Guard against an empty network or incomplete selectors before asking Dijkstra to route.
        if (source == null || destination == null) {
            setModeStatus("SELECT A SOURCE AND DESTINATION", new Color(145, 74, 30));
            appendLog("ERROR: A route source and emergency destination are required.");
            return;
        }
        // Use the shared service so the displayed route follows the same Dijkstra implementation.
        DijkstraShortestPath.PathResult result = service.findRoute(source, destination);
        // Do not start a timer when a burst pipe or disconnected graph blocks the selected route.
        if (result.getPath().isEmpty()) {
            setModeStatus("NO OPEN ROUTE AVAILABLE", new Color(164, 40, 50));
            appendLog("ERROR: No open route from " + source.getName() + " to " + destination.getName());
            return;
        }
        // Start the smooth canvas timer and keep the Dijkstra result highlighted in gold.
        canvasPanel.setHighlightedPath(result);
        boolean animationStarted = canvasPanel.startTankerAnimation(result);
        if (animationStarted) {
            // Display an active mode banner while the truck moves between the selected endpoints.
            setModeStatus("TANKER EN ROUTE  •  " + destination.getName(), new Color(18, 100, 190));
            // Record the selected endpoints, calculated distance, and estimated travel time.
            appendLog("TANKER DISPATCH: " + source.getName() + " → " + destination.getName()
                    + "\n" + result);
        } else {
            // A route without drawable map anchors cannot be animated, so explain the failure.
            setModeStatus("ROUTE CANNOT BE DRAWN ON MAP", new Color(145, 74, 30));
            appendLog("ERROR: The calculated route contains no visible source location.");
        }
    }

    /*
      Runs max-flow analysis and reports the computed capacity and bottleneck pipes.
     */
    private void handleMaxFlowAnalysis() {
        // Run Edmonds-Karp in the current supply/flood mode selected by the operator.
        EdmondsKarpMaxFlow.FlowResult result = service.analyzeNetworkFlow();
        // Show mode, throughput, and compact choke-point IDs prominently in the status banner.
        String chokePointIds = formatBottleneckIds(result.getBottleneckPipes());
        String flowStatus = service.isFloodMode()
                ? String.format("RAINY SEASON FLOOD EMERGENCY  •  %.0f L/h  •  CHOKES %s",
                result.getMaxFlow(), chokePointIds)
                : String.format("SUPPLY MAX FLOW  •  %.0f L/h  •  CHOKES %s",
                result.getMaxFlow(), chokePointIds);
        setModeStatus(flowStatus, service.isFloodMode()
                ? new Color(20, 86, 139) : new Color(20, 119, 80));
        appendLog(String.format("MAX FLOW RESULTS:\nNet Volume: %.0f L/h\nBottlenecks: %s",
                result.getMaxFlow(), result.getBottleneckPipes()));
        // Keep the map's flood banner synchronized when analysis is run during storm mode.
        if (service.isFloodMode()) {
            canvasPanel.setFloodMode(true, result.getMaxFlow(), result.getBottleneckPipes());
        }
    }

    /*
     Toggles storm styling, computes flood discharge, and starts or stops water-flow animation.
     */
    private void handleToggleFloodMode() {
        // Flip the shared mode first so the service builds the correct residual network.
        boolean enabled = !service.isFloodMode();
        service.setFloodMode(enabled);
        // Calculate actual flow after changing mode; the canvas uses this value as its metric.
        EdmondsKarpMaxFlow.FlowResult result = service.analyzeNetworkFlow();
        // Give the canvas the current mode and computed discharge so its tint and arrows agree.
        canvasPanel.setFloodMode(enabled, enabled ? result.getMaxFlow() : 0.0,
                enabled ? result.getBottleneckPipes() : List.of());
        if (enabled) {
            // Name emergency mode, computed discharge, and the algorithm's bottleneck pipe IDs.
            setModeStatus(String.format("RAINY SEASON FLOOD EMERGENCY MODE  •  %.0f L/h  •  CHOKES %s",
                    result.getMaxFlow(), formatBottleneckIds(result.getBottleneckPipes())),
                    new Color(20, 86, 139));
            // Log both the computed rate and the critical route-capacity information.
            appendLog(String.format("FLOOD MODE ENABLED: %.0f L/h discharge. Bottlenecks: %s",
                    result.getMaxFlow(), result.getBottleneckPipes()));
        } else {
            // Return to the neutral network banner and stop the canvas flood timer.
            setModeStatus("OPERATIONAL SUPPLY MODE  •  FLOOD OVERLAY OFF", new Color(35, 108, 83));
            appendLog("FLOOD MODE DISABLED; supply-network styling restored.");
        }
    }


    private String formatBottleneckIds(List<Pipe> bottlenecks) {
        // Handle a null or empty algorithm result without displaying misleading pipe identifiers.
        if (bottlenecks == null || bottlenecks.isEmpty()) {
            return "none identified";
        }
        // Limit the header text to three IDs while the operations log retains the full result.
        return bottlenecks.stream().limit(3).map(pipe -> "#" + pipe.getId())
                .reduce((first, second) -> first + ", " + second)
                .orElse("none identified");
    }


    private void handleNodePriorityClick(Node node) {
        // Increase the location's urgency multiplier through the service's queue-refresh operation.
        int affectedReports = service.elevateNodePriority(node, 2.0);
        // Rebuild table rows and cards from the newly ordered max-heap snapshot.
        refreshPriorityDisplay();
        if (affectedReports > 0) {
            // Report the precise complaint count whose calculated scores now use higher urgency.
            setModeStatus("PRIORITY BOOSTED  •  " + node.getName(), new Color(164, 40, 50));
            appendLog("EMERGENCY PRIORITY ELEVATED: " + node.getName() + " ("
                    + affectedReports + " complaint(s) reprioritized).");
        } else {
            // Explain that the node weight changed even if no complaint card exists there yet.
            setModeStatus("NODE URGENCY BOOSTED  •  " + node.getName(), new Color(145, 94, 24));
            appendLog("NODE URGENCY ELEVATED: " + node.getName()
                    + "; no existing complaint is filed at this location.");
        }
        // Repaint to keep selection rings and current route visible after the node interaction.
        canvasPanel.repaint();
    }

    /**
     * Rebuilds the complaint table and rich cards in descending calculated priority order.
     */
    private void refreshPriorityDisplay() {
        // Avoid startup-order failures if the panel has not created its table model yet.
        if (priorityTableModel == null || complaintCardsPanel == null) {
            return;
        }
        // Clear the last snapshot so stale scores cannot remain visible after a priority boost.
        priorityTableModel.setRowCount(0);
        complaintCardsPanel.removeAll();
        // Read a sorted immutable snapshot; PriorityQueue's iterator has no priority ordering.
        List<Report> reports = service.getPriorityQueue().getReportsInPriorityOrder();
        for (Report report : reports) {
            // Format each complaint's current dynamic score into a read-only JTable row.
            priorityTableModel.addRow(new Object[]{report.getId(),
                    report.getLocationNode() == null ? "Unknown" : report.getLocationNode().getName(),
                    report.getSeverity() + "/5", report.getDaysWithoutWater(),
                    String.format("%.1f", report.calculatePriorityScore())});
            // Add a matching card so severity, score, status, and elapsed days are visible together.
            complaintCardsPanel.add(createComplaintCard(report));
            // Keep a small gap between cards so severity borders remain visually distinct.
            complaintCardsPanel.add(Box.createVerticalStrut(8));
        }
        if (reports.isEmpty()) {
            // Display a friendly empty state instead of leaving a blank complaint desk.
            JLabel emptyLabel = new JLabel("No shortage complaints are currently queued.");
            emptyLabel.setBorder(BorderFactory.createEmptyBorder(16, 12, 16, 12));
            complaintCardsPanel.add(emptyLabel);
        }
        // Recalculate card scroll dimensions and repaint the table after rebuilding its model.
        complaintCardsPanel.revalidate();
        complaintCardsPanel.repaint();
    }


    private JPanel createComplaintCard(Report report) {
        // Critical reports are red; lower severity reports are yellow warning cards.
        boolean critical = report.getSeverity() >= 4;
        Color accent = critical ? new Color(190, 43, 55) : new Color(190, 139, 23);
        Color pale = critical ? new Color(255, 239, 240) : new Color(255, 249, 224);
        // Add an accent border and light fill so complaint severity is visible at a glance.
        JPanel card = new JPanel(new BorderLayout(8, 5));
        card.setBackground(pale);
        card.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(accent, 2, true),
                BorderFactory.createEmptyBorder(9, 10, 9, 10)));
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 116));
        // Build a bold location heading with a colored severity badge beside it.
        JPanel heading = new JPanel(new BorderLayout(8, 0));
        heading.setOpaque(false);
        String location = report.getLocationNode() == null
                ? "Unknown location" : report.getLocationNode().getName();
        JLabel locationLabel = new JLabel(location);
        locationLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        locationLabel.setForeground(new Color(35, 47, 59));
        JLabel severityBadge = new JLabel((critical ? "CRITICAL" : "WARNING")
                + "  •  " + report.getSeverity() + "/5");
        severityBadge.setOpaque(true);
        severityBadge.setBackground(accent);
        severityBadge.setForeground(Color.WHITE);
        severityBadge.setFont(new Font("SansSerif", Font.BOLD, 10));
        severityBadge.setBorder(BorderFactory.createEmptyBorder(4, 7, 4, 7));
        heading.add(locationLabel, BorderLayout.CENTER);
        heading.add(severityBadge, BorderLayout.EAST);
        // Show days without water, the dynamic score, and current report status in one line.
        JLabel metrics = new JLabel(String.format("Priority %.1f  |  %d day(s) without water  |  %s",
                report.calculatePriorityScore(), report.getDaysWithoutWater(), report.getStatus()));
        metrics.setFont(new Font("SansSerif", Font.BOLD, 11));
        metrics.setForeground(accent.darker());
        // Keep the complaint text readable and allow line wrapping for long descriptions.
        JLabel description = new JLabel("<html>" + escapeHtml(report.getDescription()) + "</html>");
        description.setFont(new Font("SansSerif", Font.PLAIN, 11));
        description.setForeground(new Color(55, 66, 75));
        JPanel cardText = new JPanel(new GridLayout(2, 1, 0, 3));
        cardText.setOpaque(false);
        cardText.add(metrics);
        cardText.add(description);
        // Stack the status details below the location and severity heading.
        card.add(heading, BorderLayout.NORTH);
        card.add(cardText, BorderLayout.CENTER);
        return card;
    }


    private String escapeHtml(String text) {
        // Replace angle brackets and ampersands so report text cannot be interpreted as markup.
        return text == null ? "" : text.replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;");
    }


    private void updateSelectedMapNodes() {
        // Selectors may not exist during early frame construction, so guard the first callback.
        if (canvasPanel == null || sourceSelector == null || targetSelector == null) {
            return;
        }
        // Pass both selected graph nodes to the canvas for gold endpoint rings.
        canvasPanel.setSelectedNodes((Node) sourceSelector.getSelectedItem(),
                (Node) targetSelector.getSelectedItem());
    }

    private Node findNodeByType(Node.NodeType type) {
        // Search the current graph rather than hard-coding object identities in the UI.
        for (Node node : service.getNetworkGraph().getAllNodes()) {
            if (node.getType() == type) {
                return node;
            }
        }
        return null;
    }


    private Node findNodeByName(String name) {
        // Keep name lookup in one helper so optional demonstration locations fail gracefully.
        for (Node node : service.getNetworkGraph().getAllNodes()) {
            if (node.getName().equals(name)) {
                return node;
            }
        }
        return null;
    }


    private void setModeStatus(String message, Color color) {
        // Avoid errors if an action fires before the header has finished initialization.
        if (modeStatusLabel == null) {
            return;
        }
        // Update both label content and fill so status is communicated by text and color.
        modeStatusLabel.setText(message);
        modeStatusLabel.setBackground(color);
        modeStatusLabel.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(color.brighter(), 2, true),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));
    }


    private void appendLog(String text) {
        // The operations tab can be created before the first action, so ignore early log requests.
        if (logTextArea == null) {
            return;
        }
        // Separate each event visually and preserve multi-line route/flow details.
        logTextArea.append(text + "\n----------------------------------------\n");
        // Move the caret to the end so operators immediately see the newest notification.
        logTextArea.setCaretPosition(logTextArea.getDocument().getLength());
    }
}