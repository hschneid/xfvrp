package xf.xfvrp.opt.evaluation;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.Vehicle;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.compartment.CompartmentLoadBuilder;

import java.util.Arrays;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class ContextBuilder {

    private final CompartmentLoadBuilder compartmentLoadBuilder = new CompartmentLoadBuilder();

    public Context build(XFVRPModel model) {
        return build(model, model.getVehicle());
    }

    /** Creates an evaluation context with the vehicle of the route's start depot. */
    public Context buildForRoute(XFVRPModel model, Node start) {
        return build(model, model.getRouteVehicle(start));
    }

    Context build(XFVRPModel model, Vehicle vehicle) {
        Context context = new Context(model, vehicle);

        // Variables
        context.setMaxGlobalNodeIdx(model.getMaxGlobalNodeIdx() + 1);

        // Amounts - Which amounts must be stored during checking - Each compartment and each load type - So same like vehicle capacities
        context.setAmountArr(compartmentLoadBuilder.createCompartmentLoads(model.getCompartments(), model.getParameter().isWithPDP()));

        context.setBlockPresetArr(new int[model.getNbrOfBlocks()]);
        Arrays.fill(context.getBlockPresetArr(), -1);
        context.setAvailablePresetCountArr(model.getBlockPresetCountList());
        context.setFoundPresetCountArr(new int[model.getNbrOfBlocks()]);
        context.setLastPresetSequenceRankArr(new int[model.getNbrOfBlocks()]);
        context.setPresetRoutingBlackList(new boolean[context.getMaxGlobalNodeIdx()]);
        context.setPresetRoutingNodeList(new boolean[context.getMaxGlobalNodeIdx()]);

        return context;
    }


}
