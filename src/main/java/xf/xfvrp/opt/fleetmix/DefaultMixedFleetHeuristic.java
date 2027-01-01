package xf.xfvrp.opt.fleetmix;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.XFVRPParameter;
import xf.xfvrp.base.metric.Metric;
import xf.xfvrp.base.monitor.StatusCode;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.base.preset.VehiclePriorityInitialiser;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.init.Input;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Greedily plans remaining orders in vehicle priority order. */
public final class DefaultMixedFleetHeuristic extends MixedFleetHeuristicBase implements IMixedFleetHeuristic {
    @Override
    public List<Solution> execute(Input input, Metric metric, XFVRPParameter parameter,
                                  List<XFVRPOptBase> optimizers, StatusManager status) {
        List<Node> remaining = Arrays.asList(input.nodes());
        var results = new ArrayList<Solution>();
        for (var vehicle : VehiclePriorityInitialiser.execute(input.vehicles())) {
            status.fireMessage(StatusCode.RUNNING, "Run with vehicle " + vehicle.getName() + " started.");
            var solution = planVehicle(input, remaining.toArray(Node[]::new), vehicle, metric, parameter, optimizers, status);
            if (solution.hasTransfers()) {
                results.add(solution);
                remaining = getUnusedNodes(solution, remaining);
                break;
            }
            var selected = selectRoutes(solution, vehicle);
            if (selected.isValid()) {
                results.add(selected);
                remaining = getUnusedNodes(selected, remaining);
            }
            if (!hasCustomers(remaining)) {
                break;
            }
        }
        appendUnplanned(results, remaining);
        return results;
    }
}
