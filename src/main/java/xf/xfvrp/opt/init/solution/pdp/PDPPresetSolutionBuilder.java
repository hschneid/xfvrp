package xf.xfvrp.opt.init.solution.pdp;

import xf.xfvrp.base.*;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.base.metric.InternalMetric;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.evaluation.EvaluationService;
import xf.xfvrp.opt.init.precheck.CheckedPreset.Route;
import xf.xfvrp.opt.init.precheck.CheckedPreset.Scope;
import xf.xfvrp.opt.init.precheck.PresetPreCheck;
import xf.xfvrp.opt.init.solution.FleetPresetBuilder;
import xf.xfvrp.opt.init.solution.PresetRoutes;
import xf.xfvrp.opt.init.solution.pdp.PDPPreset.Shipment;

import java.util.*;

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
        var routes = new PresetPreCheck().readRoutes(model.getParameter().getPredefinedSolutionString(), true,
                model.getNodes(), model.getVehicles());
        return new PDPInitialSolutionBuilder().complete(model, apply(model, PDPPreset.parse(routes, model.getNodes())));
    }

    /** Applies the preset's stops and depot assignments, leaving all omitted endpoints to the default builder. */
    public Plan apply(XFVRPModel model, PDPPreset preset) {
        if (preset.scope() == Scope.FLEET_PLAN && !model.hasFleet()) {
            throw invalid("A preset with route assignments requires the full fleet model.");
        }
        if (!model.hasFleet() && preset.hasTransfers() && model.getNbrOfDepots() != 1) {
            throw invalid("A transfer preset requires one depot and one vehicle type.");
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
            var block = preset.blocks().get(routes.size());
            if (block.hasAssignments()) {
                start = model.getNodes()[0];
                if (block.depot() != null) {
                    start = block.depot();
                }
                end = start;
            }
            var route = new ArrayList<Node>();
            route.add(start);
            for (var stop : stops) {
                if (stop.getSiteType() != SiteType.DEPOT) {
                    route.add(stop);
                }
            }
            route.add(end);
            routes.add(route);
        }

        return new Plan(preset, routes);
    }

    /** Picks the first jointly feasible hub combination after the default builder filled in the open shipments. */
    Solution finish(XFVRPModel model, PDPPreset preset, List<List<Node>> routes, EvaluationService evaluator) {
        if (!model.hasFleet() && preset.hasTransfers()) {
            checkRouteLimits(model, routes);
        }
        var choices = transferChoices(model, preset, routes, preset.blocks());
        var selected = new int[choices.size()];
        String rejection;
        do {
            Solution solution;
            try {
                solution = materialize(model, routes, preset.blocks(), choices, selected, evaluator);
            } catch (XFVRPException e) {
                if (choices.isEmpty() || e.getType() != XFVRPExceptionType.ILLEGAL_INPUT) {
                    throw e;
                }
                rejection = e.getMessage();
                continue;
            }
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

    /** Lists hub choices in pickup order for split shipments without fixed operations. */
    private List<List<Choice>> transferChoices(XFVRPModel model, PDPPreset preset, List<List<Node>> routes, List<Route> blocks) {
        var split = preset.shipments().values().stream().filter(preset::needsHubChoice)
                .sorted(Comparator.comparingInt((Shipment s) -> preset.routeOf(s.pickup()))
                        .thenComparingInt(s -> routes.get(preset.routeOf(s.pickup())).indexOf(s.pickup()))).toList();
        return split.stream().map(shipment -> choicesFor(model, preset, routes, shipment, blocks)).toList();
    }

    private List<Choice> choicesFor(XFVRPModel model, PDPPreset preset, List<List<Node>> routes, Shipment shipment,
                                    List<Route> blocks) {
        var from = preset.routeOf(shipment.pickup());
        var to = preset.routeOf(shipment.delivery());
        var pickup = routes.get(from).indexOf(shipment.pickup());
        var delivery = routes.get(to).indexOf(shipment.delivery());
        var sender = markers(routes.get(from), pickup + 1, routes.get(from).size() - 1);
        var receiver = markers(routes.get(to), 1, delivery);
        var hubs = rankHubs(model.getNodes(), metric(model, blocks.get(from)), metric(model, blocks.get(to)), shipment, sender, receiver);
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

    private InternalMetric metric(XFVRPModel model, Route route) {
        if (route.vehicle() != null) {
            return model.getMetric(route.vehicle());
        }
        return model.getMetric(model.getVehicle());
    }

    /** Records bare hub markers and their first usable position on the shipment's side of the route. */
    private Markers markers(List<Node> route, int from, int to) {
        var hubs = new LinkedHashSet<Node>();
        var positions = new LinkedHashMap<Node, Integer>();
        for (int i = 1; i < route.size() - 1; i++) {
            var node = route.get(i);
            if (node.getHubType() == HubType.TRANSSHIPMENT && node.getTransferId() == null) {
                hubs.add(node);
                if (i >= from && i < to) {
                    positions.putIfAbsent(node, i);
                }
            }
        }
        return new Markers(hubs, positions);
    }

    /** Keeps the chosen preset priority group; free hub selection is only for routes without markers. */
    private List<Node> rankHubs(Node[] nodes, InternalMetric pickupMetric, InternalMetric deliveryMetric, Shipment shipment,
                                Markers sender, Markers receiver) {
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
        return Arrays.stream(nodes).filter(node -> node.getHubType() == HubType.TRANSSHIPMENT)
                .sorted(Comparator.comparingDouble((Node hub) -> pickupMetric.getDistance(shipment.pickup(), hub)
                        + deliveryMetric.getDistance(hub, shipment.delivery())).thenComparing(Node::getExternID))
                .toList();
    }

    private Placement placement(int route, Integer marker, int gap, int endpoint, Node operation) {
        if (marker != null) {
            return new Placement(new Visit(route, marker, true), endpoint, operation);
        }
        return new Placement(new Visit(route, gap, false), endpoint, operation);
    }

    /** Creates new route arrays without mutating the templates or previously checked candidates. */
    private Solution materialize(XFVRPModel model, List<List<Node>> routes, List<Route> blocks,
                                 List<List<Choice>> choices, int[] selected, EvaluationService evaluator) {
        var visits = new HashMap<Visit, List<Placement>>();
        for (int i = 0; i < selected.length; i++) {
            var choice = choices.get(i).get(selected[i]);
            addVisit(visits, choice.unload());
            addVisit(visits, choice.load());
        }

        if (model.hasFleet()) {
            var drafts = new ArrayList<FleetPresetBuilder.Draft>();
            for (int i = 0; i < routes.size(); i++) {
                Vehicle vehicle = null;
                if (i < blocks.size()) {
                    vehicle = blocks.get(i).vehicle();
                }
                drafts.add(new FleetPresetBuilder.Draft(materializeRoute(i, routes.get(i), visits), vehicle, i >= blocks.size()));
            }
            return FleetPresetBuilder.assign(model, drafts, evaluator);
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
            } else if (node.isServiceStop()) {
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

    /** Explicit route templates, still missing the endpoints and shipments omitted from the preset. */
    public record Plan(PDPPreset preset, List<List<Node>> routes) implements PresetRoutes {}
}
