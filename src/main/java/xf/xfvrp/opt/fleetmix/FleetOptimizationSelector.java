package xf.xfvrp.opt.fleetmix;

import xf.xfvrp.base.XFVRPParameter;
import xf.xfvrp.opt.init.Input;

/** Selects fleet planning from checked input facts, never from preset syntax. */
public final class FleetOptimizationSelector {
    /** Returns the heuristic responsible for this planning run. */
    public IMixedFleetHeuristic select(Input input, XFVRPParameter parameter) {
        if (usesHeterogeneousFleet(input, parameter)) {
            return new HeterogeneousFleetHeuristic();
        }
        if (input.nbrOfVehicles() == 1) {
            return new NoFleetHeuristic();
        }
        return new DefaultMixedFleetHeuristic();
    }

    /** Reports the shared-model path also used by optimizer compatibility checks. */
    public static boolean usesHeterogeneousFleet(Input input, XFVRPParameter parameter) {
        return parameter.isForceHeterogeneousFleet() || (input.nbrOfVehicles() > 1 && input.hasTransshipmentPoints());
    }
}
