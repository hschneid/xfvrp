package xf.xfvrp.opt.evaluation;

import xf.xfvrp.base.*;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.quality.RouteQuality;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.evaluation.TransferEvaluationPlan.TransferEvent;
import xf.xfvrp.opt.evaluation.TransferEvaluationPlan.TransferRoutePlan;

import java.util.*;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Orders route operations by their dependencies without choosing routes or changing their sequence. */
public final class TransferEvaluationService {

    private TransferEvaluationService() {
    }

    /** Evaluates a transfer plan and returns its rejection reason without a schedule if it is invalid. */
    public static TransferEvaluationPlan evaluate(Solution solution, EvaluationService evaluator, ContextBuilder contexts, boolean captureTimes) {
        try {
            return evaluatePlan(solution, evaluator, contexts, captureTimes);
        } catch (InvalidPlan e) {
            return new TransferEvaluationPlan(List.of(), e.getMessage());
        }
    }

    private static TransferEvaluationPlan evaluatePlan(Solution solution, EvaluationService evaluator, ContextBuilder contexts, boolean captureTimes) {
        if (!solution.getModel().getParameter().isWithPDP()) {
            throw new InvalidPlan("Transfer plans require explicit pickup and delivery endpoints.");
        }
        var nodes = solution.getModel().getNodes();
        var transfers = new LinkedHashMap<String, Transfer>();
        var routes = indexRoutes(solution, contexts, captureTimes, transfers);
        checkTransferPairs(nodes, transfers);
        schedule(routes, transfers, evaluator);
        checkStorage(nodes, transfers.values());
        publishQualities(solution, routes);
        return new TransferEvaluationPlan(schedules(routes, captureTimes), null);
    }

    /** Tracks the original customer operations and the load carried between stops on each route. */
    private static List<Route> indexRoutes(Solution solution, ContextBuilder contexts, boolean captureTimes,
                                          Map<String, Transfer> transfers) {
        var model = solution.getModel();
        var orders = new HashSet<>(Arrays.asList(model.getCustomerNodes()));
        var routes = new ArrayList<Route>();
        var compartments = model.getCompartments().length;
        int[] blocks = null;
        for (int i = 0; i < solution.getRoutes().length; i++) {
            var nodes = solution.getRoutes()[i];
            if (nodes == null || nodes.length == 0) {
                continue;
            }
            var feasibility = checkRouteShape(nodes);
            if (!feasibility.hasServiceStops()) {
                continue;
            }

            var ctx = contexts.buildForRoute(model, nodes[0]);
            if (blocks == null) {
                blocks = ctx.getBlockPresetArr();
            } else {
                ctx.setBlockPresetArr(blocks);
            }
            var hasTransfer = feasibility.hasTransfer();
            if (hasTransfer) {
                checkTransferRouteStops(nodes);
            }
            var route = new Route(i, ActiveNodeAnalyzer.getActiveNodes(nodes), ctx, hasTransfer, captureTimes);
            indexOperations(route, orders, compartments, transfers);
            routes.add(route);
        }
        if (!orders.isEmpty()) {
            throw new InvalidPlan("A transfer plan must serve all original shipment endpoints.");
        }
        return routes;
    }

    private static FeasibilityReport checkRouteShape(Node[] nodes) {
        if (nodes.length < 2) {
            throw new InvalidPlan("A route must start and end at a depot.");
        }
        try {
            return FeasibilityAnalzer.checkFeasibility(nodes);
        } catch (XFVRPException e) {
            throw new InvalidPlan("A route must start and end at a depot.");
        }
    }

    /** Rejects invalid stops on the original transfer route before activity filtering can remove them. */
    static void checkTransferRouteStops(Node[] route) {
        for (int i = 1; i < route.length - 1; i++) {
            var node = route[i];
            if (node.isReplenishHub()) {
                throw new InvalidPlan("Replenishment with transfers or PDP cargo on board is not supported.");
            }
            if (node.getSiteType() == SiteType.DEPOT) {
                throw new InvalidPlan("A transfer plan cannot carry a shipment through a depot stop.");
            }
        }
    }

    /** Matches each loaded shipment to its actual unload on the same route before linking transfers. */
    private static void indexOperations(Route route, Set<Node> orders, int compartments, Map<String, Transfer> transfers) {
        var aboard = new HashMap<String, Node>();
        for (int i = 1; i < route.nodes.length - 1; i++) {
            var node = route.nodes[i];
            if (node.isReplenishHub() && (route.hasTransfer || !aboard.isEmpty())) {
                throw new InvalidPlan("Replenishment with transfers or PDP cargo on board is not supported.");
            }
            if (node.getSiteType() == SiteType.DEPOT) {
                throw new InvalidPlan("A transfer plan cannot carry a shipment through a depot stop.");
            }
            if (!node.isServiceStop()) {
                continue;
            }

            checkShipmentOperation(node, aboard, compartments);
            if (node.getTransferId() != null) {
                addTransferOperation(route, node, transfers);
            } else if (!orders.remove(node)) {
                throw new InvalidPlan("Unknown or duplicate shipment endpoint " + node.getExternID() + ".");
            }
        }
        if (!aboard.isEmpty()) {
            throw new InvalidPlan("A route returns with undelivered cargo.");
        }
    }

    private static void checkShipmentOperation(Node node, Map<String, Node> aboard, int compartments) {
        var ship = node.getShipID();
        var type = node.getLoadType();
        if (ship == null || ship.isBlank() || (type != LoadType.PICKUP && type != LoadType.DELIVERY)) {
            throw new InvalidPlan("A load operation requires a shipment and a direction.");
        }
        checkQuantity(node, compartments);
        if (type == LoadType.PICKUP) {
            if (aboard.putIfAbsent(ship, node) != null) {
                throw new InvalidPlan("Shipment " + ship + " is already on board.");
            }
            return;
        }

        var load = aboard.remove(ship);
        if (load == null || !oppositeAmounts(load, node)) {
            throw new InvalidPlan("Shipment " + ship + " is not on board in the required quantity.");
        }
    }

    private static void checkQuantity(Node node, int compartments) {
        if (node.getDemand().length != compartments) {
            throw new InvalidPlan("Wrong number of compartments for shipment " + node.getShipID() + ".");
        }
        for (var amount : node.getDemand()) {
            if (!Float.isFinite(amount) || (node.getLoadType() == LoadType.PICKUP && amount < 0)
                    || (node.getLoadType() == LoadType.DELIVERY && amount > 0)) {
                throw new InvalidPlan("Invalid quantity for shipment " + node.getShipID() + ".");
            }
        }
    }

    private static boolean oppositeAmounts(Node load, Node unload) {
        var in = load.getDemand();
        var out = unload.getDemand();
        for (int i = 0; i < in.length; i++) {
            if (in[i] != -out[i]) {
                return false;
            }
        }
        return true;
    }

    private static void addTransferOperation(Route route, Node node, Map<String, Transfer> transfers) {
        var id = node.getTransferId();
        var t = transfers.computeIfAbsent(id, key -> new Transfer());
        if (node.getLoadType() == LoadType.PICKUP && t.load == null) {
            t.load = node;
            t.receiver = route;
        } else if (node.getLoadType() == LoadType.DELIVERY && t.unload == null) {
            t.unload = node;
            t.sender = route;
        } else {
            throw new InvalidPlan("Duplicate operation for transfer " + id + ".");
        }
    }

    /** Requires exactly one unload and load at the same indexed site, on different routes. */
    private static void checkTransferPairs(Node[] nodes, Map<String, Transfer> transfers) {
        if (transfers.isEmpty()) {
            throw new InvalidPlan("No transfer operations were supplied.");
        }
        for (var entry : transfers.entrySet()) {
            var t = entry.getValue();
            if (t.unload == null || t.load == null || t.sender == t.receiver || t.unload.getIdx() != t.load.getIdx()
                    || !t.unload.getShipID().equals(t.load.getShipID()) || !oppositeAmounts(t.load, t.unload)) {
                throw new InvalidPlan("Unmatched transfer " + entry.getKey() + ".");
            }
            var idx = t.unload.getIdx();
            if (idx < 0 || idx >= nodes.length || nodes[idx].getHubType() != HubType.TRANSSHIPMENT
                    || nodes[idx].getTransshipmentProfile() != t.unload.getTransshipmentProfile()
                    || nodes[idx].getTransshipmentProfile() != t.load.getTransshipmentProfile()
                    || nodes[idx].getTransshipmentProfile().getNbrOfCompartments() != t.load.getDemand().length) {
                throw new InvalidPlan("Invalid hub for transfer " + entry.getKey() + ".");
            }
        }
    }

    /**
     * Visits the next stop of each ready route. A hub load becomes ready when its unload
     * finishes, so a route visiting another route's hub does not block its earlier stops.
     */
    private static void schedule(List<Route> routes, Map<String, Transfer> transfers, EvaluationService evaluator) {
        var ready = new ArrayDeque<Route>();
        for (var route : routes) {
            evaluator.initializeRoute(route.nodes, route.ctx, route.hasTransfer, route.transferEvents);
            addIfReady(ready, route, transfers);
        }

        while (!ready.isEmpty()) {
            var route = ready.removeFirst();
            advance(route, ready, transfers, evaluator);
        }

        for (var route : routes) {
            if (route.next() != null) {
                throw new InvalidPlan("Cyclic transfer dependencies prevent a route from continuing.");
            }
            checkRouteQuality(route);
        }
    }

    private static void addIfReady(ArrayDeque<Route> ready, Route route, Map<String, Transfer> transfers) {
        var next = route.next();
        if (next == null) {
            return;
        }
        if (next.getTransferId() != null && next.getLoadType() == LoadType.PICKUP
                && !transfers.get(next.getTransferId()).unloaded) {
            return;
        }
        ready.addLast(route);
    }

    private static void advance(Route route, ArrayDeque<Route> ready, Map<String, Transfer> transfers,
                                EvaluationService evaluator) {
        var node = route.next();
        var t = transfers.get(node.getTransferId());
        var release = Float.NEGATIVE_INFINITY;
        if (t != null && node.getLoadType() == LoadType.PICKUP) {
            release = t.unloadEnd + node.getTransshipmentProfile().getTransferDelay();
        }

        var start = evaluator.evaluateStop(route.quality, route.ctx, node, route.hasTransfer, release, route.transferEvents);
        route.pos++;
        if (t != null && node.getLoadType() == LoadType.DELIVERY) {
            t.unloaded = true;
            t.unloadEnd = route.ctx.getRouteVar()[Context.TIME];
            if (t.receiver.next() == t.load) {
                addIfReady(ready, t.receiver, transfers);
            }
        } else if (t != null) {
            t.loadStart = start;
        }
        addIfReady(ready, route, transfers);
    }

    private static void checkRouteQuality(Route route) {
        var ctx = route.ctx;
        // Check of block preset penalty after the last node.
        route.quality.addPenalty(ctx.checkPresetBlockCount(), Quality.PENALTY_REASON_PRESETTING);
        if (route.quality.getPenalty() > 0) {
            throw new InvalidPlan("Route " + (route.idx + 1) + " violates its route constraints.");
        }
    }

    /** Sweeps the half-open storage intervals, applying all events at the same time together. */
    private static void checkStorage(Node[] nodes, Collection<Transfer> transfers) {
        var storage = new HashMap<Node, TreeMap<Float, double[]>>();
        for (var t : transfers) {
            if (t.unloadEnd == t.loadStart) {
                continue;
            }
            var hub = nodes[t.unload.getIdx()];
            var changes = storage.computeIfAbsent(hub, k -> new TreeMap<>());
            var quantity = t.load.getDemand();
            addStockChange(changes, t.unloadEnd, quantity, 1);
            addStockChange(changes, t.loadStart, quantity, -1);
        }
        storage.forEach(TransferEvaluationService::checkHubCapacity);
    }

    private static void addStockChange(TreeMap<Float, double[]> changes, float time, float[] quantity, int sign) {
        var delta = changes.computeIfAbsent(time, k -> new double[quantity.length]);
        for (int i = 0; i < quantity.length; i++) {
            delta[i] += sign * quantity[i];
        }
    }

    private static void checkHubCapacity(Node hub, TreeMap<Float, double[]> changes) {
        var capacity = hub.getTransshipmentProfile().getStorageCapacity();
        var stock = new double[capacity.length];
        for (var change : changes.entrySet()) {
            for (int i = 0; i < stock.length; i++) {
                stock[i] += change.getValue()[i];
                if (stock[i] > capacity[i]) {
                    throw new InvalidPlan("Storage capacity exceeded at hub " + hub.getExternID()
                            + ", compartment " + (i + 1) + ", time " + change.getKey() + ".");
                }
            }
        }
    }

    /** Publishes the calculated route qualities only after the whole plan has passed. */
    private static void publishQualities(Solution solution, List<Route> routes) {
        int pos = 0;
        for (int i = 0; i < solution.getRoutes().length; i++) {
            if (pos < routes.size() && routes.get(pos).idx == i) {
                solution.setRouteQuality(i, routes.get(pos++).quality);
            } else {
                solution.setRouteQuality(i, new RouteQuality(i, null));
            }
        }
    }

    private static List<TransferRoutePlan> schedules(List<Route> routes, boolean captureTimes) {
        if (!captureTimes) {
            return List.of();
        }
        return routes.stream()
                .map(route -> new TransferRoutePlan(List.copyOf(route.transferEvents), (int) route.ctx.getNbrOfStops()))
                .toList();
    }

    static final class InvalidPlan extends RuntimeException {
        InvalidPlan(String reason) {
            super(reason);
        }
    }

    private static final class Route {
        final int idx;
        final Node[] nodes;
        final Context ctx;
        final RouteQuality quality;
        final List<TransferEvent> transferEvents;
        final boolean hasTransfer;
        int pos = 1;

        Route(int idx, Node[] nodes, Context ctx, boolean hasTransfer, boolean captureTimes) {
            this.idx = idx;
            this.hasTransfer = hasTransfer;
            this.nodes = nodes;
            this.ctx = ctx;
            ctx.getRouteVar()[Context.ROUTE_IDX] = idx - 1;
            quality = new RouteQuality(idx, null);
            if (captureTimes) {
                transferEvents = new ArrayList<>(this.nodes.length);
            } else {
                transferEvents = null;
            }
        }

        Node next() {
            if (pos == nodes.length) {
                return null;
            }
            return nodes[pos];
        }
    }

    private static final class Transfer {
        Node load;
        Node unload;
        Route sender;
        Route receiver;
        boolean unloaded;
        float unloadEnd;
        float loadStart;
    }
}
