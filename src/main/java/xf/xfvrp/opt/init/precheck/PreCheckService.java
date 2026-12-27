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
    public Input readAndCheck(FlexiImporter importer, XFVRPParameter parameter, Metric metric, boolean optimize,
                              StatusManager status) {
        importer.finishImport();
        if (importer.getDepotList().isEmpty()) {
            throw abort("No depot is given.", status);
        }
        var vehicles = importer.getVehicles();
        if (vehicles.length == 0) {
            throw abort("No vehicle information are present.", status);
        }
        checkVehicleIds(vehicles);

        var nodes = importer.getNodes(vehicles, status);
        checkExternId(nodes);
        // Preset transfer operations use the same indices as their physical hubs. Preset inputs keep all sites.
        for (int i = 0; i < nodes.length; i++) {
            nodes[i].setIdx(i);
        }
        var preset = new PresetPreCheck().check(parameter, nodes, vehicles);
        if (preset != null) {
            checkPresetScope(preset, nodes, vehicles, optimize);
        }
        if (metric == null) {
            throw abort("No travel metric is given.", status);
        }
        return new Input(nodes, importer.getCompartmentTypes(), vehicles, preset);
    }

    private void checkPresetScope(CheckedPreset preset, Node[] nodes, Vehicle[] vehicles, boolean optimize) {
        if (preset.scope() == Scope.FLEET_PLAN) {
            if (optimize) {
                throw invalid("A preset with route assignments requires no optimizer or XFVRPOptTypes.NONE.");
            }
        } else if (preset.hasTransfers()) {
            if (vehicles.length != 1 || Arrays.stream(nodes).filter(node -> node.getSiteType() == SiteType.DEPOT).count() != 1) {
                throw invalid("A transfer preset requires one depot and one vehicle type.");
            }
            if (optimize) {
                throw invalid("A transfer preset requires no optimizer or XFVRPOptTypes.NONE.");
            }
        }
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
    public void checkVehicleIds(Vehicle[] vehicles) {
        var ids = new HashSet<String>();
        for (var vehicle : vehicles) {
            if (!ids.add(vehicle.getName())) {
                throw new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT,
                        "Duplicate vehicle ID '" + vehicle.getName() + "'.");
            }
        }
    }

    /** Checks node IDs and selects the nodes of a single vehicle run for callers without prepared input. */
    public Node[] precheck(Node[] nodes, Vehicle vehicle, XFVRPParameter parameter) throws XFVRPException {
        checkExternId(nodes);

        return selectForVehicle(nodes, vehicle, parameter.isWithPDP(), parameter.getPredefinedSolutionString() != null);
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

    /**
     * External Id's must be unique for each node.
     */
    private void checkExternId(Node[] nodes) throws XFVRPException {
        for (var node : nodes) {
            if (node.getExternID() == null) {
                throw invalid("A site is missing its external ID.");
            }
        }
        List<String> externIdsWithMultipleOccurences = Arrays
                .stream(nodes)
                .collect(Collectors.groupingBy(Node::getExternID))
                .values().stream()
                // Check, that there more nodes per ID
                .filter(nodesPerId -> nodesPerId.size() > 1)
                .map(nodesPerId -> nodesPerId.get(0).getExternID())
                .collect(Collectors.toList());

        if (externIdsWithMultipleOccurences.size() == 0)
            return;

        throw new XFVRPException(
                XFVRPExceptionType.ILLEGAL_INPUT, String.format("External id's of nodes are not unique and cause irregular behaviour: %s", String.join(", ", externIdsWithMultipleOccurences))
        );

    }
}
