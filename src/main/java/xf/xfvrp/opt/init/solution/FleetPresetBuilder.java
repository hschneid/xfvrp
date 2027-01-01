package xf.xfvrp.opt.init.solution;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.Util;
import xf.xfvrp.base.Vehicle;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.base.preset.VehiclePriorityInitialiser;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.evaluation.EvaluationService;
import xf.xfvrp.opt.evaluation.FeasibilityAnalzer;
import xf.xfvrp.opt.evaluation.FeasibilityReport;

import java.util.List;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Applies fixed depot and vehicle assignments to completed VRP or PDP route drafts. */
public final class FleetPresetBuilder {

    private FleetPresetBuilder() {}

    /** Reserves named vehicles first, then assigns the remaining routes in order without a fleet search. */
    public static Solution assign(XFVRPModel model, List<Draft> drafts, EvaluationService evaluator) {
        return assign(model, drafts, evaluator, true);
    }

    /** Assigns ordinary route drafts greedily, leaving routes without an available suitable type unplanned. */
    public static Solution assignAvailable(XFVRPModel model, List<Draft> drafts, EvaluationService evaluator) {
        return assign(model, drafts, evaluator, false);
    }

    private static Solution assign(XFVRPModel model, List<Draft> drafts, EvaluationService evaluator, boolean strict) {
        var fleet = VehiclePriorityInitialiser.execute(model.getVehicles());
        var remaining = new int[fleet.length];
        for (var vehicle : fleet) {
            remaining[vehicle.getIdx()] = vehicle.getNbrOfAvailableVehicles();
        }
        var assigned = new Vehicle[drafts.size()];
        for (int i = 0; i < drafts.size(); i++) {
            var vehicle = drafts.get(i).vehicle();
            if (vehicle == null) {
                continue;
            }
            if (remaining[vehicle.getIdx()] <= 0) {
                throw invalid("Not enough vehicles of type '" + vehicle.getName() + "'.");
            }
            assigned[i] = vehicle;
            remaining[vehicle.getIdx()]--;
        }

        var solution = new Solution(model);
        var depotCounts = new int[model.getNbrOfDepots()];
        for (int i = 0; i < drafts.size(); i++) {
            var draft = drafts.get(i);
            var route = draft.route().clone();
            var vehicle = assigned[i];
            if (vehicle == null) {
                // Candidate depots change only the route ends, so the transfer flag remains valid.
                var feasibility = FeasibilityAnalzer.checkFeasibility(route);
                for (var type : fleet) {
                    if (remaining[type.getIdx()] <= 0 || !isAllowed(route, type)) {
                        continue;
                    }
                    if (fits(route, draft.chooseDepot(), model, type, depotCounts, evaluator, feasibility)) {
                        vehicle = type;
                        remaining[type.getIdx()]--;
                        break;
                    }
                }
                if (vehicle == null) {
                    if (strict) {
                        throw invalid("No available suitable vehicle for route " + (i + 1) + ".");
                    }
                    continue;
                }
            } else if (!isAllowed(route, vehicle)) {
                throw invalid("Vehicle '" + vehicle.getName() + "' is not allowed for route " + (i + 1) + ".");
            }

            var depot = route[0];
            if (depotCounts[depot.getIdx()] >= depot.getMaxNbrOfRoutes()) {
                if (strict) {
                    throw invalid("Route limit exceeded at depot " + depot.getExternID() + ".");
                }
                remaining[vehicle.getIdx()]++;
                continue;
            }
            depotCounts[depot.getIdx()]++;
            route[0] = depot.createRouteStart(i, vehicle);
            route[route.length - 1] = Util.createIdNode(route[route.length - 1], i);
            solution.addRoute(route);
        }
        return solution;
    }

    /** Keeps preset depots fixed; only newly generated routes may try another eligible depot. */
    private static boolean fits(Node[] route, boolean chooseDepot, XFVRPModel model, Vehicle vehicle, int[] counts,
                                EvaluationService evaluator, FeasibilityReport feasibility) {
        if (!chooseDepot) {
            return evaluator.isRouteLocallyFeasible(route, model, vehicle, feasibility);
        }
        var preferred = route[0];
        if (counts[preferred.getIdx()] < preferred.getMaxNbrOfRoutes()
                && evaluator.isRouteLocallyFeasible(route, model, vehicle, feasibility)) {
            return true;
        }
        for (int i = 0; i < model.getNbrOfDepots(); i++) {
            var depot = model.getNodes()[i];
            if (depot.getIdx() == preferred.getIdx() || counts[i] >= depot.getMaxNbrOfRoutes()) {
                continue;
            }
            route[0] = depot;
            route[route.length - 1] = depot;
            if (evaluator.isRouteLocallyFeasible(route, model, vehicle, feasibility)) {
                return true;
            }
        }
        route[0] = preferred;
        route[route.length - 1] = preferred;
        return false;
    }

    private static boolean isAllowed(Node[] route, Vehicle vehicle) {
        for (var stop : route) {
            var allowed = stop.getPresetBlockVehicleList();
            if (!allowed.isEmpty() && !allowed.contains(vehicle.getIdx())) {
                return false;
            }
        }
        return true;
    }

    private static XFVRPException invalid(String message) {
        return new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, "Infeasible fleet preset: " + message);
    }

    /** A completed route sequence and its optional vehicle assignment, before binding the start node. */
    public record Draft(Node[] route, Vehicle vehicle, boolean chooseDepot) {}
}
