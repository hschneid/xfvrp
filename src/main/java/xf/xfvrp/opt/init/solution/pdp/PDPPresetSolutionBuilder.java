package xf.xfvrp.opt.init.solution.pdp;

import xf.xfvrp.base.HubType;
import xf.xfvrp.base.LoadType;
import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.Util;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.evaluation.EvaluationService;
import xf.xfvrp.opt.init.check.pdp.PDPCheckService;
import xf.xfvrp.opt.init.solution.pdp.PDPPreset.Shipment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Completes preset routes without moving customer stops between routes or optimizing their sequence. */
public final class PDPPresetSolutionBuilder {

    /** Reads the preset from the model and returns the first jointly feasible completion. */
    public Solution build(XFVRPModel model) {
        var preset = PDPPreset.parse(model.getParameter().getPredefinedSolutionString(), model.getNodes());
        if (preset.hasTransfers() && model.getNbrOfDepots() != 1) {
            throw invalid("A transfer preset requires one depot and one vehicle type.");
        }
        var evaluator = new EvaluationService();
        var routes = completeRoutes(model, preset, evaluator);
        checkRouteLimits(model, routes);
        var choices = transferChoices(model, preset, routes);
        var selected = new int[choices.size()];
        String rejection;
        do {
            var solution = materialize(model, routes, choices, selected);
            if (solution.hasTransfers()) {
                var result = evaluator.evaluateTransferPlan(solution, false);
                if (result.isFeasible()) {
                    return solution;
                }
                rejection = result.rejection();
            } else {
                if (evaluator.check(solution).getPenalty() == 0) {
                    return solution;
                }
                rejection = "The completed direct routes violate their route constraints.";
            }
        } while (advanceSelection(choices, selected));
        throw invalid(rejection);
    }

    /** Counts only real routes, before the normalization step creates empty templates. */
    private void checkRouteLimits(XFVRPModel model, List<List<Node>> routes) {
        if (routes.size() > model.getVehicle().getNbrOfAvailableVehicles()) {
            throw invalid("Not enough vehicles for the completed routes.");
        }
        var counts = new int[model.getNbrOfDepots()];
        for (var route : routes) {
            var depot = route.getFirst();
            if (++counts[depot.getIdx()] > depot.getMaxNbrOfRoutes()) {
                throw invalid("Route limit exceeded at depot " + depot.getExternID() + ".");
            }
        }
    }

    /** Adds missing endpoints in preset order and gives untouched shipments their own direct routes. */
    private List<List<Node>> completeRoutes(XFVRPModel model, PDPPreset preset, EvaluationService evaluator) {
        var shipments = new HashMap<String, Shipment>();
        var depots = new HashMap<String, Node>();
        for (var shipment : preset.shipments()) {
            var id = shipment.pickup().getShipID();
            shipments.put(id, shipment);
            depots.put(id, directDepot(model, shipment, evaluator));
        }

        var routes = new ArrayList<List<Node>>();
        for (var stops : preset.routes()) {
            var start = stops.getFirst();
            if (start.getSiteType() != SiteType.DEPOT) {
                start = model.getNodes()[0];
            }
            var end = stops.getLast();
            if (end.getSiteType() != SiteType.DEPOT) {
                end = start;
            }
            var route = new ArrayList<Node>();
            route.add(start);
            addMissingEndpoints(route, stops, shipments, preset, LoadType.DELIVERY);
            for (var stop : stops) {
                if (stop.getSiteType() != SiteType.DEPOT) {
                    route.add(stop);
                }
            }
            addMissingEndpoints(route, stops, shipments, preset, LoadType.PICKUP);
            route.add(end);
            routes.add(route);
        }

        for (var shipment : preset.shipments()) {
            var from = preset.routeOf(shipment.pickup());
            var to = preset.routeOf(shipment.delivery());
            if (from == null && to == null) {
                var depot = depots.get(shipment.pickup().getShipID());
                routes.add(List.of(depot, shipment.pickup(), shipment.delivery(), depot));
            } else if (from != null && from.equals(to)) {
                var route = routes.get(from);
                if (route.indexOf(shipment.pickup()) > route.indexOf(shipment.delivery())) {
                    throw invalid("Delivery precedes pickup for shipment " + shipment.pickup().getShipID() + ".");
                }
            }
        }
        return routes;
    }

    private void addMissingEndpoints(List<Node> route, List<Node> stops, Map<String, Shipment> shipments,
                                     PDPPreset preset, LoadType given) {
        for (var stop : stops) {
            if (stop.getSiteType() != SiteType.CUSTOMER || stop.getLoadType() != given) {
                continue;
            }
            var shipment = shipments.get(stop.getShipID());
            var other = shipment.pickup();
            if (given == LoadType.PICKUP) {
                other = shipment.delivery();
            }
            if (preset.routeOf(other) == null) {
                route.add(other);
            }
        }
    }

    /** Checks the trivial transport independently of any preset split or hub choice. */
    private Node directDepot(XFVRPModel model, Shipment shipment, EvaluationService evaluator) {
        var pickup = shipment.pickup();
        var delivery = shipment.delivery();
        var check = new PDPCheckService();
        for (int i = 0; i < model.getNbrOfDepots(); i++) {
            var depot = model.getNodes()[i];
            if (check.checkDirect(model, depot, pickup, delivery, evaluator)) {
                return depot;
            }
        }
        throw invalid("Shipment " + pickup.getShipID() + " cannot be transported directly.");
    }

    /** Lists the permitted hub choices in pickup order for explicitly split shipments. */
    private List<List<Choice>> transferChoices(XFVRPModel model, PDPPreset preset, List<List<Node>> routes) {
        var split = preset.shipments().stream().filter(shipment -> {
            var from = preset.routeOf(shipment.pickup());
            var to = preset.routeOf(shipment.delivery());
            return from != null && to != null && !from.equals(to);
        }).sorted(Comparator.comparingInt((Shipment s) -> preset.routeOf(s.pickup()))
                .thenComparingInt(s -> routes.get(preset.routeOf(s.pickup())).indexOf(s.pickup()))).toList();
        return split.stream().map(shipment -> choicesFor(model, preset, routes, shipment)).toList();
    }

    private List<Choice> choicesFor(XFVRPModel model, PDPPreset preset, List<List<Node>> routes, Shipment shipment) {
        var from = preset.routeOf(shipment.pickup());
        var to = preset.routeOf(shipment.delivery());
        var pickup = routes.get(from).indexOf(shipment.pickup());
        var delivery = routes.get(to).indexOf(shipment.delivery());
        var sender = markers(routes.get(from), pickup + 1, routes.get(from).size() - 1);
        var receiver = markers(routes.get(to), 1, delivery);
        var hubs = rankHubs(model, shipment, sender, receiver);
        if (hubs.isEmpty()) {
            throw invalid("No transshipment hub is available for shipment " + shipment.pickup().getShipID() + ".");
        }

        var id = shipment.pickup().getShipID();
        var choices = new ArrayList<Choice>();
        for (var hub : hubs) {
            var unload = placement(from, sender.positions().get(hub), pickup + 1, pickup,
                    hub.createTransferOperation(id, shipment.delivery()));
            var load = placement(to, receiver.positions().get(hub), delivery, delivery,
                    hub.createTransferOperation(id, shipment.pickup()));
            choices.add(new Choice(unload, load));
        }
        return choices;
    }

    /** Records all named hubs and their first usable marker on the shipment's side of the route. */
    private Markers markers(List<Node> route, int from, int to) {
        var hubs = new LinkedHashSet<Node>();
        var positions = new LinkedHashMap<Node, Integer>();
        for (int i = 1; i < route.size() - 1; i++) {
            var node = route.get(i);
            if (node.getHubType() == HubType.TRANSSHIPMENT) {
                hubs.add(node);
                if (i >= from && i < to) {
                    positions.putIfAbsent(node, i);
                }
            }
        }
        return new Markers(hubs, positions);
    }

    /** Keeps the chosen preset priority group; free hub selection is only for routes without markers. */
    private List<Node> rankHubs(XFVRPModel model, Shipment shipment, Markers sender, Markers receiver) {
        var common = new LinkedHashSet<>(sender.hubs());
        common.retainAll(receiver.hubs());
        if (!common.isEmpty()) {
            var ranked = new LinkedHashSet<Node>();
            for (var hub : sender.positions().keySet()) {
                if (receiver.positions().containsKey(hub)) {
                    ranked.add(hub);
                }
            }
            ranked.addAll(common);
            return List.copyOf(ranked);
        }
        if (!sender.hubs().isEmpty()) {
            return List.copyOf(sender.hubs());
        }
        if (!receiver.hubs().isEmpty()) {
            return List.copyOf(receiver.hubs());
        }
        return Arrays.stream(model.getNodes()).filter(node -> node.getHubType() == HubType.TRANSSHIPMENT)
                .sorted(Comparator.comparingDouble((Node hub) -> model.getDistance(shipment.pickup(), hub)
                        + model.getDistance(hub, shipment.delivery())).thenComparing(Node::getExternID))
                .toList();
    }

    private Placement placement(int route, Integer marker, int gap, int endpoint, Node operation) {
        if (marker != null) {
            return new Placement(new Visit(route, marker, true), endpoint, operation);
        }
        return new Placement(new Visit(route, gap, false), endpoint, operation);
    }

    /** Creates new route arrays without mutating the templates or previously checked candidates. */
    private Solution materialize(XFVRPModel model, List<List<Node>> routes, List<List<Choice>> choices, int[] selected) {
        var visits = new HashMap<Visit, List<Placement>>();
        for (int i = 0; i < selected.length; i++) {
            var choice = choices.get(i).get(selected[i]);
            addVisit(visits, choice.unload());
            addVisit(visits, choice.load());
        }

        var sol = new Solution(model);
        for (int i = 0; i < routes.size(); i++) {
            sol.addRoute(materializeRoute(i, routes.get(i), visits));
        }
        return sol;
    }

    private void addVisit(Map<Visit, List<Placement>> visits, Placement placement) {
        visits.computeIfAbsent(placement.visit(), key -> new ArrayList<>()).add(placement);
    }

    private Node[] materializeRoute(int idx, List<Node> template, Map<Visit, List<Placement>> visits) {
        var route = new ArrayList<Node>();
        for (int i = 0; i < template.size(); i++) {
            appendOperations(route, visits.get(new Visit(idx, i, false)));
            var node = template.get(i);
            if (node.getSiteType() == SiteType.DEPOT) {
                route.add(Util.createIdNode(node, idx));
            } else if (node.getSiteType() == SiteType.CUSTOMER) {
                route.add(node);
            } else {
                appendOperations(route, visits.get(new Visit(idx, i, true)));
            }
        }
        return route.toArray(Node[]::new);
    }

    /** Groups operations at a visit and puts unloads before loads, ordered by their customer stop. */
    private void appendOperations(List<Node> route, List<Placement> placements) {
        if (placements == null) {
            return;
        }
        var byHub = new LinkedHashMap<Integer, List<Placement>>();
        for (var p : placements) {
            byHub.computeIfAbsent(p.operation().getIdx(), key -> new ArrayList<>()).add(p);
        }
        for (var group : byHub.values()) {
            group.sort(Comparator.comparing((Placement p) -> p.operation().getLoadType() == LoadType.PICKUP)
                    .thenComparingInt(Placement::endpoint));
            for (var p : group) {
                route.add(p.operation());
            }
        }
    }

    /** Advances to the next combination without considering lower-priority hub groups. */
    private boolean advanceSelection(List<List<Choice>> choices, int[] selected) {
        for (int i = selected.length - 1; i >= 0; i--) {
            selected[i]++;
            if (selected[i] < choices.get(i).size()) {
                return true;
            }
            selected[i] = 0;
        }
        return false;
    }

    private XFVRPException invalid(String message) {
        return new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, "Infeasible PDP preset: " + message);
    }

    private record Markers(LinkedHashSet<Node> hubs, Map<Node, Integer> positions) {}

    private record Visit(int route, int index, boolean marker) {}

    private record Placement(Visit visit, int endpoint, Node operation) {}

    private record Choice(Placement unload, Placement load) {}
}
