package xf.xfvrp.opt.init.solution.pdp;

import xf.xfvrp.base.*;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.evaluation.EvaluationService;
import xf.xfvrp.opt.init.check.pdp.PDPCheckService;
import xf.xfvrp.opt.init.solution.pdp.PDPPreset.Shipment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class PDPInitialSolutionBuilder {

    /** Creates initial routes for customer shipment pairs, completing a model preset when present. */
    public Solution build(XFVRPModel model) {
        if (model.getParameter().getPredefinedSolutionString() != null) {
            return new PDPPresetSolutionBuilder().build(model);
        }
        return buildOrdinary(model);
    }

    /** Creates the default direct routes when no route order was supplied. */
    public Solution buildOrdinary(XFVRPModel model) {
        Map<Integer, Node[]> shipments = getValidNodes(model);

        Solution solution = buildSolution(shipments, model);

        return NormalizeSolutionService.normalizeRoute(solution);
    }

    /** Adds missing endpoints and direct routes, then checks the coupled plan with all shipments present. */
    public Solution complete(XFVRPModel model, PDPPresetSolutionBuilder.Plan plan) {
        var preset = plan.preset();
        var evaluator = new EvaluationService();
        var routes = new ArrayList<List<Node>>();
        for (var template : plan.routes()) {
            var route = new ArrayList<Node>();
            route.add(template.getFirst());
            addMissingEndpoints(route, template, preset, LoadType.DELIVERY);
            route.addAll(template.subList(1, template.size() - 1));
            addMissingEndpoints(route, template, preset, LoadType.PICKUP);
            route.add(template.getLast());
            routes.add(route);
        }

        for (var shipment : preset.shipments().values()) {
            var pickup = shipment.pickup();
            var delivery = shipment.delivery();
            if (model.hasFleet() && preset.explicitShipments().contains(pickup.getShipID())) {
                continue;
            }
            var depot = directDepot(model, shipment, evaluator);
            if (preset.routeOf(pickup) == null && preset.routeOf(delivery) == null) {
                routes.add(List.of(depot, pickup, delivery, depot));
            }
        }
        return new PDPPresetSolutionBuilder().finish(model, preset, routes, evaluator);
    }

    /** Adds the missing counterpart of each endpoint on this route, in stop order. */
    private void addMissingEndpoints(List<Node> route, List<Node> stops, PDPPreset preset, LoadType given) {
        for (var stop : stops) {
            if (stop.getSiteType() != SiteType.CUSTOMER || stop.getLoadType() != given) {
                continue;
            }
            var shipment = preset.shipments().get(stop.getShipID());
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
        for (var vehicle : model.getVehicles()) {
            for (int i = 0; i < model.getNbrOfDepots(); i++) {
                var depot = model.getNodes()[i];
                if (check.checkDirect(model, vehicle, depot, pickup, delivery, evaluator)) {
                    return depot;
                }
            }
        }
        throw new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT,
                "Infeasible PDP preset: Shipment " + pickup.getShipID() + " cannot be transported directly.");
    }

    private Solution buildSolution(Map<Integer, Node[]> shipments, XFVRPModel model) {
        Node[] nodes = model.getNodes();
        if (nodes.length == 0) {
            return new Solution(model);
        }

        int[] depotIdx = new int[]{0};
        int[] maxIdx = new int[]{0};

        Solution solution = new Solution(model);

        PDPCheckService checkService = new PDPCheckService();
        shipments.values().forEach(shipment -> {
            if (!checkService.check(model, shipment)) {
                return;
            }

            // Create a trivial route with a depot, pickup and delivery.
            solution.addRoute(new Node[]{
                    Util.createIdNode(nodes[depotIdx[0]], maxIdx[0]++),
                    shipment[0],
                    shipment[1],
                    Util.createIdNode(nodes[depotIdx[0]], maxIdx[0]++)
            });

            depotIdx[0] = ((depotIdx[0] + 1) % model.getNbrOfDepots());
        });
        return solution;
    }

    private Map<Integer, Node[]> getValidNodes(XFVRPModel model) {
        // Collect pairs of nodes of pickup and delivery (i.e. shipments)
        return Arrays.stream(model.getCustomerNodes())
                .collect(Collectors.groupingBy(Node::getShipmentIdx))
                .values()
                .stream()
                .filter(list -> list.size() == 2)
                .map(list -> {
                    Node[] pair = new Node[2];

                    pair[0] = (list.get(0).getDemand()[0] > 0) ? list.get(0) : list.get(1);
                    pair[1] = (list.get(0).getDemand()[0] < 0) ? list.get(0) : list.get(1);

                    return pair;
                })
                .collect(Collectors.toMap(k -> k[0].getShipmentIdx(), v -> v, (v1, v2) -> v1));
    }
}
