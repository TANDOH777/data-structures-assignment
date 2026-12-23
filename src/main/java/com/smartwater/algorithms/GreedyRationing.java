package com.smartwater.algorithms;
import com.smartwater.model.Node;
import java.util.*;
/*
  Fractional Greedy Water Sharing algorithm during severe drought shortfalls.
 */
public class GreedyRationing {
    public static Map<Node, Double> calculateFairRationing(List<Node> communities, double totalAvailableLiters) {
        Map<Node, Double> allocation = new HashMap<>();
        double totalDemand = 0.0;
        for (Node c : communities) {
            totalDemand += c.getDemandLitersPerDay();
        }
        if (totalAvailableLiters >= totalDemand) {
            for (Node c : communities) {
                allocation.put(c, c.getDemandLitersPerDay());
            }
        } else {
// Proportional Sharing Formula
            double ratio = totalAvailableLiters / totalDemand;
            for (Node c : communities) {
                allocation.put(c, c.getDemandLitersPerDay() * ratio);
            }
        }
        return allocation;
    }
}