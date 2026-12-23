package com.smartwater.ui;

import com.smartwater.algorithms.DijkstraShortestPath;
import com.smartwater.model.Node;
import com.smartwater.model.Pipe;
import com.smartwater.service.WaterNetworkService;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.QuadCurve2D;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Custom map canvas that paints an Accra-area schematic, network pipes, location
 * badges, complaint-selection interactions, and timer-driven vehicle/flood animation.
 */
public class GraphCanvasPanel extends JPanel {
    // Keep the domain service available so each paint uses the latest network state.
    private final WaterNetworkService service;
    // Cache map-space coordinates so painting, hit-testing, and route animation share geographic anchors.
    private final Map<Node, Point> nodeScreenCoordinates;
    // Keep view scale and translation separate from map coordinates so routes and vehicles share one transform.
    private double viewScale;
    private double panX;
    private double panY;
    // Remember the last drag point so each mouse movement pans by only its incremental delta.
    private Point lastPanPoint;
    // Save the Dijkstra result so the route remains highlighted after its truck arrives.
    private DijkstraShortestPath.PathResult activeHighlightedPath;
    // Keep pipeline bypasses separate from tanker routes so their visual meanings never overlap.
    private DijkstraShortestPath.PathResult activePipelineReroute;
    // Store which dropdown-selected pipe should receive a visible outline on the map.
    private Pipe selectedPipe;
    // Advance blue bypass pulses independently of tanker and flood animations.
    private final Timer rerouteTimer;
    // Wrap the reroute pulse position between zero and one on each Swing timer tick.
    private double reroutePhase;
    // Track the interpolated tanker point between two map nodes for smooth movement.
    private Point2D.Double tankerPosition;
    // Track which route edge and fractional position the current animation is traversing.
    private int animationSegment;
    private double animationProgress;
    // Advance the truck on the Swing Event Dispatch Thread, then ask Swing to repaint it.
    private final Timer tankerTimer;
    // Advance flood particles independently so storm-mode flow remains visibly animated.
    private final Timer floodTimer;
    // The animation phase moves between zero and one and is reused for every drainage arrow.
    private double floodPhase;
    // Store the latest Edmonds-Karp discharge for the animated flow annotation.
    private double floodDischargeLitersPerHour;
    // Keep the algorithm's bottleneck edges so the flood banner can identify choke points.
    private List<Pipe> floodBottlenecks;
    // Retain the current storm state to coordinate overlays and the flow timer.
    private boolean floodMode;
    // Remember dropdown selections so map badges show the chosen endpoints.
    private Node selectedSource;
    private Node selectedTarget;
    // Send clicked map nodes to MainFrame, which owns urgency and table updates.
    private Consumer<Node> nodeClickListener;
    // Notify MainFrame when the tanker animation reaches its final route node.
    private Consumer<DijkstraShortestPath.PathResult> arrivalListener;

    /**
     * Creates the map canvas, initializes its animation timers, and installs mouse
     * listeners for node clicks, cursor-centered zooming, and zoomed-map panning.
     *
     * @param service live application service that owns the graph and complaint data
     */
    public GraphCanvasPanel(WaterNetworkService service) {
        // Keep the shared service reference rather than copying graph state into the UI.
        this.service = service;
        // Start with no map-space positions; paintComponent fills this cache before rendering.
        this.nodeScreenCoordinates = new HashMap<>();
        // Begin at the natural map size with no offset; the wheel handler clamps later changes.
        this.viewScale = 1.0;
        this.panX = 0.0;
        this.panY = 0.0;
        this.lastPanPoint = null;
        // No route or moving vehicle is active until an operator dispatches one.
        this.activeHighlightedPath = null;
        // Start with no flow result until the operator enables a flood analysis.
        this.floodBottlenecks = List.of();
        this.tankerPosition = null;
        this.animationSegment = 0;
        this.animationProgress = 0.0;
        // Begin with no bypass route selected and no dropdown edge highlighted.
        this.activePipelineReroute = null;
        this.selectedPipe = null;
        this.reroutePhase = 0.0;
        // Start the EDT timer only after a route is supplied; each tick advances one small step.
        this.tankerTimer = new Timer(35, event -> advanceTankerAnimation());
        // Move blue pipeline pulses on the EDT and repaint without blocking other Swing input.
        this.rerouteTimer = new Timer(40, event -> advancePipelineReroute());
        // Start the separate flood timer only while rainy-season mode is enabled.
        this.floodTimer = new Timer(80, event -> {
            // Wrap the visual phase after each full cycle so arrow interpolation stays bounded.
            floodPhase = (floodPhase + 0.045) % 1.0;
            // repaint() queues a later call to paintComponent instead of drawing in the timer.
            repaint();
        });
        // Use a muted land color as a fallback if the component is painted before map styling.
        setBackground(new Color(232, 238, 224));
        // Explain the three map gestures so presentation operators can discover them without a legend.
        setToolTipText("Scroll to zoom (0.5x–3.0x); drag to pan when zoomed; click a node to raise priority");
        // Translate mouse coordinates into the nearest node and notify the owner when hit.
        addMouseListener(new MouseAdapter() {
            /**
             * Finds a nearby rendered node after refreshing coordinates for the current size.
             * The callback keeps business state changes in MainFrame/service, not in painting.
             */
            @Override
            public void mouseClicked(MouseEvent event) {
                // Recompute positions in case a resize occurred since the last paint pass.
                calculateNodePositions();
                // Search in screen coordinates because the pointer itself is not zoom-transformed.
                for (Map.Entry<Node, Point> entry : nodeScreenCoordinates.entrySet()) {
                    // Apply the same affine view matrix used by painting to locate the visible badge.
                    Point2D screenPoint = createMapTransform().transform(entry.getValue(), null);
                    // Keep the 30-pixel hit circle constant on screen even when map graphics are scaled.
                    if (screenPoint.distance(event.getPoint()) <= 30.0) {
                        // Call the registered owner only when the UI has a listener to receive it.
                        if (nodeClickListener != null) {
                            nodeClickListener.accept(entry.getKey());
                        }
                        // Stop at the first matching node so one click changes only one location.
                        return;
                    }
                }
            }

            /**
             * Starts a map drag only when zoomed in, leaving normal node clicks unaffected at 1x.
             */
            @Override
            public void mousePressed(MouseEvent event) {
                // A left-button drag is the conventional gesture for moving a zoomed map.
                if (event.getButton() == MouseEvent.BUTTON1 && viewScale > 1.0) {
                    // Save the current pointer so the motion listener can compute translation deltas.
                    lastPanPoint = event.getPoint();
                    // Signal that the canvas is currently in a grab-and-pan interaction.
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
            }

            /**
             * Ends the current drag and restores the normal pointer cursor.
             */
            @Override
            public void mouseReleased(MouseEvent event) {
                // Clearing this marker prevents later mouse motion from moving the map unexpectedly.
                lastPanPoint = null;
                // Return to the default cursor after the user releases the map.
                setCursor(Cursor.getDefaultCursor());
            }
        });
        // Register continuous drag handling separately from click handling for clear Swing event roles.
        addMouseMotionListener(new MouseMotionAdapter() {
            /**
             * Adds the pointer's movement delta to the view translation and repaints the map.
             */
            @Override
            public void mouseDragged(MouseEvent event) {
                // Pan only after a zoomed-in left press has initialized the previous pointer position.
                if (lastPanPoint != null && viewScale > 1.0) {
                    // Shift the map by the exact screen-space delta since the previous drag event.
                    panX += event.getX() - lastPanPoint.x;
                    panY += event.getY() - lastPanPoint.y;
                    // Record the new pointer position so the next event applies only its own delta.
                    lastPanPoint = event.getPoint();
                    // repaint() queues a paint pass with the updated affine translation.
                    repaint();
                }
            }
        });
        // Attach wheel zoom so scaling is centered on the location currently under the pointer.
        addMouseWheelListener(event -> {
            // Convert wheel notches into a smooth exponential multiplier for trackpads and wheel mice.
            double requestedScale = viewScale * Math.pow(1.12, -event.getPreciseWheelRotation());
            // Keep the map within the evaluator-requested minimum and maximum magnification.
            double newScale = Math.max(0.5, Math.min(3.0, requestedScale));
            // Preserve the geographic point under the cursor by adjusting translation before scaling.
            double scaleRatio = newScale / viewScale;
            panX = event.getX() - (event.getX() - panX) * scaleRatio;
            panY = event.getY() - (event.getY() - panY) * scaleRatio;
            // Store the clamped zoom level for the next input event and for the paint transform.
            viewScale = newScale;
            // Allow dragging at any zoom above the native 1x view, including small wheel increments.
            if (viewScale <= 1.0) {
                lastPanPoint = null;
                setCursor(Cursor.getDefaultCursor());
                // Recenter at the native scale and keep smaller maps centered in the available canvas.
                panX = getWidth() * (1.0 - viewScale) / 2.0;
                panY = getHeight() * (1.0 - viewScale) / 2.0;
            }
            // repaint() applies the new scaling matrix without directly drawing inside the listener.
            repaint();
        });
    }

    /**
     * Registers the callback that handles a user clicking a location on the map.
     *
     * @param listener owner callback that receives the clicked node
     */
    public void setNodeClickListener(Consumer<Node> listener) {
        // Store the owner callback so mouse interaction can update application state.
        this.nodeClickListener = listener;
    }

    /**
     * Registers a callback for the arrival event at the end of the tanker animation.
     *
     * @param listener callback that receives the complete route and its distance/time metrics
     */
    public void setArrivalListener(Consumer<DijkstraShortestPath.PathResult> listener) {
        // Keep the UI notification callback separate from map rendering logic.
        this.arrivalListener = listener;
    }

    /**
     * Updates the selected source and target badges and schedules a canvas repaint.
     *
     * @param source currently selected route origin
     * @param target currently selected emergency destination
     */
    public void setSelectedNodes(Node source, Node target) {
        // Save both references so paintComponent can emphasize the active endpoints.
        this.selectedSource = source;
        this.selectedTarget = target;
        // Request a Swing repaint; actual painting happens later on the EDT.
        repaint();
    }

    /**
     * Stores a Dijkstra route for the gold route overlay and schedules a repaint.
     *
     * @param pathResult route returned by the shortest-path service
     */
    public void setHighlightedPath(DijkstraShortestPath.PathResult pathResult) {
        // Replace the previous route with the newest operator-selected path.
        this.activeHighlightedPath = pathResult;
        // Stop and remove the pipeline-only overlay so tanker dispatch has one unambiguous route style.
        rerouteTimer.stop();
        activePipelineReroute = null;
        // repaint() lets Swing coalesce paint requests and redraw the overlay safely.
        repaint();
    }

    /**
     * Shows an open-pipe bypass as animated blue pulses, without creating or moving a tanker.
     *
     * @param pathResult shortest route through currently operational pipes
     */
    public void setPipelineReroute(DijkstraShortestPath.PathResult pathResult) {
        // Stop any tanker so the dedicated pipeline view contains no mobile vehicle marker.
        tankerTimer.stop();
        tankerPosition = null;
        // Clear the gold dispatch overlay so blue remains the only active supply-route encoding.
        activeHighlightedPath = null;
        // Retain the bypass result; an empty path is kept for the status layer to explain failure.
        activePipelineReroute = pathResult;
        reroutePhase = 0.0;
        // Run recurring pulse updates only when at least one real pipe segment is drawable.
        if (pathResult != null && pathResult.getPath().size() > 1) {
            rerouteTimer.start();
        } else {
            rerouteTimer.stop();
        }
        // Request a new paint so the path and its availability state appear immediately.
        repaint();
    }

    /**
     * Highlights the operator-selected directed pipe and refreshes the map overlay.
     *
     * @param pipe edge currently chosen in the pipe selector, or null to clear selection
     */
    public void setSelectedPipe(Pipe pipe) {
        // Store the exact graph edge so opposite-direction pipes can be selected independently.
        this.selectedPipe = pipe;
        // repaint() schedules drawing of the selected edge's high-contrast outline.
        repaint();
    }

    /**
     * Advances the animated bypass phase on the Swing Event Dispatch Thread.
     * Each repaint draws the pulse at newly interpolated positions along the same route.
     */
    private void advancePipelineReroute() {
        // Wrap progress to zero after one cycle so pulse coordinates stay between route endpoints.
        reroutePhase = (reroutePhase + 0.035) % 1.0;
        // repaint() queues painting on Swing's normal rendering cycle instead of drawing in the timer.
        repaint();
    }

    /**
     * Starts or stops storm styling and particle animation using the latest max-flow result.
     *
     * @param enabled true while rainy-season flood mode is active
     * @param dischargeLitersPerHour Edmonds-Karp discharge rate shown in the map banner
     * @param bottlenecks saturated physical edges reported by Edmonds-Karp
     */
    public void setFloodMode(boolean enabled, double dischargeLitersPerHour, List<Pipe> bottlenecks) {
        // Retain the requested mode so map background and water arrows use matching styling.
        this.floodMode = enabled;
        // Keep the actual algorithm result rather than inventing a decorative flow value.
        this.floodDischargeLitersPerHour = Math.max(0.0, dischargeLitersPerHour);
        // Take an immutable snapshot so later graph changes cannot alter the displayed analysis.
        this.floodBottlenecks = bottlenecks == null ? List.of() : List.copyOf(bottlenecks);
        // Start recurring EDT updates only in flood mode to avoid unnecessary idle repainting.
        if (enabled && !floodTimer.isRunning()) {
            floodTimer.start();
        } else if (!enabled && floodTimer.isRunning()) {
            // Stop the timer immediately when storm mode is disabled.
            floodTimer.stop();
        }
        // Repaint now so the tint and metric update without waiting for a timer tick.
        repaint();
    }

    /**
     * Starts a smooth, step-by-step truck animation along a previously calculated route.
     * Timer ticks run on Swing's Event Dispatch Thread, and interpolation calculates each
     * temporary screen coordinate between adjacent geographic node badges.
     *
     * @param pathResult selected Dijkstra route for the simulated tanker
     * @return true when a non-empty path can be animated
     */
    public boolean startTankerAnimation(DijkstraShortestPath.PathResult pathResult) {
        // Reject missing paths instead of leaving an invisible timer running.
        if (pathResult == null || pathResult.getPath().isEmpty()) {
            return false;
        }
        // Keep the route visible for the full trip, including after the timer stops.
        this.activeHighlightedPath = pathResult;
        // Update coordinates first so the truck starts at the route's actual first node.
        calculateNodePositions();
        // Reset progress so repeated dispatches always begin at the selected source.
        this.animationSegment = 0;
        this.animationProgress = 0.0;
        // Look up the route origin to place the truck before the first timer event fires.
        Point start = nodeScreenCoordinates.get(pathResult.getPath().get(0));
        // A route may reference a node that is not represented on this canvas, so fail cleanly.
        if (start == null) {
            return false;
        }
        // Store a floating-point point so each timer tick can move by fractions of a pixel.
        this.tankerPosition = new Point2D.Double(start.x, start.y);
        // Stop an older route before starting this new trip.
        tankerTimer.stop();
        // repaint() schedules drawing of the initial truck position and gold path.
        repaint();
        // Defer a one-node arrival until the current button handler has shown its dispatched status.
        if (pathResult.getPath().size() == 1) {
            SwingUtilities.invokeLater(this::finishTankerAnimation);
        } else {
            // Timer repeats at a short fixed interval to create motion without blocking the EDT.
            tankerTimer.start();
        }
        // Let MainFrame report whether the truck animation was accepted.
        return true;
    }

    /**
     * Advances the tanker toward the next route node and completes the trip at the end.
     * The progress fraction is interpolated between the two nodes on every Swing timer tick.
     */
    private void advanceTankerAnimation() {
        // Recalculate after resizing so the truck continues to follow the resized map.
        calculateNodePositions();
        // Read the path once so every subsequent operation uses the same dispatched route.
        List<Node> path = activeHighlightedPath == null ? null : activeHighlightedPath.getPath();
        // Stop safely if the active path was cleared or the final segment has been reached.
        if (path == null || path.size() < 2 || animationSegment >= path.size() - 1) {
            finishTankerAnimation();
            return;
        }
        // Resolve current and next node coordinates for linear on-screen interpolation.
        Point from = nodeScreenCoordinates.get(path.get(animationSegment));
        Point to = nodeScreenCoordinates.get(path.get(animationSegment + 1));
        // Skip a malformed segment rather than leaving the timer spinning indefinitely.
        if (from == null || to == null) {
            finishTankerAnimation();
            return;
        }
        // Advance a small fixed fraction; multiple ticks visibly glide across each segment.
        animationProgress = Math.min(1.0, animationProgress + 0.075);
        // Interpolate x and y independently to find a point between the two nodes.
        double x = from.x + (to.x - from.x) * animationProgress;
        double y = from.y + (to.y - from.y) * animationProgress;
        // Save fractional coordinates so the truck does not jump only between node centers.
        tankerPosition = new Point2D.Double(x, y);
        // When an edge is complete, the following tick begins on the next path edge.
        if (animationProgress >= 1.0) {
            animationSegment++;
            animationProgress = 0.0;
            // If that was the final edge, leave the vehicle at the destination and notify the UI.
            if (animationSegment >= path.size() - 1) {
                Point destination = nodeScreenCoordinates.get(path.get(path.size() - 1));
                if (destination != null) {
                    tankerPosition = new Point2D.Double(destination.x, destination.y);
                }
                finishTankerAnimation();
                return;
            }
        }
        // Schedule a repaint so Swing redraws the truck at its newly interpolated coordinate.
        repaint();
    }

    /**
     * Stops the tanker timer and delivers a single arrival notification to the owning frame.
     */
    private void finishTankerAnimation() {
        // Stop future timer events before emitting the completion callback.
        tankerTimer.stop();
        // Deliver the complete route so the frame can report destination, distance, and travel time.
        if (arrivalListener != null && activeHighlightedPath != null) {
            arrivalListener.accept(activeHighlightedPath);
        }
        // Draw the truck at its last position and keep the route overlay visible.
        repaint();
    }

    /**
     * Recalculates node coordinates from panel dimensions and each node's geographic coordinates.
     */
    private void calculateNodePositions() {
        // Discard old coordinates so removed nodes and resized dimensions cannot remain stale.
        nodeScreenCoordinates.clear();
        // Read current dimensions so the schematic scales with the resizable split pane.
        int width = getWidth();
        int height = getHeight();
        // Visit every real graph node and map its normalized anchor to pixel coordinates.
        for (Node node : service.getNetworkGraph().getAllNodes()) {
            // Virtual max-flow nodes exist only in calculations and must never appear on the map.
            if (node.getType() == Node.NodeType.SUPER_SOURCE || node.getType() == Node.NodeType.SUPER_SINK) {
                continue;
            }
            // Apply padding through the percentage functions so labels do not touch the frame.
            int x = (int) (width * getXPercentage(node));
            int y = (int) (height * getYPercentage(node));
            // Cache one point per node for pipes, badges, click hit-tests, and animations.
            nodeScreenCoordinates.put(node, new Point(x, y));
        }
    }

    /**
     * Builds the affine matrix used by every map layer and node hit-test.
     * The matrix first scales geographic map coordinates, then translates them into
     * the viewport; this keeps roads, badges, paths, and the animated tanker aligned.
     *
     * @return a fresh map-to-screen transform based on the current zoom and pan values
     */
    private AffineTransform createMapTransform() {
        // Start from identity so each paint receives an independent transform object.
        AffineTransform transform = new AffineTransform();
        // Apply translation before scaling in the matrix so pan remains measured in screen pixels.
        transform.translate(panX, panY);
        // Scale all map-space coordinates uniformly to preserve geographic proportions.
        transform.scale(viewScale, viewScale);
        // Return the matrix without exposing mutable shared transform state.
        return transform;
    }

    /**
     * Converts a desired on-screen glyph size into map-space size for the active transform.
     * Geographic points spread farther apart as viewScale grows, while this inverse adjustment
     * makes badges and labels gradually smaller instead of letting them cover nearby pipe routes.
     *
     * @param baseSize requested size at the native 1x view
     * @param minimumScreenSize smallest readable size in actual component pixels
     * @return drawing size that becomes a semantic, zoom-aware screen size after transformation
     */
    private int getSemanticMapSize(int baseSize, int minimumScreenSize) {
        // Keep glyphs at their native screen size while zoomed out, then shrink them by sqrt(zoom).
        double targetScreenSize = viewScale > 1.0
                ? Math.max(minimumScreenSize, baseSize / Math.sqrt(viewScale)) : baseSize;
        // Divide out the Graphics2D scale because drawing dimensions are still in map coordinates.
        return Math.max(1, (int) Math.round(targetScreenSize / viewScale));
    }

    /**
     * Provides the map-space font size whose transformed screen size follows semantic zoom.
     *
     * @param baseSize desired font size at native zoom
     * @param minimumScreenSize lower readability limit in component pixels
     * @return font size to use while the map transform is active
     */
    private int getSemanticMapFontSize(int baseSize, int minimumScreenSize) {
        // Apply the same target-size rule as badges so map labels do not dominate dense junctions.
        double targetScreenSize = viewScale > 1.0
                ? Math.max(minimumScreenSize, baseSize / Math.sqrt(viewScale)) : baseSize;
        // Convert screen pixels back to local map units before constructing the AWT Font.
        return Math.max(1, (int) Math.round(targetScreenSize / viewScale));
    }

    /**
     * Keeps route strokes crisp by reducing their local width as map distance expands on screen.
     *
     * @param baseWidth line width desired at native zoom
     * @return line width in map coordinates for the current transform
     */
    private float getSemanticMapStrokeWidth(float baseWidth) {
        // Thin strokes gently at close zoom and never let them fall below one screen pixel.
        double targetScreenWidth = viewScale > 1.0
                ? Math.max(1.0, baseWidth / Math.sqrt(viewScale)) : baseWidth;
        // Compensate for Graphics2D's map scaling so the requested width is measured on screen.
        return (float) (targetScreenWidth / viewScale);
    }

    /**
     * Projects node longitude into a normalized horizontal position across the Accra map bounds.
     *
     * @param node map location whose horizontal anchor is requested
     * @return horizontal fraction between the left and right map margins
     */
    private double getXPercentage(Node node) {
        // Project longitude across the Greater Accra map bounds so new nodes need no hard-coded anchor.
        double normalizedLongitude = (node.getLongitude() + 0.40) / 0.52;
        // Keep badges inside a small horizontal margin while preserving their geographic ordering.
        return 0.07 + normalizedLongitude * 0.86;
    }

    /**
     * Projects node latitude into a normalized vertical position, with north at the top of the map.
     *
     * @param node map location whose vertical anchor is requested
     * @return vertical fraction between the top and bottom map margins
     */
    private double getYPercentage(Node node) {
        // Latitude increases northward, so reverse its normalized value for screen coordinates.
        double normalizedLatitude = (6.10 - node.getLatitude()) / 0.62;
        // Reserve room for the title and coastline while keeping inland locations north of the basin.
        return 0.13 + normalizedLatitude * 0.74;
    }

    /**
     * Paints a stylized Greater Accra map with terrain grid, arterial roads, districts,
     * coastline, and the storm overlay; repaint() invokes this during Swing's paint pass.
     *
     * @param g2d graphics context prepared by paintComponent for antialiased drawing
     */
    private void drawMapBackground(Graphics2D g2d) {
        // Fill the complete panel with muted land color before drawing map details on top.
        g2d.setColor(new Color(232, 238, 219));
        g2d.fillRect(0, 0, getWidth(), getHeight());
        // Draw subtle terrain-grid lines to suggest a geographic map scale and elevation mesh.
        g2d.setColor(new Color(177, 193, 169, 105));
        g2d.setStroke(new BasicStroke(1.0f));
        for (int x = 30; x < getWidth(); x += 55) {
            g2d.drawLine(x, 0, x, getHeight());
        }
        for (int y = 28; y < getHeight(); y += 55) {
            g2d.drawLine(0, y, getWidth(), y);
        }
        // Add softly curved contour lines so the land does not look like a blank grid.
        g2d.setColor(new Color(166, 184, 157, 90));
        g2d.setStroke(new BasicStroke(1.2f));
        for (int row = 0; row < 4; row++) {
            int y = (int) (getHeight() * (0.18 + row * 0.13));
            g2d.draw(new QuadCurve2D.Double(0, y, getWidth() * 0.48, y - 22,
                    getWidth(), y + 8));
        }
        // Draw pale arterial roads as background geography beneath the operational pipe overlay.
        g2d.setColor(new Color(249, 246, 230, 230));
        g2d.setStroke(new BasicStroke(7.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2d.draw(new QuadCurve2D.Double(getWidth() * 0.12, getHeight() * 0.64,
                getWidth() * 0.45, getHeight() * 0.47, getWidth() * 0.87, getHeight() * 0.36));
        g2d.draw(new QuadCurve2D.Double(getWidth() * 0.22, getHeight() * 0.25,
                getWidth() * 0.50, getHeight() * 0.55, getWidth() * 0.76, getHeight() * 0.69));
        g2d.setColor(new Color(205, 190, 150, 210));
        g2d.setStroke(new BasicStroke(1.5f));
        g2d.draw(new QuadCurve2D.Double(getWidth() * 0.12, getHeight() * 0.64,
                getWidth() * 0.45, getHeight() * 0.47, getWidth() * 0.87, getHeight() * 0.36));
        g2d.draw(new QuadCurve2D.Double(getWidth() * 0.22, getHeight() * 0.25,
                getWidth() * 0.50, getHeight() * 0.55, getWidth() * 0.76, getHeight() * 0.69));
        // Fill the southern coastline with a polygon so the Gulf reads as a distinct water region.
        int coastY = (int) (getHeight() * 0.81);
        Polygon gulf = new Polygon();
        gulf.addPoint(0, coastY + 8);
        gulf.addPoint(getWidth() / 3, coastY - 8);
        gulf.addPoint(getWidth() * 2 / 3, coastY + 4);
        gulf.addPoint(getWidth(), coastY - 12);
        gulf.addPoint(getWidth(), getHeight());
        gulf.addPoint(0, getHeight());
        g2d.setColor(new Color(79, 160, 191));
        g2d.fillPolygon(gulf);
        // Draw repeated soft wave strokes to distinguish the sea from drainage infrastructure.
        g2d.setColor(new Color(174, 222, 232, 190));
        for (int x = -20; x < getWidth(); x += 90) {
            g2d.draw(new QuadCurve2D.Double(x, coastY + 32, x + 40, coastY + 20,
                    x + 90, coastY + 33));
        }
        // Highlight the irregular coastline so the basin's endpoint has clear geographic context.
        g2d.setColor(new Color(220, 195, 139));
        g2d.setStroke(new BasicStroke(3.0f));
        g2d.draw(new QuadCurve2D.Double(0, coastY + 8, getWidth() * 0.52, coastY - 8,
                getWidth(), coastY - 12));
        // Label districts and landmarks to orient viewers around the Accra/Achimota schematic.
        g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(13, 9)));
        g2d.setColor(new Color(65, 81, 69));
        g2d.drawString("GREATER ACCRA  •  NORTH ↑", 18, 25);
        g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(10, 8)));
        g2d.setColor(new Color(91, 105, 83));
        g2d.drawString("WEIJA", (int) (getWidth() * 0.08), (int) (getHeight() * 0.66));
        g2d.drawString("LAPAZ", (int) (getWidth() * 0.28), (int) (getHeight() * 0.55));
        g2d.drawString("TESANO", (int) (getWidth() * 0.38), (int) (getHeight() * 0.43));
        g2d.drawString("ACHIMOTA FOREST RESERVE", (int) (getWidth() * 0.55), (int) (getHeight() * 0.24));
        g2d.drawString("RIDGE", (int) (getWidth() * 0.51), (int) (getHeight() * 0.72));
        g2d.drawString("MADINA", (int) (getWidth() * 0.72), (int) (getHeight() * 0.49));
        g2d.setColor(new Color(255, 255, 255, 235));
        g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(14, 10)));
        g2d.drawString("GULF OF GUINEA", (int) (getWidth() * 0.58), (int) (getHeight() * 0.92));
        // Darken the geography only in rainy-season mode, keeping foreground routes legible.
        if (floodMode) {
            g2d.setColor(new Color(12, 31, 57, 118));
            g2d.fillRect(0, 0, getWidth(), getHeight());
            g2d.setColor(new Color(95, 155, 201, 80));
            g2d.fillRect(0, coastY - 8, getWidth(), getHeight() - coastY + 8);
            g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(12, 9)));
            g2d.setColor(new Color(226, 242, 255));
            g2d.drawString("STORM / FLOOD OVERLAY", 18, 46);
        }
    }

    /**
     * Overrides Swing's standard paint pass to draw the complete map in layered order
     * under the same affine zoom/pan transform used to interpret pointer hit locations.
     * Swing calls this after repaint(); the copied graphics context prevents style changes
     * here from leaking into other components that share the original Graphics object.
     *
     * @param graphics Swing-provided graphics context for this panel
     */
    @Override
    protected void paintComponent(Graphics graphics) {
        // Clear the previous frame before painting the custom map layers.
        super.paintComponent(graphics);
        // Use a child context so strokes and colors remain local to this panel's painting.
        Graphics2D g2d = (Graphics2D) graphics.create();
        // Enable antialiasing so diagonal pipes, badges, and arrow heads look smooth.
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        // Recompute anchors on each paint so map resizing updates all visual layers together.
        calculateNodePositions();
        // Apply the shared affine zoom/pan matrix before drawing all map-space layers.
        // Graphics2D transforms are concatenated, so each map coordinate is scaled and then panned.
        g2d.transform(createMapTransform());
        // Draw background first, then network, then overlays and foreground location badges.
        drawMapBackground(g2d);
        drawPipes(g2d);
        if (activeHighlightedPath != null) {
            drawDijkstraOverlay(g2d);
        }
        if (floodMode) {
            drawFloodFlow(g2d);
        }
        // Draw the blue open-pipe bypass above ordinary pipes and flood lines, without a tanker.
        if (activePipelineReroute != null) {
            drawPipelineReroute(g2d);
        }
        drawNodes(g2d);
        drawTanker(g2d);
        // Release the cloned graphics resources after this frame has been rendered.
        g2d.dispose();
    }

    /**
     * Draws every pipe with a burst/operational style and dual distance/capacity annotations.
     *
     * @param g2d graphics context used by the current paint pass
     */
    private void drawPipes(Graphics2D g2d) {
        // Remember already labeled physical corridors so opposite-direction pipe objects do not overlap text.
        Set<String> labeledCorridors = new HashSet<>();
        // Walk the adjacency list because each graph key owns its outgoing directed pipes.
        for (Map.Entry<Node, List<Pipe>> entry : service.getNetworkGraph().getAdjacencyList().entrySet()) {
            // Resolve the first endpoint; virtual nodes and missing anchors are not displayed.
            Point from = nodeScreenCoordinates.get(entry.getKey());
            if (from == null) {
                continue;
            }
            // Draw each directed edge from its source node to its destination node.
            for (Pipe pipe : entry.getValue()) {
                Point to = nodeScreenCoordinates.get(pipe.getToNode());
                if (to == null) {
                    continue;
                }
                // Broken pipes use a red dashed stroke; healthy pipes use solid teal lines.
                if (pipe.isBurst()) {
                    g2d.setColor(new Color(205, 54, 65));
                    g2d.setStroke(new BasicStroke(getSemanticMapStrokeWidth(3.5f), BasicStroke.CAP_ROUND,
                            BasicStroke.JOIN_ROUND, 10.0f, new float[]{8.0f, 6.0f}, 0.0f));
                } else {
                    g2d.setColor(new Color(39, 130, 113, 220));
                    g2d.setStroke(new BasicStroke(getSemanticMapStrokeWidth(2.7f),
                            BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                }
                // Paint the physical link between the two location anchors.
                g2d.drawLine(from.x, from.y, to.x, to.y);
                // Outline the exact directed dropdown selection so the operator sees which pipe will change.
                if (pipe == selectedPipe) {
                    g2d.setColor(new Color(255, 170, 35, 235));
                    g2d.setStroke(new BasicStroke(getSemanticMapStrokeWidth(6.0f),
                            BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2d.drawLine(from.x, from.y, to.x, to.y);
                }
                // Add one dual-weight label per two-way corridor to avoid duplicate overlapping text.
                int midX = (from.x + to.x) / 2;
                int midY = (from.y + to.y) / 2;
                String corridorKey = Math.min(pipe.getFromNode().getId(), pipe.getToNode().getId())
                        + ":" + Math.max(pipe.getFromNode().getId(), pipe.getToNode().getId());
                if (labeledCorridors.add(corridorKey)) {
                    // Convert Liters/Hour into kL/h so both independent edge weights fit the map.
                    g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(10, 8)));
                    String label = String.format("%.1f km  •  %.0f kL/h", pipe.getLengthKm(),
                            pipe.getCapacityLitersPerHour() / 1000.0);
                    FontMetrics metrics = g2d.getFontMetrics();
                    int horizontalPadding = getSemanticMapSize(8, 5);
                    int labelHeight = getSemanticMapSize(17, 12);
                    g2d.setColor(new Color(255, 255, 255, 230));
                    g2d.fillRoundRect(midX - metrics.stringWidth(label) / 2 - horizontalPadding,
                            midY - labelHeight + 4, metrics.stringWidth(label) + horizontalPadding * 2,
                            labelHeight, 7, 7);
                    g2d.setColor(new Color(37, 54, 62));
                    g2d.drawString(label, midX - metrics.stringWidth(label) / 2, midY - 1);
                }
            }
        }
    }

    /**
     * Draws the selected Dijkstra path as a wide gold route over the normal pipe lines.
     *
     * @param g2d graphics context used by the current paint pass
     */
    private void drawDijkstraOverlay(Graphics2D g2d) {
        // Read the ordered node list that Dijkstra produced for this dispatch.
        List<Node> path = activeHighlightedPath.getPath();
        // Use a wide translucent gold stroke so the active route is visible above pipe lines.
        g2d.setColor(new Color(255, 193, 7, 220));
        g2d.setStroke(new BasicStroke(getSemanticMapStrokeWidth(7.0f),
                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        // Connect each adjacent pair in the ordered route, skipping unavailable screen anchors.
        for (int index = 0; index < path.size() - 1; index++) {
            Point from = nodeScreenCoordinates.get(path.get(index));
            Point to = nodeScreenCoordinates.get(path.get(index + 1));
            if (from != null && to != null) {
                g2d.drawLine(from.x, from.y, to.x, to.y);
            }
        }
    }

    /**
     * Draws the selected open-pipeline route with moving blue pulses and directional arrowheads.
     * The path is calculated from operational pipes only, and the map view deliberately contains
     * no tanker marker so operators can distinguish fixed-network recovery from vehicle dispatch.
     *
     * @param g2d graphics context used by the current paint pass
     */
    private void drawPipelineReroute(Graphics2D g2d) {
        // A selected but unreachable destination is still represented by an explicit map notice.
        if (activePipelineReroute.getPath().isEmpty()) {
            g2d.setColor(new Color(10, 52, 83, 225));
            g2d.fillRoundRect(16, 58, 260, 42, 10, 10);
            g2d.setColor(Color.WHITE);
            g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(13, 9)));
            g2d.drawString("NO OPEN PIPELINE BYPASS", 28, 84);
            return;
        }
        // Read the Dijkstra result once so every animated leg follows the same ordered node sequence.
        List<Node> path = activePipelineReroute.getPath();
        // Use a translucent cyan corridor underneath pulses so the entire bypass remains visible.
        g2d.setColor(new Color(22, 151, 231, 205));
        g2d.setStroke(new BasicStroke(getSemanticMapStrokeWidth(8.0f),
                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int segment = 0; segment < path.size() - 1; segment++) {
            // Resolve adjacent route anchors; missing locations are skipped instead of breaking paint.
            Point from = nodeScreenCoordinates.get(path.get(segment));
            Point to = nodeScreenCoordinates.get(path.get(segment + 1));
            if (from == null || to == null) {
                continue;
            }
            // Draw the stable corridor first, then move three particles in the supply direction.
            g2d.drawLine(from.x, from.y, to.x, to.y);
            for (int particle = 0; particle < 3; particle++) {
                // Offset each particle and route segment so the pulses do not all overlap.
                double progress = (reroutePhase + particle * 0.34 + segment * 0.19) % 1.0;
                // Interpolate the pulse position between graph vertices for smooth timer-driven movement.
                double x = from.x + (to.x - from.x) * progress;
                double y = from.y + (to.y - from.y) * progress;
                // A bright arrowhead makes the direction from source to target obvious at a glance.
                drawArrowHead(g2d, x, y, to.x - from.x, to.y - from.y);
            }
        }
        // Report pipeline distance as a route metric without implying a tanker or road travel time.
        int bannerWidth = Math.min(getWidth() - 32, 390);
        int bannerHeight = getSemanticMapSize(42, 30);
        g2d.setColor(new Color(10, 52, 83, 230));
        g2d.fillRoundRect(16, 58, bannerWidth, bannerHeight, 10, 10);
        g2d.setColor(Color.WHITE);
        g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(13, 9)));
        g2d.drawString(String.format("PIPELINE BYPASS  •  %.1f km  •  OPEN ROUTE",
                activePipelineReroute.getTotalDistanceKm()), 28, 84);
    }

    /**
     * Draws blue animated runoff routes from Achimota, Madina, Weija, and Ridge toward the Gulf.
     * The displayed discharge and choke points come from Edmonds-Karp, while moving arrowheads
     * communicate the modeled inland-to-coast flow direction during the live presentation.
     *
     * @param g2d graphics context used by the current paint pass
     */
    private void drawFloodFlow(Graphics2D g2d) {
        // Resolve the physical landmarks needed by the modeled inland-to-coast routes.
        Node hospital = findNode("Achimota Regional Hospital");
        Node madina = findNode("Madina Zongo Residential Block");
        Node tesano = findNode("Tesano Transport Hub");
        Node lapaz = findNode("Lapaz Motorway Junction");
        Node weija = findNode("Weija Dam Treatment Facility");
        Node ridge = findNode("Ridge Hospital & Clinic Complex");
        Node circle = findNode("Kwame Nkrumah Circle Interchange");
        Node basin = findNode("Gulf of Guinea Marine Drainage Basin");
        // Animate only algorithm-backed routes, following the actual corridors toward Circle and the Gulf.
        if (floodDischargeLitersPerHour > 0.0 && hospital != null && tesano != null && circle != null && basin != null) {
            drawFlowRoute(g2d, List.of(hospital, tesano, circle, basin), 0.0);
        }
        if (floodDischargeLitersPerHour > 0.0 && madina != null && hospital != null
                && tesano != null && circle != null && basin != null) {
            drawFlowRoute(g2d, List.of(madina, hospital, tesano, circle, basin), 0.24);
        }
        if (floodDischargeLitersPerHour > 0.0 && weija != null && lapaz != null
                && tesano != null && circle != null && basin != null) {
            drawFlowRoute(g2d, List.of(weija, lapaz, tesano, circle, basin), 0.48);
        }
        if (floodDischargeLitersPerHour > 0.0 && weija != null && basin != null) {
            drawFlowRoute(g2d, List.of(weija, basin), 0.82);
        }
        if (floodDischargeLitersPerHour > 0.0 && ridge != null && circle != null && basin != null) {
            drawFlowRoute(g2d, List.of(ridge, circle, basin), 0.68);
        }
        // Show the real Edmonds-Karp throughput and two saturated edge names in the map banner.
        g2d.setColor(new Color(6, 40, 79, 232));
        g2d.fillRoundRect(16, 58, Math.min(getWidth() - 32, 490), 60, 12, 12);
        g2d.setColor(Color.WHITE);
        g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(14, 10)));
        g2d.drawString(String.format("MAX FLOOD DISCHARGE  %.0f L/h", floodDischargeLitersPerHour), 28, 82);
        g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(10, 8)));
        String chokeSummary = getChokePointSummary();
        g2d.drawString("CHOKE POINTS: " + chokeSummary, 28, 103);
        // State clearly when the algorithm found no available drainage route.
        if (floodDischargeLitersPerHour <= 0.0) {
            g2d.drawString("No open drainage route", 28, 114);
        }
    }

    /**
     * Formats up to two saturated edge names for the compact flood-mode overlay.
     *
     * @return readable choke-point names or a short no-bottleneck message
     */
    private String getChokePointSummary() {
        // Avoid implying bottlenecks when Edmonds-Karp did not identify a saturated physical edge.
        if (floodBottlenecks.isEmpty()) {
            return "none identified";
        }
        // Convert only the first two edges to concise labels so the map banner stays readable.
        return floodBottlenecks.stream().limit(2)
                .map(pipe -> getMapLabel(pipe.getFromNode()) + "→" + getMapLabel(pipe.getToNode()))
                .reduce((first, second) -> first + ", " + second)
                .orElse("none identified");
    }

    /**
     * Draws one ordered drainage route with animated arrowheads that progress toward its outlet.
     *
     * @param g2d graphics context used by the current paint pass
     * @param route ordered inland-to-coast nodes for this runoff path
     * @param phaseOffset offset that separates this path's particles from other routes
     */
    private void drawFlowRoute(Graphics2D g2d, List<Node> route, double phaseOffset) {
        // Set a thick translucent blue line so the flood route is visible over normal pipes.
        g2d.setColor(new Color(35, 155, 244, 170));
        g2d.setStroke(new BasicStroke(getSemanticMapStrokeWidth(5.0f),
                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        // Render each directed leg in geographic order, from inland node toward the basin.
        for (int index = 0; index < route.size() - 1; index++) {
            Point from = nodeScreenCoordinates.get(route.get(index));
            Point to = nodeScreenCoordinates.get(route.get(index + 1));
            if (from == null || to == null) {
                continue;
            }
            // The line is a persistent guide; small arrowheads below provide the moving animation.
            g2d.drawLine(from.x, from.y, to.x, to.y);
            for (int particle = 0; particle < 3; particle++) {
                // Each particle advances with the Swing timer phase and wraps at the segment end.
                double progress = (floodPhase + phaseOffset + particle * 0.32) % 1.0;
                // Interpolate a moving coordinate between this segment's start and end nodes.
                double x = from.x + (to.x - from.x) * progress;
                double y = from.y + (to.y - from.y) * progress;
                // Draw a directional arrowhead at the interpolated point.
                drawArrowHead(g2d, x, y, to.x - from.x, to.y - from.y);
            }
        }
    }

    /**
     * Draws a compact arrowhead aligned with the supplied direction vector.
     *
     * @param g2d graphics context used by the current paint pass
     * @param x arrow tip horizontal coordinate
     * @param y arrow tip vertical coordinate
     * @param directionX horizontal direction component
     * @param directionY vertical direction component
     */
    private void drawArrowHead(Graphics2D g2d, double x, double y, double directionX, double directionY) {
        // Find the travel angle so the triangular arrow points in the direction of water movement.
        double angle = Math.atan2(directionY, directionX);
        // Shrink arrowheads on screen as zoom increases, keeping the route direction crisp and uncluttered.
        int arrowLength = getSemanticMapSize(11, 7);
        // Compute two rear corners from the tip and a zoom-aware arrow length/side offset.
        int tipX = (int) Math.round(x);
        int tipY = (int) Math.round(y);
        int rearX1 = (int) Math.round(x - arrowLength * Math.cos(angle - 0.48));
        int rearY1 = (int) Math.round(y - arrowLength * Math.sin(angle - 0.48));
        int rearX2 = (int) Math.round(x - arrowLength * Math.cos(angle + 0.48));
        int rearY2 = (int) Math.round(y - arrowLength * Math.sin(angle + 0.48));
        // Fill a small bright triangle that remains clear over dark storm colors.
        Polygon arrow = new Polygon(new int[]{tipX, rearX1, rearX2},
                new int[]{tipY, rearY1, rearY2}, 3);
        g2d.setColor(new Color(124, 220, 255, 235));
        g2d.fillPolygon(arrow);
    }

    /**
     * Draws colored landmark badges, labels, and selection rings over the map anchors.
     *
     * @param g2d graphics context used by the current paint pass
     */
    private void drawNodes(Graphics2D g2d) {
        // Draw each physical location, excluding virtual nodes already removed from the cache.
        for (Map.Entry<Node, Point> entry : nodeScreenCoordinates.entrySet()) {
            Node node = entry.getKey();
            Point point = entry.getValue();
            // Resolve semantic dimensions so badges become smaller on screen while node spacing expands.
            int selectionDiameter = getSemanticMapSize(46, 28);
            int outerDiameter = getSemanticMapSize(44, 26);
            int badgeDiameter = getSemanticMapSize(36, 22);
            // The chosen endpoints receive a gold outline so route selectors are visible on-map.
            if (node.equals(selectedSource) || node.equals(selectedTarget)) {
                g2d.setColor(new Color(255, 207, 63, 225));
                g2d.fillOval(point.x - selectionDiameter / 2, point.y - selectionDiameter / 2,
                        selectionDiameter, selectionDiameter);
            }
            // Use type-specific colors to distinguish water plants, hospitals, communities, and outlets.
            Color badgeColor = switch (node.getType()) {
                case SOURCE -> new Color(16, 107, 195);
                case PRIORITY_HOSPITAL -> new Color(196, 48, 61);
                case COMMUNITY -> new Color(220, 116, 35);
                case DRAINAGE_BASIN -> new Color(22, 126, 153);
                case JUNCTION -> new Color(83, 91, 103);
                default -> new Color(108, 117, 125);
            };
            // Draw a white outer rim and a larger colored badge to distinguish each mapped landmark.
            g2d.setColor(Color.WHITE);
            g2d.fillOval(point.x - outerDiameter / 2, point.y - outerDiameter / 2,
                    outerDiameter, outerDiameter);
            g2d.setColor(badgeColor);
            g2d.fillOval(point.x - badgeDiameter / 2, point.y - badgeDiameter / 2,
                    badgeDiameter, badgeDiameter);
            // Center a unique short landmark code so visually similar node categories remain distinct.
            String icon = getNodeIcon(node);
            g2d.setFont(new Font("SansSerif", Font.BOLD,
                    getSemanticMapFontSize(icon.length() > 1 ? 9 : 13, 7)));
            FontMetrics iconMetrics = g2d.getFontMetrics();
            g2d.setColor(Color.WHITE);
            g2d.drawString(icon, point.x - iconMetrics.stringWidth(icon) / 2,
                    point.y + iconMetrics.getAscent() / 2 - 2);
            // Use compact but recognizable names so adjacent geographic badges do not hide one another.
            String label = getMapLabel(node);
            g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(11, 8)));
            FontMetrics labelMetrics = g2d.getFontMetrics();
            int labelPadding = getSemanticMapSize(16, 10);
            int labelHeight = getSemanticMapSize(21, 14);
            int labelWidth = labelMetrics.stringWidth(label) + labelPadding;
            Point labelOffset = getLabelOffset(node);
            int labelX = point.x + labelOffset.x - labelWidth / 2;
            int labelY = point.y + labelOffset.y;
            // Draw a translucent white label backing for contrast against both land and water.
            g2d.setColor(new Color(255, 255, 255, 232));
            g2d.fillRoundRect(labelX, labelY, labelWidth, labelHeight, 8, 8);
            g2d.setColor(new Color(32, 45, 54));
            g2d.drawString(label, labelX + (labelWidth - labelMetrics.stringWidth(label)) / 2,
                    labelY + labelMetrics.getAscent() + 2);
        }
    }

    /**
     * Returns a compact, location-specific code so every badge is distinguishable on the map.
     *
     * @param node location whose badge will be drawn
     * @return concise label used inside the circular node icon
     */
    private String getNodeIcon(Node node) {
        // Prefer geographic initials for known landmarks while retaining role icons as a fallback.
        return switch (node.getName()) {
            case "Kpong Water Treatment Plant" -> "KP";
            case "Weija Dam Treatment Facility" -> "WE";
            case "Kwame Nkrumah Circle Interchange" -> "CI";
            case "Tetteh Quarshie Interchange" -> "TQ";
            case "Lapaz Motorway Junction" -> "LZ";
            case "Tesano Transport Hub" -> "TH";
            case "Achimota Regional Hospital" -> "A+";
            case "Ridge Hospital & Clinic Complex" -> "R+";
            case "Madina Zongo Residential Block" -> "MZ";
            case "Gulf of Guinea Marine Drainage Basin" -> "G";
            default -> switch (node.getType()) {
                case SOURCE -> "W";
                case PRIORITY_HOSPITAL -> "+";
                case COMMUNITY -> "R";
                case DRAINAGE_BASIN -> "D";
                case JUNCTION -> "J";
                default -> "•";
            };
        };
    }

    /**
     * Returns a shortened map label for a known location while preserving the full name in selectors.
     *
     * @param node geographic location being drawn
     * @return concise landmark label for the map overlay
     */
    private String getMapLabel(Node node) {
        // Short labels keep nearby road junctions readable without changing domain node names.
        return switch (node.getName()) {
            case "Kpong Water Treatment Plant" -> "Kpong Plant";
            case "Weija Dam Treatment Facility" -> "Weija Facility";
            case "Kwame Nkrumah Circle Interchange" -> "Circle Interchange";
            case "Tetteh Quarshie Interchange" -> "Tetteh Quarshie";
            case "Lapaz Motorway Junction" -> "Lapaz Junction";
            case "Tesano Transport Hub" -> "Tesano Hub";
            case "Achimota Regional Hospital" -> "Achimota Hospital";
            case "Ridge Hospital & Clinic Complex" -> "Ridge Hospital";
            case "Madina Zongo Residential Block" -> "Madina Zongo";
            case "Gulf of Guinea Marine Drainage Basin" -> "Marine Basin";
            default -> node.getName();
        };
    }

    /**
     * Selects an offset that separates nearby text labels while leaving each badge on its geographic point.
     *
     * @param node location whose label is being positioned
     * @return horizontal and vertical pixel offsets from the node center
     */
    private Point getLabelOffset(Node node) {
        // Offset neighboring labels in different directions to avoid covering adjacent node badges.
        return switch (node.getName()) {
            case "Kpong Water Treatment Plant" -> new Point(-12, -34);
            case "Weija Dam Treatment Facility" -> new Point(20, -32);
            case "Kwame Nkrumah Circle Interchange" -> new Point(-20, 32);
            case "Tetteh Quarshie Interchange" -> new Point(30, -32);
            case "Lapaz Motorway Junction" -> new Point(-18, 30);
            case "Tesano Transport Hub" -> new Point(25, -31);
            case "Achimota Regional Hospital" -> new Point(22, 30);
            case "Ridge Hospital & Clinic Complex" -> new Point(-18, -33);
            case "Madina Zongo Residential Block" -> new Point(24, 31);
            case "Gulf of Guinea Marine Drainage Basin" -> new Point(0, -34);
            default -> new Point(0, 25);
        };
    }

    /**
     * Draws a small tanker truck at the interpolated point while a route animation is active.
     *
     * @param g2d graphics context used by the current paint pass
     */
    private void drawTanker(Graphics2D g2d) {
        // No point means no dispatch is currently being shown.
        if (tankerPosition == null) {
            return;
        }
        // Convert fractional interpolation coordinates to integer pixels for AWT shapes.
        int x = (int) Math.round(tankerPosition.x);
        int y = (int) Math.round(tankerPosition.y);
        // Resolve vehicle glyph sizes through semantic zoom so the truck shrinks instead of covering pipes.
        int bodyWidth = getSemanticMapSize(39, 27);
        int bodyHeight = getSemanticMapSize(35, 25);
        int tankWidth = getSemanticMapSize(24, 17);
        int tankHeight = getSemanticMapSize(16, 12);
        int cabWidth = getSemanticMapSize(10, 8);
        int cabHeight = getSemanticMapSize(12, 9);
        int wheelSize = getSemanticMapSize(9, 7);
        // Draw a high-contrast truck body and water-tank cylinder above the gold path.
        g2d.setColor(new Color(255, 255, 255, 225));
        g2d.fillRoundRect(x - bodyWidth / 2, y - getSemanticMapSize(25, 17),
                bodyWidth, bodyHeight, 8, 8);
        g2d.setColor(new Color(20, 72, 131));
        g2d.fillRoundRect(x - getSemanticMapSize(16, 11), y - getSemanticMapSize(20, 14),
                tankWidth, tankHeight, 7, 7);
        g2d.setColor(new Color(247, 157, 36));
        g2d.fillRoundRect(x + getSemanticMapSize(7, 5), y - getSemanticMapSize(16, 11),
                cabWidth, cabHeight, 3, 3);
        // Draw two wheels so the moving marker reads as a vehicle rather than a plain dot.
        g2d.setColor(new Color(35, 43, 50));
        g2d.fillOval(x - getSemanticMapSize(11, 8), y + getSemanticMapSize(5, 4), wheelSize, wheelSize);
        g2d.fillOval(x + getSemanticMapSize(7, 5), y + getSemanticMapSize(5, 4), wheelSize, wheelSize);
        // Add a small caption during animation to identify the moving marker.
        g2d.setFont(new Font("SansSerif", Font.BOLD, getSemanticMapFontSize(10, 8)));
        g2d.setColor(new Color(18, 48, 75));
        g2d.drawString("TANKER", x - bodyWidth / 2, y - getSemanticMapSize(29, 20));
    }

    /**
     * Finds a real map node by its display name for the demonstration drainage overlays.
     *
     * @param name exact node name configured by the application launcher
     * @return matching graph node, or null if that location is not configured
     */
    private Node findNode(String name) {
        // Search the current graph rather than caching nodes that could become stale.
        for (Node node : service.getNetworkGraph().getAllNodes()) {
            if (node.getName().equals(name)) {
                return node;
            }
        }
        // A missing optional landmark simply prevents its overlay route from being drawn.
        return null;
    }
}
