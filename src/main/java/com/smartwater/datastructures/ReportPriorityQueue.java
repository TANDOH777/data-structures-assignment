package com.smartwater.datastructures;
import com.smartwater.model.Node;
import com.smartwater.model.Report;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
/**
 * ReportPriorityQueue ranks emergency complaints using a Max-Heap.
 * Highest priority score automatically bubbles to the top!
 */
public class ReportPriorityQueue {
    private final PriorityQueue<Report> maxHeap;
    public ReportPriorityQueue() {
// Java PriorityQueue is a Min-Heap by default.
// We pass a Lambda Comparator to reverse order: Double.compare(r2, r1) -> MAX-HEAP!
        this.maxHeap = new PriorityQueue<>((r1, r2) ->
                Double.compare(r2.calculatePriorityScore(), r1.calculatePriorityScore())
        );
    }
    // Insert a new complaint into the Max-Heap: O(log N) time
    public void addReport(Report report) { maxHeap.add(report); }
    // Remove and return the highest priority complaint: O(log N) time
    public Report pollHighestPriority() { return maxHeap.poll(); }

    /**
     * Removes the highest-priority complaint associated with one destination node.
     * The queue is copied into descending priority order first because Java's heap
     * iterator is unordered; the selected report is then removed from the live heap.
     *
     * @param node destination whose complaint should be fulfilled
     * @return removed report, or null when the destination has no queued complaint
     */
    public Report removeHighestPriorityForNode(Node node) {
        // A missing destination cannot identify any complaint to remove.
        if (node == null) {
            return null;
        }
        // Find the highest-scoring report for this location in a correctly sorted snapshot.
        Report reportToResolve = getReportsInPriorityOrder().stream()
                .filter(report -> node.equals(report.getLocationNode()))
                .findFirst()
                .orElse(null);
        // Remove exactly the chosen report from the actual heap, not just from the snapshot.
        if (reportToResolve != null) {
            maxHeap.remove(reportToResolve);
        }
        // Return the removed domain object so the caller can log and confirm its resolution.
        return reportToResolve;
    }

    // View top priority complaint without removing it: O(1) time
    public Report peekHighestPriority() { return maxHeap.peek(); }
    public int size() { return maxHeap.size(); }
    public PriorityQueue<Report> getRawHeap() { return maxHeap; }

    /**
     * Rebuilds the Java priority queue after a report's calculated score changes.
     * Since the heap does not automatically notice changed values in its comparator,
     * copying and re-adding every report restores the correct max-heap ordering.
     */
    public void refreshPriorities() {
        // Keep the existing report objects while temporarily removing their old heap order.
        List<Report> reports = new ArrayList<>(maxHeap);
        // Clear invalid heap positions that were based on the previous urgency weights.
        maxHeap.clear();
        // Reinsert reports so PriorityQueue compares their current calculated scores.
        maxHeap.addAll(reports);
    }

    /**
     * Returns an immutable list sorted from most urgent to least urgent for accurate
     * table and complaint-card rendering; a PriorityQueue iterator itself is unordered.
     *
     * @return read-only snapshot of the reports in descending priority-score order
     */
    public List<Report> getReportsInPriorityOrder() {
        // Copy the heap because sorting must never rearrange or expose its internal storage.
        List<Report> orderedReports = new ArrayList<>(maxHeap);
        // Use the same score formula as the heap, reversed so the most urgent comes first.
        orderedReports.sort(Comparator.comparingDouble(Report::calculatePriorityScore).reversed());
        // Prevent callers from accidentally changing the displayed snapshot.
        return Collections.unmodifiableList(orderedReports);
    }
}