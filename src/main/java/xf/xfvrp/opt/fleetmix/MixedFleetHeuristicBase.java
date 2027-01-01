package xf.xfvrp.opt.fleetmix;

import xf.xfvrp.base.*;
import xf.xfvrp.base.metric.Metric;
import xf.xfvrp.base.monitor.StatusCode;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.XFVRPOptSplitter;
import xf.xfvrp.opt.init.Input;
import xf.xfvrp.opt.init.ModelBuilder;
import xf.xfvrp.opt.init.solution.InitialSolutionBuilder;
import xf.xfvrp.report.RouteReport;
import xf.xfvrp.report.build.ReportBuilder;

import java.util.*;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Shared planning helpers; only concrete fleet heuristics expose an execution interface. */
public abstract class MixedFleetHeuristicBase {

    protected Solution planVehicle(Input input, Node[] remaining, Vehicle vehicle, Metric metric,
                                   XFVRPParameter parameter, List<XFVRPOptBase> optimizers, StatusManager status) {
        var current = new Input(
                remaining,
                input.compartments(),
                input.vehicles(),
                input.preset(),
                input.pdp(),
                input.hasTransshipmentPoints()
        );
        var model = new ModelBuilder().build(current, vehicle, metric, parameter, status);
        return buildAndOptimize(model, !input.hasTransshipmentPoints(), optimizers, status);
    }

    protected Solution buildAndOptimize(XFVRPModel model, boolean splitting, List<XFVRPOptBase> optimizers,
                                        StatusManager status) {
        var solution = new InitialSolutionBuilder().build(model, status);
        if (solution == null || !solution.isValid()) {
            return solution;
        }
        var splitter = new XFVRPOptSplitter();
        for (var optimizer : optimizers) {
            status.fireMessage(StatusCode.RUNNING, "Optimization for algorithm " + optimizer.getClass().getSimpleName() + " started.");
            Solution before = null;
            if (optimizer.supportsTransshipments) {
                before = solution.copy();
            }
            if (splitting && model.getParameter().isRouteSplittingAllowed() && optimizer.isSplittable && !solution.hasTransfers()) {
                solution = splitter.execute(solution, model, status, optimizer);
            } else {
                solution = optimizer.execute(solution, model, status);
            }
            if (solution.hasTransfers() && !fitsFleet(solution)) {
                solution = before;
            }
        }
        return NormalizeSolutionService.normalizeRoute(solution);
    }

    protected boolean fitsFleet(Solution solution) {
        var model = solution.getModel();
        var vehicleCounts = new int[model.getVehicles().length];
        var depotCounts = new int[model.getNbrOfDepots()];
        for (var route : solution.getRoutes()) {
            if (route.length < 3 || Arrays.stream(route).noneMatch(Node::isServiceStop)) {
                continue;
            }
            var depot = route[0];
            var vehicle = model.getRouteVehicle(depot);
            var index = 0;
            if (model.hasFleet()) {
                index = vehicle.getIdx();
            }
            if (++vehicleCounts[index] > vehicle.getNbrOfAvailableVehicles()
                    || ++depotCounts[depot.getIdx()] > depot.getMaxNbrOfRoutes()) {
                return false;
            }
        }
        return true;
    }

    protected Solution selectRoutes(Solution source, Vehicle vehicle) {
        var report = new ReportBuilder().getReport(source);
        var originals = new IdentityHashMap<RouteReport, Node[]>();
        var next = 0;
        for (var route : source.getRoutes()) {
            if (Arrays.stream(route).anyMatch(Node::isServiceStop)) {
                originals.put(report.getRoutes().get(next++), route);
            }
        }
        var selected = new Solution(source.getModel());
        var counts = new int[source.getModel().getNbrOfDepots()];
        for (var route : new MixedFleetSelector().getBestRoutes(vehicle, report)) {
            var nodes = originals.get(route);
            var depot = nodes[0];
            if (counts[depot.getIdx()] >= depot.getMaxNbrOfRoutes()) {
                continue;
            }
            counts[depot.getIdx()]++;
            selected.addRoute(nodes);
        }
        return selected;
    }

    protected List<Node> getUnusedNodes(Solution solution, List<Node> input) {
        var served = new HashSet<String>();
        for (var route : solution.getRoutes()) {
            for (var stop : route) {
                if (stop.getSiteType() == SiteType.CUSTOMER) {
                    served.add(stop.getExternID());
                }
            }
        }
        var remaining = new ArrayList<Node>();
        for (var node : input) {
            if (!served.contains(node.getExternID())) {
                remaining.add(node.copy());
            }
        }
        return remaining;
    }

    protected void appendUnplanned(List<Solution> results, List<Node> remaining) {
        var unplanned = new Solution(null);
        for (var node : remaining) {
            if (node.getSiteType() != SiteType.CUSTOMER) {
                continue;
            }
            if (node.getInvalidReason() == InvalidReason.NONE) {
                node.setInvalidReason(InvalidReason.UNPLANNED);
            }
            unplanned.addUnplannedNode(node);
        }
        if (!unplanned.getUnplannedNodes().isEmpty()) {
            results.add(unplanned);
        }
    }

    protected boolean hasCustomers(List<Node> nodes) {
        for (var node : nodes) {
            if (node.getSiteType() == SiteType.CUSTOMER) {
                return true;
            }
        }
        return false;
    }
}
