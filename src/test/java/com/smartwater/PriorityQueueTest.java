package com.smartwater;

import com.smartwater.datastructures.ReportPriorityQueue;
import com.smartwater.model.Node;
import com.smartwater.model.Report;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies that operator urgency changes are reflected in the complaint max-heap.
 */
class PriorityQueueTest {
    /**
     * Confirms that changing a shared node weight and rebuilding the heap promotes
     * its report above a previously higher-scoring complaint.
     */
    @Test
    void refreshPrioritiesReordersReportsAfterUrgencyChanges() {
        // Create two node locations whose urgency weights produce different report scores.
        Node residentialArea = new Node(1, "Residential", Node.NodeType.COMMUNITY,
                5.6, -0.2, 100, 100, 1.0);
        Node hospital = new Node(2, "Hospital", Node.NodeType.PRIORITY_HOSPITAL,
                5.6, -0.2, 100, 100, 2.0);
        // Give each location a report with otherwise equal scoring inputs.
        Report residentialReport = new Report(1, residentialArea, 2, 1,
                "Residential shortage", 1L, "PENDING");
        Report hospitalReport = new Report(2, hospital, 2, 1,
                "Hospital shortage", 1L, "PENDING");
        // Insert both reports into the max-heap using the regular public operation.
        ReportPriorityQueue reports = new ReportPriorityQueue();
        reports.addReport(residentialReport);
        reports.addReport(hospitalReport);

        // Initially the hospital's higher urgency multiplier gives it the greater score.
        assertEquals(hospitalReport, reports.peekHighestPriority());
        // Elevate the residential area and explicitly rebuild the comparator-based heap.
        residentialArea.setUrgencyWeight(5.0);
        reports.refreshPriorities();

        // The newly elevated report must now lead the sorted priority view and heap head.
        assertEquals(residentialReport, reports.peekHighestPriority());
        assertEquals(residentialReport, reports.getReportsInPriorityOrder().get(0));
    }

    /**
     * Confirms that resolving a destination removes only its highest-priority complaint,
     * preserving reports for other locations and lower-priority complaints at that node.
     */
    @Test
    void removeHighestPriorityForNodeClearsOnlyTheMatchingTopComplaint() {
        // Create two locations so resolution can be checked against a report elsewhere.
        Node madina = new Node(1, "Madina", Node.NodeType.COMMUNITY, 5.6, -0.2, 100, 100, 2.0);
        Node ridge = new Node(2, "Ridge", Node.NodeType.PRIORITY_HOSPITAL, 5.6, -0.2, 100, 100, 2.0);
        // Give Madina two complaints with different scores and Ridge one independent complaint.
        Report madinaLower = new Report(1, madina, 1, 1, "Earlier outage", 1L, "PENDING");
        Report madinaHigher = new Report(2, madina, 5, 3, "Critical outage", 2L, "PENDING");
        Report ridgeReport = new Report(3, ridge, 4, 2, "Hospital shortage", 3L, "PENDING");
        // Populate the max-heap so the resolver must select by location, not only global heap head.
        ReportPriorityQueue reports = new ReportPriorityQueue();
        reports.addReport(madinaLower);
        reports.addReport(madinaHigher);
        reports.addReport(ridgeReport);

        // The resolver should remove Madina's highest score and leave the other two reports queued.
        assertEquals(madinaHigher, reports.removeHighestPriorityForNode(madina));
        assertEquals(2, reports.size());
        assertEquals(madinaLower, reports.getReportsInPriorityOrder().stream()
                .filter(report -> report.getLocationNode().equals(madina)).findFirst().orElseThrow());
        assertEquals(ridgeReport, reports.getReportsInPriorityOrder().stream()
                .filter(report -> report.getLocationNode().equals(ridge)).findFirst().orElseThrow());
    }
}