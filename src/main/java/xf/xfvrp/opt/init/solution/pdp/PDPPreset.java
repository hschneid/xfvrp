package xf.xfvrp.opt.init.solution.pdp;

import xf.xfvrp.base.HubType;
import xf.xfvrp.base.LoadType;
import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Checked PDP route templates and their original shipment assignments. */
record PDPPreset(List<List<Node>> routes, List<Shipment> shipments, Map<String, Integer> assignments) {

    private static final Pattern FORMAT = Pattern.compile("\\{\\s*\\([^(){}]+\\)(\\s*,\\s*\\([^(){}]+\\))*\\s*}");
    private static final Pattern BLOCK = Pattern.compile("\\(([^()]*)\\)");

    /** Checks route syntax, explicit assignments and complete PDP pairs before routes are built. */
    static PDPPreset parse(String text, Node[] nodes) {
        if (!FORMAT.matcher(text.strip()).matches()) {
            throw invalid("Invalid PDP preset syntax: " + text);
        }

        var byId = new HashMap<String, Node>();
        for (var node : nodes) {
            byId.put(node.getExternID(), node);
        }
        var routes = new ArrayList<List<Node>>();
        var assignments = new HashMap<String, Integer>();
        var blocks = BLOCK.matcher(text);
        while (blocks.find()) {
            routes.add(readRoute(blocks.group(1), byId, assignments, routes.size()));
        }
        return new PDPPreset(List.copyOf(routes), readShipments(nodes), Map.copyOf(assignments));
    }

    /** Returns the preset route of an endpoint, or null when the builder must assign it. */
    Integer routeOf(Node endpoint) {
        return assignments.get(endpoint.getExternID());
    }

    /** Returns whether the preset explicitly places any shipment on two different routes. */
    boolean hasTransfers() {
        return shipments.stream().anyMatch(shipment -> {
            var from = routeOf(shipment.pickup());
            var to = routeOf(shipment.delivery());
            return from != null && to != null && !from.equals(to);
        });
    }

    private static List<Node> readRoute(String block, Map<String, Node> byId, Map<String, Integer> assignments, int idx) {
        var route = new ArrayList<Node>();
        var tokens = block.split(",", -1);
        boolean hasCustomer = false;
        for (int i = 0; i < tokens.length; i++) {
            var id = tokens[i].trim();
            var node = byId.get(id);
            if (node == null) {
                throw invalid("Unknown node '" + id + "' in PDP preset.");
            }
            if (node.getSiteType() == SiteType.CUSTOMER) {
                if (assignments.putIfAbsent(id, idx) != null) {
                    throw invalid("Duplicate customer '" + id + "' in PDP preset.");
                }
                hasCustomer = true;
            } else if (node.getSiteType() == SiteType.DEPOT) {
                if (i != 0 && i != tokens.length - 1) {
                    throw invalid("A depot must be at the start or end of a PDP preset route.");
                }
            } else if (node.getHubType() != HubType.TRANSSHIPMENT) {
                throw invalid("Only transshipment hubs can be used as PDP preset markers: " + id + ".");
            }
            route.add(node);
        }
        if (!hasCustomer) {
            throw invalid("Each PDP preset route must contain at least one shipment endpoint.");
        }
        return List.copyOf(route);
    }

    private static List<Shipment> readShipments(Node[] nodes) {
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
        return ends.entrySet().stream().map(entry -> checkedShipment(entry.getKey(), entry.getValue())).toList();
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
    record Shipment(Node pickup, Node delivery) {}
}
