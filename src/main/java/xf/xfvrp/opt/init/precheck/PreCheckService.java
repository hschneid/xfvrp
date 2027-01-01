package xf.xfvrp.opt.init.precheck;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.Vehicle;
import xf.xfvrp.base.XFVRPParameter;
import xf.xfvrp.base.compartment.CompartmentType;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.base.fleximport.FlexiImporter;
import xf.xfvrp.base.metric.Metric;
import xf.xfvrp.base.monitor.StatusCode;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.init.precheck.CheckedPreset.Scope;
import xf.xfvrp.opt.init.precheck.pdp.PDPPreCheckService;
import xf.xfvrp.opt.init.precheck.vrp.VRPPreCheckService;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class PreCheckService {

    /** Reads and validates the input once, before any model can query the metric. */
    public Input readAndCheck(FlexiImporter importer, XFVRPParameter parameter, Metric metric, List<XFVRPOptBase> optimizers,
                              StatusManager status) {
        importer.finishImport();
        if (importer.getDepotList().isEmpty()) {
            throw abort("No depot is given.", status);
        }

        var vehicles = checkVehicles(importer, status);
        var nodes = checkNodes(importer, vehicles, status);

        var preset = new PresetPreCheck().check(parameter, nodes, vehicles);
        checkOptimizers(preset, nodes, vehicles, parameter, optimizers);
        if (metric == null) {
            throw abort("No travel metric is given.", status);
        }
        return new Input(nodes, importer.getCompartmentTypes(), vehicles, preset);
    }

    private Node[] checkNodes(FlexiImporter importer, Vehicle[] vehicles, StatusManager status) {
        var nodes = importer.getNodes(vehicles, status);

        // Check extern id and re-index all nodes
        for (Node node : nodes) {
            if (node.getExternID() == null) {
                throw invalid("A site is missing its external ID.");
            }
        }
        // Check duplicates
        var externIdsWithMultipleOccurences = Arrays
                .stream(nodes)
                .collect(Collectors.groupingBy(Node::getExternID))
                .values().stream()
                // Check, that there more nodes per ID
                .filter(nodesPerId -> nodesPerId.size() > 1)
                .map(nodesPerId -> nodesPerId.getFirst().getExternID())
                .collect(Collectors.toList());
        if (!externIdsWithMultipleOccurences.isEmpty()) {
            throw new XFVRPException(
                    XFVRPExceptionType.ILLEGAL_INPUT, String.format("External id's of nodes are not unique and cause irregular behaviour: %s", String.join(", ", externIdsWithMultipleOccurences))
            );
        }

        return nodes;
    }

    private void checkOptimizers(CheckedPreset preset, Node[] nodes, Vehicle[] vehicles, XFVRPParameter parameter,
                                 List<XFVRPOptBase> optimizers) {
        var jointSource = jointPresetSource(preset, nodes, vehicles);
        for (var optimizer : optimizers) {
            if (jointSource != null && !optimizer.supportsJointPlans()) {
                throw invalid("Optimizer " + optimizer.getClass().getSimpleName()
                        + " does not support joint route plans from " + jointSource
                        + ". Use a joint-plan optimizer or XFVRPOptTypes.NONE.");
            }
            optimizer.checkInput(nodes, vehicles, parameter);
            if (jointSource == null && optimizer.mayProduceJointPlan(nodes, parameter)) {
                jointSource = "the preceding optimizer " + optimizer.getClass().getSimpleName();
            }
        }
    }

    private String jointPresetSource(CheckedPreset preset, Node[] nodes, Vehicle[] vehicles) {
        if (preset == null) {
            return null;
        }
        if (preset.scope() == Scope.FLEET_PLAN) {
            return "a preset with route assignments";
        }
        if (preset.hasTransfers()) {
            if (vehicles.length != 1 || Arrays.stream(nodes).filter(node -> node.getSiteType() == SiteType.DEPOT).count() != 1) {
                throw invalid("A transfer preset requires one depot and one vehicle type.");
            }
            return "a transfer preset";
        }
        return null;
    }

    private static XFVRPException abort(String message, StatusManager status) {
        status.fireMessage(StatusCode.ABORT, message);
        return invalid(message);
    }

    private static XFVRPException invalid(String message) {
        return new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, message);
    }

    /** Imported nodes, fleet and optional checked preset belonging to one planning run. */
    public record Input(Node[] nodes, CompartmentType[] compartments, Vehicle[] vehicles, CheckedPreset preset) {}

    /** Checks imported vehicle IDs once, before any vehicle-specific planning or conversion. */
    public Vehicle[] checkVehicles(FlexiImporter importer, StatusManager status) {
        var vehicles = importer.getVehicles();
        if (vehicles.length == 0) {
            throw abort("No vehicle information are present.", status);
        }

        var ids = new HashSet<String>();
        for (var vehicle : vehicles) {
            if (!ids.add(vehicle.getName())) {
                throw new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT,
                        "Duplicate vehicle ID '" + vehicle.getName() + "'.");
            }
        }

        return vehicles;
    }

    /** Selects the remaining nodes for a single type after the global input checks. */
    public Node[] selectForVehicle(Node[] nodes, Vehicle vehicle, boolean pdp, boolean hasPreset) {
        if (pdp) {
            if (hasPreset) {
                // A preset uses the full set of shipment endpoints, including those omitted from its blocks.
                return nodes;
            }
            return new PDPPreCheckService().precheck(nodes, vehicle);
        }

        return new VRPPreCheckService().precheck(nodes, vehicle);
    }
}
