package xf.xfvrp.opt.fleetmix;

import xf.xfvrp.base.XFVRPParameter;
import xf.xfvrp.base.metric.Metric;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.init.Input;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Uses one vehicle type; availability and depot limits still govern the selected routes. */
public final class NoFleetHeuristic extends MixedFleetHeuristicBase implements IMixedFleetHeuristic {
    @Override
    public List<Solution> execute(Input input, Metric metric, XFVRPParameter parameter,
                                  List<XFVRPOptBase> optimizers, StatusManager status) {
        var vehicle = input.vehicles()[0];
        var solution = planVehicle(input, input.nodes(), vehicle, metric, parameter, optimizers, status);
        if (!solution.hasTransfers()) {
            solution = selectRoutes(solution, vehicle);
        }
        var results = new ArrayList<Solution>();
        if (solution.isValid()) {
            results.add(solution);
        }
        appendUnplanned(results, getUnusedNodes(solution, Arrays.asList(input.nodes())));
        return results;
    }
}
