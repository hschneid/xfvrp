package xf.xfvrp.opt.improve.routebased;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.opt.Solution;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 * <p>
 * Route data shared by all pair evaluations in one search pass. Discard it before changing routes.
 **/
public final class RouteSearchContext {

    private final Solution solution;
    private final Node[][] routes;
    private float[][] optimizationDistances;
    private float[][] swapDistances;
    // Two entries per shipment: the delivery's route slot and its stop position.
    private int[] deliveryLocations;

    public RouteSearchContext(Solution solution) {
        this.solution = solution;
        this.routes = solution.getRoutes();
    }

    public Solution getSolution() {
        return solution;
    }

    public Node[][] getRoutes() {
        return routes;
    }

    public float[] getOptimizationDistances(int routeIdx) {
        if (optimizationDistances == null) optimizationDistances = new float[routes.length][];
        return getDistances(optimizationDistances, routeIdx, true);
    }

    public float[] getSwapDistances(int routeIdx) {
        if (swapDistances == null) swapDistances = new float[routes.length][];
        return getDistances(swapDistances, routeIdx, false);
    }

    private float[] getDistances(float[][] distances, int routeIdx, boolean forOptimization) {
        float[] routeDistances = distances[routeIdx];
        if (routeDistances == null) {
            routeDistances = RouteEdgeDistances.forRoute(solution.getModel(), routes[routeIdx], forOptimization);
            distances[routeIdx] = routeDistances;
        }
        return routeDistances;
    }

    /** Returns the delivery's slot, or -1 if the shipment has no routed delivery. */
    public int getDeliveryRouteIndex(int shipmentIdx) {
        prepareDeliveryPairing();
        var offset = 2 * shipmentIdx;
        if (deliveryLocations[offset + 1] == 0) {
            return -1;
        }
        return deliveryLocations[offset];
    }

    public int getDeliveryPosition(int shipmentIdx) {
        prepareDeliveryPairing();
        return deliveryLocations[2 * shipmentIdx + 1];
    }

    /** Builds the PDP pairing only when a search actually needs it. */
    private void prepareDeliveryPairing() {
        if (deliveryLocations == null) {
            deliveryLocations = new int[2 * solution.getModel().getNbrOfShipments()];
            for (int rt = routes.length - 1; rt >= 0; rt--) {
                for (int pos = routes[rt].length - 2; pos >= 1; pos--) {
                    Node node = routes[rt][pos];
                    if (node.getSiteType() != SiteType.CUSTOMER || node.getDemand()[0] > 0) continue;
                    var offset = 2 * node.getShipmentIdx();
                    deliveryLocations[offset] = rt;
                    deliveryLocations[offset + 1] = pos;
                }
            }
        }
    }
}
