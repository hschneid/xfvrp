package xf.xfvrp.opt.init.solution.vrp;

import xf.xfvrp.opt.init.precheck.CheckedPreset;

import java.util.List;

/** Checked route blocks for a classical VRP preset. */
public record VRPPreset(List<Route> blocks) implements CheckedPreset {

    @Override
    public Scope scope() {
        for (var block : blocks) {
            if (block.hasAssignments()) {
                return Scope.FLEET_PLAN;
            }
        }
        return Scope.PER_VEHICLE;
    }
}
