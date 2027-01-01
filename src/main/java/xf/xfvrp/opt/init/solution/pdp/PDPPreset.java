package xf.xfvrp.opt.init.solution.pdp;

import xf.xfvrp.base.HubType;
import xf.xfvrp.base.LoadType;
import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.opt.init.precheck.CheckedPreset;

import java.util.*;
import java.util.stream.Collectors;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Checked PDP route templates and their original shipment assignments. */
public record PDPPreset(List<Route> blocks, List<List<Node>> routes, Map<String, Shipment> shipments,
                        Map<String, Integer> assignments, Set<String> explicitShipments) implements CheckedPreset {

    /** Validates the stops of already parsed route blocks without re-reading their heads. */
    public static PDPPreset parse(List<Route> blocks, Node[] nodes) {
        var byId = new HashMap<String, Node>();
        for (var node : nodes) {
            byId.put(node.getExternID(), node);
        }
        var shipments = readShipments(nodes);
        var routes = new ArrayList<List<Node>>();
        var assignments = new HashMap<String, Integer>();
        for (var block : blocks) {
            routes.add(readRoute(block.stops(), byId, shipments, assignments, routes.size()));
        }

        var explicit = routes.stream().flatMap(List::stream).filter(stop -> stop.getTransferId() != null)
                .map(Node::getShipID).collect(Collectors.toCollection(LinkedHashSet::new));
        var preset = new PDPPreset(blocks, List.copyOf(routes), shipments, Map.copyOf(assignments), Set.copyOf(explicit));
        for (var ship : explicit) {
            if (!preset.isSplit(shipments.get(ship))) {
                throw invalid("Explicit transfers require both endpoints of shipment " + ship + " on different preset routes.");
            }
        }
        if (!explicit.isEmpty()) {
            checkExplicitTransfers(routes);
        }
        for (var shipment : shipments.values()) {
            var from = preset.routeOf(shipment.pickup());
            if (from != null && from.equals(preset.routeOf(shipment.delivery()))) {
                var route = routes.get(from);
                if (route.indexOf(shipment.pickup()) > route.indexOf(shipment.delivery())) {
                    throw invalid("Delivery precedes pickup for shipment " + shipment.pickup().getShipID() + ".");
                }
            }
        }
        if (preset.hasTransfers() && Arrays.stream(nodes).noneMatch(node -> node.getHubType() == HubType.TRANSSHIPMENT)) {
            var shipment = shipments.values().stream().filter(preset::needsHubChoice).findFirst().orElseThrow();
            throw invalid("No transshipment hub is available for shipment " + shipment.pickup().getShipID() + ".");
        }
        return preset;
    }

    /** Checks the explicit pairs before a model or any inferred hub choices are required. */
    private static void checkExplicitTransfers(List<List<Node>> routes) {
        var loads = new LinkedHashMap<String, Integer>();
        var unloads = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < routes.size(); i++) {
            for (var stop : routes.get(i)) {
                var id = stop.getTransferId();
                if (id == null) {
                    continue;
                }
                var operations = unloads;
                if (stop.getLoadType() == LoadType.PICKUP) {
                    operations = loads;
                }
                if (operations.putIfAbsent(id, i) != null) {
                    throw invalid("Duplicate operation for transfer " + id + ".");
                }
            }
        }
        for (var entry : unloads.entrySet()) {
            var route = loads.get(entry.getKey());
            if (route == null || route.equals(entry.getValue())) {
                throw invalid("Unmatched transfer " + entry.getKey() + ".");
            }
        }
        for (var id : loads.keySet()) {
            if (!unloads.containsKey(id)) {
                throw invalid("Unmatched transfer " + id + ".");
            }
        }
    }

    /** Returns the preset route of an endpoint, or null when the builder must assign it. */
    Integer routeOf(Node endpoint) {
        return assignments.get(endpoint.getExternID());
    }

    @Override
    public Scope scope() {
        for (var block : blocks) {
            if (block.hasAssignments()) {
                return Scope.FLEET_PLAN;
            }
        }
        return Scope.SINGLE_PLAN;
    }

    /** Returns whether the preset explicitly places any shipment on two different routes. */
    @Override
    public boolean hasTransfers() {
        return shipments.values().stream().anyMatch(this::isSplit);
    }

    /** Only infer an unload/load pair when the preset does not supply operations for that shipment. */
    boolean needsHubChoice(Shipment shipment) {
        return isSplit(shipment) && !explicitShipments.contains(shipment.pickup().getShipID());
    }

    private boolean isSplit(Shipment shipment) {
        var from = routeOf(shipment.pickup());
        var to = routeOf(shipment.delivery());
        return from != null && to != null && !from.equals(to);
    }

    private static List<Node> readRoute(List<String> tokens, Map<String, Node> byId, Map<String, Shipment> shipments,
                                        Map<String, Integer> assignments, int idx) {
        var route = new ArrayList<Node>();
        boolean hasStop = false;
        for (int i = 0; i < tokens.size(); i++) {
            var id = tokens.get(i).trim();
            var node = byId.get(id);
            if (node == null) {
                node = readOperation(id, byId, shipments);
            }
            if (node.getSiteType() == SiteType.CUSTOMER) {
                if (assignments.putIfAbsent(id, idx) != null) {
                    throw invalid("Duplicate customer '" + id + "' in PDP preset.");
                }
            } else if (node.getSiteType() == SiteType.DEPOT) {
                if (i != 0 && i != tokens.size() - 1) {
                    throw invalid("A depot must be at the start or end of a PDP preset route.");
                }
            } else if (node.getHubType() != HubType.TRANSSHIPMENT) {
                throw invalid("Only transshipment hubs can be used as PDP preset markers: " + id + ".");
            }
            hasStop = hasStop || node.isServiceStop();
            route.add(node);
        }
        if (!hasStop) {
            throw invalid("Each PDP preset route must contain at least one shipment endpoint or explicit transfer operation.");
        }
        return List.copyOf(route);
    }

    /** Resolves an explicit HUB:LOAD:SHIPMENT or HUB:UNLOAD:SHIPMENT operation. */
    private static Node readOperation(String token, Map<String, Node> byId, Map<String, Shipment> shipments) {
        var parts = token.split(":", 3);
        if (parts.length != 3 || parts[0].isBlank() || (!parts[1].equals("LOAD") && !parts[1].equals("UNLOAD"))) {
            throw invalid("Unknown node '" + token + "' in PDP preset.");
        }
        var hub = byId.get(parts[0]);
        if (hub == null || hub.getHubType() != HubType.TRANSSHIPMENT) {
            throw invalid("Unknown transshipment hub '" + parts[0] + "' in PDP preset operation.");
        }
        var ship = parts[2];
        var shipment = shipments.get(ship);
        if (shipment == null) {
            throw invalid("Unknown shipment '" + ship + "' in PDP preset operation.");
        }

        // One pair per hub and shipment. Prefix the key if it is already reserved by an inferred transfer.
        var id = hub.getExternID() + ":" + ship;
        while (shipments.containsKey(id)) {
            id = ":" + id;
        }
        if (parts[1].equals("LOAD")) {
            return hub.createTransferOperation(id, shipment.pickup());
        }
        return hub.createTransferOperation(id, shipment.delivery());
    }

    private static Map<String, Shipment> readShipments(Node[] nodes) {
        var ends = new LinkedHashMap<String, Node[]>();
        for (var node : nodes) {
            if (node.getSiteType() != SiteType.CUSTOMER) {
                continue;
            }
            var id = node.getShipID();
            if (id == null || id.isBlank()) {
                throw invalid("Missing shipment ID for PDP endpoint " + node.getExternID() + ".");
            }
            var pair = ends.computeIfAbsent(id, key -> new Node[2]);
            if (node.getLoadType() == LoadType.PICKUP && pair[0] == null) {
                pair[0] = node;
            } else if (node.getLoadType() == LoadType.DELIVERY && pair[1] == null) {
                pair[1] = node;
            } else {
                throw invalid("Shipment " + id + " requires one pickup and one delivery.");
            }
        }
        var shipments = new LinkedHashMap<String, Shipment>();
        ends.forEach((id, pair) -> shipments.put(id, checkedShipment(id, pair)));
        return Collections.unmodifiableMap(shipments);
    }

    /** Checks signed quantities in every compartment, not just the first nonempty compartment. */
    private static Shipment checkedShipment(String id, Node[] pair) {
        if (pair[0] == null || pair[1] == null) {
            throw invalid("Shipment " + id + " requires one pickup and one delivery.");
        }
        var load = pair[0].getDemand();
        var unload = pair[1].getDemand();
        if (load.length != unload.length) {
            throw invalid("Inconsistent pickup and delivery quantities for shipment " + id + ".");
        }
        for (int i = 0; i < load.length; i++) {
            if (!Float.isFinite(load[i]) || load[i] < 0 || load[i] != -unload[i]) {
                throw invalid("Inconsistent pickup and delivery quantities for shipment " + id + ".");
            }
        }
        return new Shipment(pair[0], pair[1]);
    }

    private static XFVRPException invalid(String message) {
        return new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, message);
    }

    /** The original pickup and delivery nodes of one unbroken shipment. */
    public record Shipment(Node pickup, Node delivery) {}
}
