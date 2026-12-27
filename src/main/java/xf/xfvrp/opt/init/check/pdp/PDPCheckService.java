package xf.xfvrp.opt.init.check.pdp;

import xf.xfvrp.base.InvalidReason;
import xf.xfvrp.base.Node;
import xf.xfvrp.base.Vehicle;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.preset.BlockNameConverter;
import xf.xfvrp.opt.evaluation.EvaluationService;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class PDPCheckService {

    public boolean check(XFVRPModel model, Node[] shipment) {
        Node depot = model.getNodes()[0];
        Node pick = shipment[0];
        Node deli = shipment[1];

        boolean isValid = checkVehicleType(model.getVehicle(), pick, deli);
        if (!isValid)
            return false;

        isValid = checkRouteDuration(model, pick, deli, depot);
        if (!isValid)
            return false;

        return checkTimeWindows(model, depot, pick, deli);
    }

    /** Checks the trivial direct route without imposing blocks that involve other shipments. */
    public boolean checkDirect(XFVRPModel model, Node depot, Node pickup, Node delivery, EvaluationService evaluator) {
        return checkDirect(model, model.getVehicle(), depot, pickup, delivery, evaluator);
    }

    /** Checks a direct route with a candidate vehicle from the shared model. */
    public boolean checkDirect(XFVRPModel model, Vehicle vehicle, Node depot, Node pickup, Node delivery,
                               EvaluationService evaluator) {
        var pick = pickup.copy();
        var drop = delivery.copy();
        if (!checkVehicleType(vehicle, pick, drop)) {
            return false;
        }
        pick.setPresetBlockIdx(BlockNameConverter.UNDEF_BLOCK_IDX);
        drop.setPresetBlockIdx(BlockNameConverter.UNDEF_BLOCK_IDX);
        return evaluator.isRouteLocallyFeasible(new Node[]{depot, pick, drop, depot}, model, vehicle);
    }

    private boolean checkTimeWindows(XFVRPModel model, Node depot, Node pick, Node deli) {
        float travelTime = model.getTime(depot, pick);
        float travelTime2 = model.getTime(pick, deli);
        float travelTime3 = model.getTime(deli, depot);

        // Check time window

        // Arrival time at pickup
        float[] depTW = depot.getTimeWindow(0);
        float arrTime = depTW[0] + travelTime;
        float[] pickTW = pick.getTimeWindow(arrTime);
        arrTime = Math.max(arrTime, pickTW[0]);
        // Check pickup time window
        if (arrTime > pickTW[1]) {
            pick.setInvalidReason(InvalidReason.TIME_WINDOW);
            deli.setInvalidReason(InvalidReason.TIME_WINDOW);
            return false;
        }

        // Arrival time at delivery
        float arrTime2 = arrTime + pick.getServiceTime() + travelTime2;
        float[] deliTW = deli.getTimeWindow(arrTime2);
        arrTime2 = Math.max(arrTime2, deliTW[0]);
        // Check pickup time window
        if (arrTime2 > deliTW[1]) {
            pick.setInvalidReason(InvalidReason.TIME_WINDOW);
            deli.setInvalidReason(InvalidReason.TIME_WINDOW);
            return false;
        }

        // Check depot time window
        if (arrTime2 + travelTime3 + deli.getServiceTime() > depTW[1]) {
            pick.setInvalidReason(InvalidReason.TIME_WINDOW);
            deli.setInvalidReason(InvalidReason.TIME_WINDOW);
            return false;
        }

        return true;
    }

    private boolean checkRouteDuration(XFVRPModel model, Node pick, Node deli, Node depot) {
        float travelTime = model.getTime(depot, pick);
        float travelTime2 = model.getTime(pick, deli);
        float travelTime3 = model.getTime(deli, depot);
        float serviceTime = pick.getServiceTime() + pick.getServiceTimeForSite() +
                deli.getServiceTime() + deli.getServiceTimeForSite();

        // Check route duration with this customer
        float time = travelTime + travelTime2 + travelTime3 + serviceTime;
        if (time > model.getVehicle().getMaxRouteDuration()) {
            pick.setInvalidReason(InvalidReason.TRAVEL_TIME, "Customer " + pick.getExternID() + " - Traveltime required: " + time);
            deli.setInvalidReason(InvalidReason.TRAVEL_TIME, "Customer " + deli.getExternID() + " - Traveltime required: " + time);
            return false;
        }

        return true;
    }

    private boolean checkVehicleType(Vehicle vehicle, Node pick, Node deli) {
        // Check if customer is allowed for this vehicle type
        if (!pick.getPresetBlockVehicleList().isEmpty() && !pick.getPresetBlockVehicleList().contains(vehicle.getIdx())) {
            pick.setInvalidReason(InvalidReason.WRONG_VEHICLE_TYPE);
            return false;
        }
        // Check if customer is allowed for this vehicle type
        if (!deli.getPresetBlockVehicleList().isEmpty() && !deli.getPresetBlockVehicleList().contains(vehicle.getIdx())) {
            deli.setInvalidReason(InvalidReason.WRONG_VEHICLE_TYPE);
            return false;
        }

        return true;
    }
}
