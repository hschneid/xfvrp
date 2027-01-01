package xf.xfvrp.opt;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.Quality;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.quality.RouteQuality;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 * <p>
 * The solution is the central object for the representation of one single point in search space.
 * <p>
 * It contains the set of chosen routes, the quality of each route and the sum of all qualities.
 **/
public class Solution implements Iterable<Node[]> {

    private final XFVRPModel model;
    private final List<RouteQuality> invalidatedRoutesQualities = new ArrayList<>();
    private Node[][] routes = new Node[1][0];
    private RouteQuality[] routeQualities = new RouteQuality[]{new RouteQuality(0, null)};
    private Quality totalQuality = new Quality(null);
    private int[] nbrRoutesOfDepot = new int[0];
    // Route -> is more then allowed number of routes for this depot
    private boolean[] isOverhang = new boolean[1];
    private final List<Node> unplannedNodes = new ArrayList<>();

    // Monotonically increasing route identity counter
    private int nextRouteId = 1;
    private int[] routeIds = new int[]{0};
    private boolean[] transferRoutes;
    private int nbrOfTransferRoutes;

    public Solution(XFVRPModel model) {
        this.model = model;

        if (model != null) {
            nbrRoutesOfDepot = new int[model.getNbrOfDepots()];
            if (model.hasTransshipmentSites()) {
                transferRoutes = new boolean[routes.length];
            }
        }
    }

    public XFVRPModel getModel() {
        return model;
    }

    /** Returns the route slots for reading. Use the route mutators to keep derived data up to date. */
    public Node[][] getRoutes() {
        return routes;
    }

    public RouteQuality[] getRouteQualities() {
        return routeQualities;
    }

    public Quality getQuality() {
        return totalQuality;
    }

    public int[] getNbrRoutesOfDepot() {
        return nbrRoutesOfDepot;
    }

    public boolean[] getOverhangRoutes() {
        return isOverhang;
    }

    public int[] getRouteIds() {
        return routeIds;
    }

    public void deleteRoute(int routeIndex) {
        // Reduce number of routes per depot
        nbrRoutesOfDepot[routes[routeIndex][0].getIdx()]--;

        routes[routeIndex] = new Node[0];
        updateTransfers(routeIndex, routes[routeIndex]);

        totalQuality.sub(routeQualities[routeIndex]);
        routeQualities[routeIndex] = new RouteQuality(0, null);
        isOverhang[routeIndex] = false;
        routeIds[routeIndex] = -1;
    }

    public void addRoute(Node[] newRoute) {
        // Update count of routes per depot, if route has customers
        if (newRoute[0].getSiteType() == SiteType.DEPOT)
            nbrRoutesOfDepot[newRoute[0].getIdx()]++;

        // Replace empty slot with new route, if available
        for (int i = 0; i < routes.length; i++) {
            if (routes[i] == null || routes[i].length == 0) {
                routes[i] = newRoute;
                updateTransfers(i, newRoute);
                routeQualities[i] = new RouteQuality(i, null);
                routeIds[i] = nextRouteId++;
                return;
            }
        }

        // Otherwise, enlarge routes and place new route at the end
        routes = Arrays.copyOf(routes, routes.length + 1);
        routes[routes.length - 1] = newRoute;
        updateTransfers(routes.length - 1, newRoute);

        routeQualities = Arrays.copyOf(routeQualities, routeQualities.length + 1);
        routeQualities[routeQualities.length - 1] = new RouteQuality(routeQualities.length - 1, null);

        isOverhang = Arrays.copyOf(isOverhang, routes.length);

        routeIds = Arrays.copyOf(routeIds, routes.length);
        routeIds[routes.length - 1] = nextRouteId++;
    }

    public void addRoutes(Node[][] newRoutes) {
        for (int i = newRoutes.length - 1; i >= 0; i--) {
            if (newRoutes[i] != null)
                addRoute(newRoutes[i]);
        }
    }

    /** Replaces the stops of a route. Builders and operators must preserve a fixed start, or create a new route. */
    public void setRoute(int routeIndex, Node[] route) {
        routes[routeIndex] = route;
        updateTransfers(routeIndex, route);
        routeIds[routeIndex] = nextRouteId++;
    }

    /**
     * Updates the quality of a certain route.
     * <p>
     * This means, the sub the current quality and add the new one.
     */
    public void setRouteQuality(int routeIndex, Quality quality) {
        totalQuality.sub(routeQualities[routeIndex]);

        routeQualities[routeIndex] = (RouteQuality) quality;
        totalQuality.add(quality);
    }

    /**
     * This invalidates the quality of a certain route, so that
     * it can be overwritten.
     */
    public void invalidateRouteQuality(int routeIdx) {
        invalidatedRoutesQualities.add(new RouteQuality(
                routeIdx,
                routeQualities[routeIdx]
        ));
    }

    public Solution copy() {
        Solution solution = new Solution(this.model);
        solution.unplannedNodes.addAll(unplannedNodes);

        Node[][] copyRoutes = new Node[routes.length][];
        for (int i = 0; i < routes.length; i++)
            copyRoutes[i] = Arrays.copyOf(routes[i], routes[i].length);
        solution.routes = copyRoutes;

        solution.routeQualities = new RouteQuality[routeQualities.length];
        for (int i = 0; i < routeQualities.length; i++)
            solution.routeQualities[i] = new RouteQuality(i, routeQualities[i]);
        solution.totalQuality = new Quality(totalQuality);

        solution.nbrRoutesOfDepot = Arrays.copyOf(nbrRoutesOfDepot, nbrRoutesOfDepot.length);
        solution.isOverhang = Arrays.copyOf(isOverhang, isOverhang.length);
        solution.routeIds = Arrays.copyOf(routeIds, routeIds.length);
        solution.nextRouteId = nextRouteId;
        if (transferRoutes != null) {
            solution.transferRoutes = transferRoutes.clone();
            solution.nbrOfTransferRoutes = nbrOfTransferRoutes;
        }

        return solution;
    }

    @Override
    public Iterator<Node[]> iterator() {
        return new SolutionRoutesIterator(routes);
    }

    /**
     * Tells the solution, that the search is over and invalidated qualities can be purged.
     */
    public void fixateQualities() {
        invalidatedRoutesQualities.clear();
    }

    /**
     * Means, that the routes changed without reevaluation. The route qualities
     * must be reset to the old value.
     */
    public void resetQualities() {
        for (RouteQuality invalidatedQuality : invalidatedRoutesQualities) {
            setRouteQuality(invalidatedQuality.getRouteIdx(), invalidatedQuality);
        }
        invalidatedRoutesQualities.clear();
    }

    /**
     * Shrinks the number of routes so optimization loops do not test unused slots.
     * This copies routes to the beginning of the array and cuts off the rest, without
     * changing route order, identities or costs. Use only after a search, when old
     * slot positions are no longer needed.
     */
    public void compactRoutes() {
        fixateQualities();
        int next = 0;
        for (int i = 0; i < routes.length; i++) {
            var route = routes[i];
            if (route == null || route.length == 0) {
                continue;
            }
            if (i != next) {
                // Move the occupied route to the current empty slot.
                routes[next] = route;
                routeQualities[next] = new RouteQuality(next, routeQualities[i]);
                isOverhang[next] = isOverhang[i];
                routeIds[next] = routeIds[i];
                if (transferRoutes != null) {
                    transferRoutes[next] = transferRoutes[i];
                }
            }
            next++;
        }

        if (next < routes.length) {
            // Purge all slots after the last non-empty route.
            routes = Arrays.copyOf(routes, next);
            routeQualities = Arrays.copyOf(routeQualities, next);
            isOverhang = Arrays.copyOf(isOverhang, next);
            routeIds = Arrays.copyOf(routeIds, next);
            if (transferRoutes != null) {
                transferRoutes = Arrays.copyOf(transferRoutes, next);
            }
        }
    }

    /** Returns whether any route serves a customer or transfer, even if earlier slots are empty. */
    public boolean isValid() {
        return Arrays.stream(routes)
                .flatMap(Arrays::stream)
                .anyMatch(Node::isServiceStop);
    }

    /** Returns whether the current route slots contain any planned transfers. */
    public boolean hasTransfers() {
        return nbrOfTransferRoutes > 0;
    }

    /** Returns whether a particular route slot contains a planned transfer. */
    public boolean hasTransfers(int routeIndex) {
        return transferRoutes != null && transferRoutes[routeIndex];
    }

    /** Updates just the changed slot, including routes replaced by normalization. */
    private void updateTransfers(int idx, Node[] route) {
        if (transferRoutes == null) {
            return;
        }
        if (transferRoutes.length < routes.length) {
            transferRoutes = Arrays.copyOf(transferRoutes, routes.length);
        }
        boolean hasTransfer = false;
        if (route != null) {
            for (var node : route) {
                if (node != null && node.getTransferId() != null) {
                    hasTransfer = true;
                    break;
                }
            }
        }
        if (transferRoutes[idx] != hasTransfer) {
            if (hasTransfer) {
                nbrOfTransferRoutes++;
            } else {
                nbrOfTransferRoutes--;
            }
            transferRoutes[idx] = hasTransfer;
        }
    }

    /** Returns orders excluded from routing, for reporting only. */
    public List<Node> getUnplannedNodes() {
        return java.util.Collections.unmodifiableList(unplannedNodes);
    }

    /** Records an excluded order without creating an artificial route. */
    public void addUnplannedNode(Node node) {
        unplannedNodes.add(node);
    }

    public String toPrettyString() {
        StringBuilder sb = new StringBuilder();
        sb.append("|");
        for (int i = 0; i < routes.length; i++) {
            for (int j = 0; j < routes[i].length; j++) {
                sb.append(routes[i][j].getExternID() + ",");
            }
            sb.append("|");
        }

        return sb.toString();
    }
}
