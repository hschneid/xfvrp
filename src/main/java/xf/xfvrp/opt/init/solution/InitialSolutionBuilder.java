package xf.xfvrp.opt.init.solution;

import xf.xfvrp.base.LoadType;
import xf.xfvrp.base.Node;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.evaluation.EvaluationService;
import xf.xfvrp.opt.init.precheck.CheckedPreset;
import xf.xfvrp.opt.init.solution.vrp.VRPInitialSolutionBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 * <p>
 * <p>
 * Creates a trivial solution out of the model.
 * <p>
 * The solution must be feasible/valid, but no optimization is
 * applied.
 *
 * @author hschneid
 */
public class InitialSolutionBuilder {

    /** Builds the initial plan from the model and its checked initialization data. */
    public Solution build(XFVRPModel model, StatusManager status) {
        if (model.hasFleet() && model.getPresets() == null) {
            return buildFleet(model);
        }
        return build(model, status, model.getPresets());
    }

    private Solution buildFleet(XFVRPModel model) {
        var drafts = new ArrayList<FleetPresetBuilder.Draft>();
        if (model.getParameter().isWithPDP()) {
            var pairs = new LinkedHashMap<String, Node[]>();
            for (var node : model.getCustomerNodes()) {
                var pair = pairs.computeIfAbsent(node.getShipID(), key -> new Node[2]);
                var index = 0;
                if (node.getLoadType() == LoadType.DELIVERY) {
                    index = 1;
                }
                pair[index] = node;
            }
            var depot = model.getNodes()[0];
            for (var pair : pairs.values()) {
                drafts.add(new FleetPresetBuilder.Draft(new Node[]{depot, pair[0], pair[1], depot}, null, true));
            }
        } else {
            var routes = new VRPInitialSolutionBuilder().generateSolution(Arrays.asList(model.getCustomerNodes()), model);
            for (var route : routes.getRoutes()) {
                if (route.length > 2) {
                    drafts.add(new FleetPresetBuilder.Draft(route, null, true));
                }
            }
        }
        return FleetPresetBuilder.assignAvailable(model, drafts, new EvaluationService());
    }

    /** Builds the initial solution using the preset checked before model construction, if present. */
    private Solution build(XFVRPModel model, StatusManager status, CheckedPreset preset) {
        var routes = new PresetBuilder().build(model, status, preset);
        return new DefaultSolutionBuilder().build(model, status, routes);
    }
}
