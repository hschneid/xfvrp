package xf.xfvrp.opt.improve.routebased.move;

import xf.xfvrp.base.*;
import xf.xfvrp.opt.Solution;

import java.util.*;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */
/** Searches for improvements of a solution by moving 1 shipment with pickup and delivery
 *  to other places in the routing plan, where as trans shipments are possible.
 **/
public final class XFPDPShipmentMoveSearch {

    private static final float EPSILON = 0.001f;

    private record SearchData(int[][] shipmentDeliveries, int[][] transShipments, int[][] locations){}

    public static void search(Solution solution, Queue<float[]> improvingSteps) {
        var routes = solution.getRoutes();
        var hubs = solution.getModel().getHubs();

        // Preparation
        // shipmentIdx -> {routeIndex of delivery, position in route of delivery}
        // shipmentIdx -> {route index of hub 1, position in route of hub 1, route index of hub 2, position in route of hub 2, ...}
        // locations: for every route and node count the number of real transmits
        var searchData = prepareSearch(solution, routes);

        // For all source routes
        for (int srcPickRtIdx = 0; srcPickRtIdx < routes.length; srcPickRtIdx++) {
            if(isEmptyRoute(routes[srcPickRtIdx]))
                continue;

            // For all positions on source route
            for (int srcPickPos = 1; srcPickPos < routes[srcPickRtIdx].length; srcPickPos++) {
                // Ignore everything, what is not loading
                var srcPick = routes[srcPickRtIdx][srcPickPos];
                if(srcPick.getSiteType() != SiteType.CUSTOMER ||
                        srcPick.getShipmentIdx() == -1 ||
                        srcPick.getLoadType() != LoadType.PICKUP) {
                    continue;
                }

                // Get delivery
                int[] delivery = searchData.shipmentDeliveries[srcPick.getShipmentIdx()];
                int srcDeliRtIdx = delivery[0];
                int srcDeliPos = delivery[1];
                Node srcDeli = routes[srcDeliRtIdx][srcDeliPos];

                // Remove all transshipments for shipment from all routes
                var shipmentRemovalGain = removeShipmentFromRoutes(solution.getModel(),
                        routes,
                        srcPickRtIdx,
                        srcDeliRtIdx,
                        searchData.transShipments[srcPick.getShipmentIdx()],
                        srcPick.getShipmentIdx()
                );

                // For all destination pickup routes
                for (int dstPickRtIdx = 0; dstPickRtIdx < routes.length; dstPickRtIdx++) {
                    // For all pickup positions on destination pickup route
                    for (int dstPickPos = 1; dstPickPos < routes[dstPickRtIdx].length; dstPickPos++) {
                        // Spare locations, where existing nodes of shipments are placed
                        if(routes[dstPickRtIdx][dstPickPos].getShipmentIdx() == srcPick.getShipmentIdx())
                            continue;
                        // If new pos has same location than last iteration, no gain in checking will happen
                        if(searchData.locations[dstPickRtIdx][dstPickPos] == searchData.locations[dstPickRtIdx][dstPickPos - 1])
                            continue;

                        // For all destination delivery routes
                        for (int dstDeliRtIdx = 0; dstDeliRtIdx < routes.length; dstDeliRtIdx++) {

                            // For all delivery positions on destination delivery route
                            for (int dstDeliPos = 1; dstDeliPos < routes[dstDeliRtIdx].length; dstDeliPos++) {
                                // Spare locations, where existing nodes of shipments are placed
                                if(routes[dstDeliRtIdx][dstDeliPos].getShipmentIdx() == srcPick.getShipmentIdx())
                                    continue;
                                // If new pos has same location than last iteration, no gain in checking will happen
                                if(searchData.locations[dstDeliRtIdx][dstDeliPos] == searchData.locations[dstDeliRtIdx][dstDeliPos - 1])
                                    continue;

                                // Is a transshipment necessary
                                if(dstPickRtIdx != dstDeliRtIdx) {
                                    // For all hub nodes
                                    for (int hubIdx = 0; hubIdx < hubs.length; hubIdx++) {
                                        // Consider only Hubs (no Replenishments)
                                        if (hubs[hubIdx].getHubType() != HubType.TRANSSHIPMENT)
                                            continue;

                                        // For all hubIdx positions on destination pickup route
                                        for (int hubForPickPos = dstPickPos; hubForPickPos < routes[dstPickRtIdx].length; hubForPickPos++) {
                                            // If new pos has same location than last iteration, no gain in checking will happen
                                            if(searchData.locations[dstPickRtIdx][hubForPickPos] == searchData.locations[dstPickRtIdx][hubForPickPos - 1])
                                                continue;

                                            var addPickupTransShipmentGain = addNodeAndTransShipment(solution.getModel(), routes, srcPick, dstPickRtIdx, dstPickPos, hubForPickPos, hubIdx);
                                            // For all hubIdx positions on destination delivery route
                                            for (int hubForDeliPos = 1; hubForDeliPos <= dstDeliPos; hubForDeliPos++) {
                                                // If new pos has same location than last iteration, no gain in checking will happen
                                                if(searchData.locations[dstDeliRtIdx][hubForDeliPos] == searchData.locations[dstDeliRtIdx][hubForDeliPos - 1])
                                                    continue;

                                                float gain = 0;
                                                gain += shipmentRemovalGain +
                                                        addPickupTransShipmentGain +
                                                        addNodeAndTransShipment(solution.getModel(), routes, srcDeli, dstDeliRtIdx, dstDeliPos, hubForDeliPos, hubIdx);

                                                addImprovingStep(improvingSteps, new float[]{gain, srcPickRtIdx, srcDeliRtIdx, dstPickRtIdx, dstDeliRtIdx, srcPickPos, dstPickPos, dstDeliPos, hubForPickPos, hubForDeliPos, hubs[hubIdx].getIdx()});
                                            }
                                        }
                                    }
                                } else {
                                    // Pickup must be before Delivery
                                    if(dstDeliPos < dstPickPos)
                                        continue;
                                    float gain = 0;
                                    gain += shipmentRemovalGain +
                                            addNodes(solution.getModel(), routes, srcPick, srcDeli, dstPickRtIdx, dstPickPos, dstDeliPos);
                                    addImprovingStep(improvingSteps, new float[]{gain, srcPickRtIdx, srcDeliRtIdx, dstPickRtIdx, dstDeliRtIdx, srcPickPos, dstPickPos, dstDeliPos, -1, -1, -1});
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static void addImprovingStep(Queue<float[]> improvingSteps, float[] parameters) {
        parameters[0] *= -1;
        if (parameters[0] > EPSILON) {
            improvingSteps.add(parameters);
        }
    }

    private static boolean isEmptyRoute(Node[] routes) {
        return routes == null || routes.length <= 2;
    }

    private static float addNodes(XFVRPModel model, Node[][] routes, Node pickNode, Node deliNode, int routeIdx, int pickPos, int deliPos) {
        var route = routes[routeIdx];
        var gain = 0f;

        int beforePickPos = searchNodeBefore(route, pickPos, pickNode.getShipmentIdx());
        int afterPickPos = searchNodeAfter(route, pickPos, pickNode.getShipmentIdx());
        boolean isSamePosition = true;
        int beforeDeliPos = -1, afterDeliPos = -1;
        if(pickPos != deliPos) {
            beforeDeliPos = searchNodeBefore(route, deliPos, deliNode.getShipmentIdx());
            afterDeliPos = searchNodeAfter(route, deliPos, deliNode.getShipmentIdx());
            isSamePosition = (beforePickPos == beforeDeliPos && afterPickPos == afterDeliPos);
        }

        if(isSamePosition) {
            Node before = route[beforePickPos];
            Node after = route[afterPickPos];
            gain -= model.getDistanceForOptimization(before, after);
            gain += model.getDistanceForOptimization(before, pickNode) +
                    model.getDistanceForOptimization(pickNode, deliNode) +
                    model.getDistanceForOptimization(deliNode, after);
        } else {
            gain += addNodesOnRouteWithDifferentLocations(model, route, pickNode, deliNode, beforePickPos, afterPickPos, beforeDeliPos, afterDeliPos);
        }

        return gain;
    }

    private static float addNodeAndTransShipment(XFVRPModel model, Node[][] routes, Node node, int routeIdx, int nodePos, int hubPos, int hubIdx) {
        var route = routes[routeIdx];
        var hub = model.getHubs()[hubIdx];
        var gain = 0f;

        int beforeNodePos = searchNodeBefore(route, nodePos, node.getShipmentIdx());
        int afterNodePos = searchNodeAfter(route, nodePos, node.getShipmentIdx());
        boolean isSamePosition = true;
        int beforeHubPos = -1, afterHubPos = -1;
        if(nodePos != hubPos) {
            beforeHubPos = searchNodeBefore(route, hubPos, node.getShipmentIdx());
            afterHubPos = searchNodeAfter(route, hubPos, node.getShipmentIdx());
            isSamePosition = (beforeNodePos == beforeHubPos && afterNodePos == afterHubPos);
        }

        if(isSamePosition) {
            Node before = route[beforeNodePos];
            Node after = route[afterNodePos];
            gain -= model.getDistanceForOptimization(before, after);
            if(node.getLoadType() == LoadType.PICKUP) {
                gain += model.getDistanceForOptimization(before, node) +
                        model.getDistanceForOptimization(node, hub) +
                        model.getDistanceForOptimization(hub, after);
            } else if(node.getLoadType() == LoadType.DELIVERY) {
                gain += model.getDistanceForOptimization(before, hub) +
                        model.getDistanceForOptimization(hub, node) +
                        model.getDistanceForOptimization(node, after);
            }
        } else {
            gain = addNodesOnRouteWithDifferentLocations(model, route, node, hub, beforeNodePos, afterNodePos, beforeHubPos, afterHubPos);
        }

        return gain;
    }

    private static float addNodesOnRouteWithDifferentLocations(XFVRPModel model, Node[] route, Node nodeA, Node nodeB, int beforeAPos, int afterAPos, int beforeBPos, int afterBPos) {
        float gain = 0;

        Node beforeANode = route[beforeAPos];
        Node afterANode = route[afterAPos];
        Node beforeBNode = route[beforeBPos];
        Node afterBNode = route[afterBPos];

        gain -= model.getDistanceForOptimization(beforeANode, afterANode) +
                model.getDistanceForOptimization(beforeBNode, afterBNode);

        gain += model.getDistanceForOptimization(beforeANode, nodeA) +
                model.getDistanceForOptimization(nodeA, afterANode);
        gain += model.getDistanceForOptimization(beforeBNode, nodeB) +
                model.getDistanceForOptimization(nodeB, afterBNode);

        return gain;
    }

    // Search next Node before position with different shipmentIdx
    private static int searchNodeBefore(Node[] route, int pos, int shipmentIdx) {
        for (int i = pos - 1; i >= 0; i--) {
            if(route[i].getShipmentIdx() != shipmentIdx)
                return i;
        }

        throw new IllegalStateException("Should not reach this point");
    }

    // Search next Node after position with different shipmentIdx
    private static int searchNodeAfter(Node[] route, int pos, int shipmentIdx) {
        for (int i = pos; i < route.length; i++) {
            if(route[i].getShipmentIdx() != shipmentIdx)
                return i;
        }

        throw new IllegalStateException("Should not reach this point");
    }

    private static SearchData prepareSearch(Solution solution, Node[][] routes) {
        int[][] shipmentDeliveries = new int[solution.getModel().getNbrOfShipments()][2];
        int[][] locations = new int[routes.length][];
        var transShipments = new HashMap<Integer, List<int[]>>();
        var model = solution.getModel();

        // Collect the data
        for (int i = 0; i < routes.length; i++) {
            if(routes[i] == null || routes[i].length == 0) {
                locations[i] = new int[0];
                continue;
            }

            var locationIdx = 0;
            locations[i] = new int[routes[i].length];
            locations[i][0] = locationIdx;

            for (int j = 1; j < routes[i].length - 1; j++) {
                var node = routes[i][j];
                int shipmentIdx = node.getShipmentIdx();

                var distance = model.getDistanceForOptimization(routes[i][j - 1], node);
                if(distance > 0) {
                    locationIdx++;
                }
                locations[i][j] = locationIdx;

                if(shipmentIdx == -1)
                    continue;
                if(node.getSiteType() == SiteType.HUB) {
                    if(!transShipments.containsKey(shipmentIdx))
                        transShipments.put(shipmentIdx, new ArrayList<>());
                    var list = transShipments.get(shipmentIdx);
                    list.add(new int[]{i, j});
                } else if(node.getSiteType() == SiteType.CUSTOMER && node.getLoadType() == LoadType.DELIVERY) {
                    shipmentDeliveries[shipmentIdx][0] = i;
                    shipmentDeliveries[shipmentIdx][1] = j;
                }
            }
            locations[i][routes[i].length - 1] = locationIdx + 1;
        }

        // Transform data to int-array
        int[][] transShipmentsAsIntArr = new int[shipmentDeliveries.length][];
        for (int i = 0; i < shipmentDeliveries.length; i++) {
            // Trans Shipments
            var list = transShipments.getOrDefault(i, new ArrayList<>());
            transShipmentsAsIntArr[i] = new int[list.size() * 2];
            for (int listIdx = 0, resultIdx = 0; listIdx < list.size(); listIdx++, resultIdx += 2) {
                transShipmentsAsIntArr[i][resultIdx] = list.get(listIdx)[0];
                transShipmentsAsIntArr[i][resultIdx + 1] = list.get(listIdx)[1];
            }
        }

        return new SearchData(shipmentDeliveries, transShipmentsAsIntArr, locations);
    }

    private static float removeShipmentFromRoutes(XFVRPModel model, Node[][] routes, int srcPickRtIdx, int srcDeliRtIdx, int[] hubs, int shipmentIdx) {
        // Combine routes, where something might happen
        int[] changedRoutes = new int[(hubs.length / 2) + 2];
        for (int i = 0, j = 0; i < hubs.length; i += 2, j++) {
            changedRoutes[j] = hubs[i];
        }
        changedRoutes[changedRoutes.length - 2] = srcPickRtIdx;
        changedRoutes[changedRoutes.length - 1] = srcDeliRtIdx;
        // Distinct routes
        int[] distinctChangedRoutes = Arrays
                .stream(changedRoutes)
                .distinct()
                .toArray();
        // Remove shipment from each of these routes
        float gain = 0;
        for (int i = distinctChangedRoutes.length - 1; i >= 0; i--) {
            gain += removeShipmentFromRoute(model, routes[distinctChangedRoutes[i]], shipmentIdx);
        }

        return gain;
    }

    private static float removeShipmentFromRoute(XFVRPModel model, Node[] route, int shipmentIdx) {
        Node lastNode = route[0];
        Node beforeShipmentNode = route[0];
        float gain = 0;
        for (int pos = 1; pos < route.length - 1; pos++) {
            if(route[pos].getShipmentIdx() == shipmentIdx) {
                gain -= model.getDistanceForOptimization(lastNode, route[pos]);
                if(route[pos + 1].getShipmentIdx() != shipmentIdx) {
                    gain -= model.getDistanceForOptimization(route[pos], route[pos + 1]);
                    gain += model.getDistanceForOptimization(beforeShipmentNode, route[pos + 1]);
                }
            } else {
                beforeShipmentNode = route[pos];
            }
            lastNode = route[pos];
        }

        return gain;
    }
}
