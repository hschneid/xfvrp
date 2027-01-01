package xf.xfvrp.opt.init;

import xf.xfvrp.base.*;
import xf.xfvrp.base.compartment.CompartmentType;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.base.metric.InternalMetric;
import xf.xfvrp.base.metric.Metric;
import xf.xfvrp.base.metric.internal.AcceleratedMetricTransformator;
import xf.xfvrp.base.metric.internal.FixCostMetricTransformator;
import xf.xfvrp.base.metric.internal.OpenRouteMetricTransformator;
import xf.xfvrp.base.metric.internal.PresetMetricTransformator;
import xf.xfvrp.base.monitor.StatusCode;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.base.preset.BlockNameConverter;
import xf.xfvrp.opt.init.precheck.CheckedPreset;
import xf.xfvrp.opt.init.precheck.PreCheckService;
import xf.xfvrp.opt.init.solution.pdp.PDPPreset;
import xf.xfvrp.opt.init.solution.vrp.VRPPreset;

import java.util.*;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class ModelBuilder {

    /** Builds a vehicle-specific model after checking the eligibility of the remaining orders. */
    public XFVRPModel build(Input input, Vehicle vehicle, Metric metric, XFVRPParameter parameter, StatusManager status) {
        var candidates = vehicleNodes(input, vehicle);
        Node[] selected;
        try {
            selected = new PreCheckService().selectForVehicle(candidates, vehicle, input.pdp(), false);
        } catch (XFVRPException e) {
            if (e.getType() != XFVRPExceptionType.ILLEGAL_INPUT || !e.getMessage().startsWith("Not a single node is allowed")) {
                throw e;
            }
            selected = Arrays.stream(candidates).filter(node -> node.getSiteType() != SiteType.CUSTOMER).toArray(Node[]::new);
        }
        var model = build(selected, input.compartments(), vehicle, metric, parameter, status,
                projectPreset(input.preset(), selected, vehicle)
        );

        return model;
    }

    /** Builds a shared fleet model with checked initialization data. */
    public XFVRPModel buildFleet(Input input, Metric metric, XFVRPParameter parameter, StatusManager status) {
        var nodes = Arrays.stream(input.nodes()).filter(node -> node.getSiteType() != SiteType.CUSTOMER
                || !input.pdp() || (node.getShipID() != null && !node.getShipID().isBlank())).toArray(Node[]::new);
        var model = buildFleet(nodes, input.compartments(), input.vehicles(), metric, parameter, status,
                projectPreset(input.preset(), nodes, null)
        );

        return model;
    }

    private Node[] vehicleNodes(Input input, Vehicle vehicle) {
        var excluded = new HashSet<String>();
        if (input.preset() != null) {
            for (var block : blocks(input.preset())) {
                if (block.vehicle() != null && block.vehicle().getIdx() != vehicle.getIdx()) {
                    excluded.addAll(block.stops());
                }
            }
        }
        var nodes = new ArrayList<Node>();
        for (var node : input.nodes()) {
            if (node.getSiteType() == SiteType.CUSTOMER && excluded.contains(node.getExternID())) {
                continue;
            }
            var copy = node.copy();
            copy.setInvalidReason(InvalidReason.NONE, "");
            nodes.add(copy);
        }
        return nodes.toArray(Node[]::new);
    }

    private List<CheckedPreset.Route> blocks(CheckedPreset preset) {
        if (preset instanceof PDPPreset pdp) {
            return pdp.blocks();
        }
        return ((VRPPreset) preset).blocks();
    }

    /** Projects checked blocks, not their syntax, onto the nodes of this model. */
    private CheckedPreset projectPreset(CheckedPreset preset, Node[] nodes, Vehicle vehicle) {
        if (preset == null) {
            return null;
        }
        var byId = new HashMap<String, Node>();
        for (var node : nodes) {
            byId.put(node.getExternID(), node);
        }
        var projected = new ArrayList<CheckedPreset.Route>();
        for (var block : blocks(preset)) {
            if (vehicle != null && block.vehicle() != null && block.vehicle().getIdx() != vehicle.getIdx()) {
                continue;
            }
            var stops = new ArrayList<String>();
            for (var stop : block.stops()) {
                if (byId.containsKey(stop) || (preset instanceof PDPPreset && stop.contains(":"))) {
                    stops.add(stop);
                }
            }
            if (stops.isEmpty()) {
                continue;
            }
            Node depot = null;
            if (block.depot() != null) {
                depot = byId.get(block.depot().getExternID());
            }
            if (vehicle != null) {
                if (depot != null && !stops.getFirst().equals(depot.getExternID())) {
                    stops.addFirst(depot.getExternID());
                }
                if (depot != null && !stops.getLast().equals(depot.getExternID())) {
                    stops.addLast(depot.getExternID());
                }
                projected.add(new CheckedPreset.Route(List.copyOf(stops), false, null, null));
            } else {
                projected.add(new CheckedPreset.Route(List.copyOf(stops), block.hasAssignments(), depot, block.vehicle()));
            }
        }
        if (preset instanceof PDPPreset) {
            return PDPPreset.parse(projected, nodes);
        }
        return new VRPPreset(List.copyOf(projected));
    }

    /**
     * Transforms the read data into a model, which can be used
     * for optimization.
     *
     * @param veh           Contains parameters for capacity, max route duration and others.
     * @return Returns a model, which can be used for optimization procedures.
     */
    private XFVRPModel build(Node[] nodes, CompartmentType[] compartmentTypes, Vehicle veh, Metric externalMetric, XFVRPParameter parameter, StatusManager statusManager, CheckedPreset presets) throws XFVRPException {
        statusManager.fireMessage(StatusCode.RUNNING, "Initialisation of instance for vehicle " + veh.getName());

        // Set local node index
        indexNodes(nodes);

        // Metric transformations
        InternalMetric internalMetric = buildInternalMetric(nodes, veh, externalMetric, parameter);

        // Metric transformations for optimization
        InternalMetric optMetric = buildOptimizationMetric(nodes, veh, internalMetric);

        statusManager.fireMessage(StatusCode.RUNNING, "Nbr of nodes : " + nodes.length);

        XFVRPModel model = new XFVRPModel(nodes, compartmentTypes, internalMetric, optMetric, veh, parameter, presets);

        countNbrOfNodesInBlocks(nodes, model);

        return model;
    }

    /** Builds one metric per vehicle type using the same site indices for the entire fixed plan. */
    private XFVRPModel buildFleet(Node[] nodes, CompartmentType[] compartments, Vehicle[] vehicles, Metric metric,
                                 XFVRPParameter parameter, StatusManager statusManager, CheckedPreset presets) {
        indexNodes(nodes);
        var metrics = new InternalMetric[vehicles.length];
        var optMetrics = new InternalMetric[vehicles.length];
        for (var vehicle : vehicles) {
            statusManager.fireMessage(StatusCode.RUNNING, "Initialisation of metric for vehicle " + vehicle.getName());
            var idx = vehicle.getIdx();
            metrics[idx] = buildInternalMetric(nodes, vehicle, metric, parameter);
            optMetrics[idx] = buildOptimizationMetric(nodes, vehicle, metrics[idx]);
        }
        statusManager.fireMessage(StatusCode.RUNNING, "Nbr of nodes : " + nodes.length);
        var model = XFVRPModel.forFleet(nodes, compartments, vehicles, metrics, optMetrics, parameter, presets);
        countNbrOfNodesInBlocks(nodes, model);
        return model;
    }

    private void countNbrOfNodesInBlocks(Node[] nodes, XFVRPModel model) {
        int[] nbrOfNodesInBlocks = model.getBlockPresetCountList();
        for (int i = nodes.length - 1; i >= 0; i--)
            if (nodes[i].getPresetBlockIdx() >= BlockNameConverter.DEFAULT_BLOCK_IDX)
                nbrOfNodesInBlocks[nodes[i].getPresetBlockIdx()]++;
    }

    private InternalMetric buildInternalMetric(Node[] nodes, Vehicle veh, Metric metric, XFVRPParameter parameter) throws XFVRPException {
        InternalMetric internalMetric = AcceleratedMetricTransformator.transform(metric, nodes, veh);
        if (parameter.isOpenRouteAtStart() || parameter.isOpenRouteAtEnd())
            internalMetric = OpenRouteMetricTransformator.transform(internalMetric, nodes, parameter);
        return internalMetric;
    }

    private void indexNodes(Node[] nodes) {
        for (int i = 0; i < nodes.length; i++)
            nodes[i].setIdx(i);
    }

    private InternalMetric buildOptimizationMetric(Node[] nodes, Vehicle veh, InternalMetric internalMetric) {
        InternalMetric optMetric = FixCostMetricTransformator.transform(internalMetric, nodes, veh);
        return PresetMetricTransformator.transform(optMetric, nodes);
    }
}
