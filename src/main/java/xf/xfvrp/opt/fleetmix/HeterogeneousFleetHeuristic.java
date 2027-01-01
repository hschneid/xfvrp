package xf.xfvrp.opt.fleetmix;

import xf.xfvrp.base.XFVRPParameter;
import xf.xfvrp.base.metric.Metric;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.init.Input;
import xf.xfvrp.opt.init.ModelBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Builds and optimizes one shared, vehicle-bound fleet plan without route splitting. */
public final class HeterogeneousFleetHeuristic extends MixedFleetHeuristicBase implements IMixedFleetHeuristic {
    @Override
    public List<Solution> execute(Input input, Metric metric, XFVRPParameter parameter,
                                  List<XFVRPOptBase> optimizers, StatusManager status) {
        var model = new ModelBuilder().buildFleet(input, metric, parameter, status);
        var solution = buildAndOptimize(model, false, optimizers, status);
        var results = new ArrayList<Solution>();
        results.add(solution);
        var remaining = getUnusedNodes(solution, Arrays.asList(input.nodes()));
        appendUnplanned(results, remaining);
        return results;
    }
}
