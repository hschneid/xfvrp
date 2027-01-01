package xf.xfvrp.opt.init;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.Vehicle;
import xf.xfvrp.base.compartment.CompartmentType;
import xf.xfvrp.opt.init.precheck.CheckedPreset;

/** Imported nodes, fleet and optional checked preset belonging to one planning run. */
public record Input(Node[] nodes, CompartmentType[] compartments, Vehicle[] vehicles, CheckedPreset preset,
                    boolean pdp, boolean hasTransshipmentPoints) {

    /** Returns the number of imported vehicle types, not their available units. */
    public int nbrOfVehicles() {
        return vehicles.length;
    }
}
