package xf.xfvrp.opt.init.precheck;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.Vehicle;

import java.util.List;

/** Checked preset data. It contains no builder, metric or evaluated route data. */
public interface CheckedPreset {

    /** Returns how the routes must be kept together during fleet planning. */
    Scope scope();

    /** Reports whether the prescribed customer assignments require transfers. */
    default boolean hasTransfers() {
        return false;
    }

    /** Determines how to dispatch the checked preset before any tour is evaluated. */
    public enum Scope {
        /** Bare VRP blocks are starting routes for the ordinary per-vehicle selector. */
        PER_VEHICLE,
        /** Bare PDP blocks stay together; try one vehicle type for the entire plan at a time. */
        SINGLE_PLAN,
        /** A preset with route assignments uses one shared model for the full fleet. */
        FLEET_PLAN
    }

    /** A route block whose optional depot and vehicle references have been resolved. */
    public record Route(List<String> stops, boolean hasAssignments, Node depot, Vehicle vehicle) {}
}
