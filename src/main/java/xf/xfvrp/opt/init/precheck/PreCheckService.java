package xf.xfvrp.opt.init.precheck;

import xf.xfvrp.base.*;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.base.fleximport.FlexiImporter;
import xf.xfvrp.base.metric.Metric;
import xf.xfvrp.base.monitor.StatusCode;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.fleetmix.FleetOptimizationSelector;
import xf.xfvrp.opt.init.Input;
import xf.xfvrp.opt.init.precheck.pdp.PDPPreCheckService;
import xf.xfvrp.opt.init.precheck.vrp.VRPPreCheckService;

import java.util.Arrays;
import java.util.HashMap;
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

        var pdp = checkShipments(nodes, parameter);
        var transfers = Arrays.stream(nodes).anyMatch(node -> node.getHubType() == HubType.TRANSSHIPMENT);
        var preset = new PresetPreCheck().check(parameter, nodes, vehicles);
        var input = new Input(nodes, importer.getCompartmentTypes(), vehicles, preset, pdp, transfers);
        checkOptimizers(input, parameter, optimizers);
        if (metric == null) {
            throw abort("No travel metric is given.", status);
        }
        return input;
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

    private void checkOptimizers(Input input, XFVRPParameter parameter, List<XFVRPOptBase> optimizers) {
        var heterogeneous = FleetOptimizationSelector.usesHeterogeneousFleet(input, parameter);
        for (var optimizer : optimizers) {
            var name = "Optimizer " + optimizer.getClass().getSimpleName();
            if (input.pdp() && !optimizer.supportsPDP) {
                throw invalid(name + " does not support PDP. Use a suitable optimizer or XFVRPOptTypes.NONE.");
            }
            if (input.pdp() && input.hasTransshipmentPoints() && !optimizer.supportsTransshipments) {
                throw invalid(name + " does not support transshipments. Use a suitable optimizer or XFVRPOptTypes.NONE.");
            }
            if (heterogeneous && !optimizer.supportsHeterogeneousFleet) {
                throw invalid(name + " does not support heterogeneous fleet planning. Use XFVRPOptTypes.NONE.");
            }
        }
    }

    private boolean checkShipments(Node[] nodes, XFVRPParameter parameter) {
        var pdp = Arrays.stream(nodes).anyMatch(node -> node.getSiteType() == SiteType.CUSTOMER
                && node.getShipID() != null && !node.getShipID().isBlank());
        parameter.setWithPDP(pdp);
        if (!pdp) {
            return pdp;
        }

        var shipments = new HashMap<String, Node[]>();
        for (var node : nodes) {
            if (node.getSiteType() != SiteType.CUSTOMER || node.getShipID() == null || node.getShipID().isBlank()) {
                continue;
            }
            var pair = shipments.computeIfAbsent(node.getShipID(), key -> new Node[2]);
            var position = 0;
            if (node.getLoadType() == LoadType.DELIVERY) {
                position = 1;
            } else if (node.getLoadType() != LoadType.PICKUP) {
                throw invalid("Invalid direction for shipment " + node.getShipID() + ".");
            }
            if (pair[position] != null) {
                throw invalid("Duplicate endpoint for shipment " + node.getShipID() + ".");
            }
            pair[position] = node;
        }
        for (var entry : shipments.entrySet()) {
            var pair = entry.getValue();
            if (pair[0] == null || pair[1] == null) {
                throw invalid("Incomplete shipment " + entry.getKey() + ".");
            }
            var in = pair[0].getDemand();
            var out = pair[1].getDemand();
            if (in.length != out.length) {
                throw invalid("Invalid quantities for shipment " + entry.getKey() + ".");
            }
            for (int i = 0; i < in.length; i++) {
                if (!Float.isFinite(in[i]) || in[i] < 0 || in[i] != -out[i]) {
                    throw invalid("Invalid quantities for shipment " + entry.getKey() + ".");
                }
            }
        }

        return pdp;
    }

    private static XFVRPException abort(String message, StatusManager status) {
        status.fireMessage(StatusCode.ABORT, message);
        return invalid(message);
    }

    private static XFVRPException invalid(String message) {
        return new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, message);
    }

    /** Checks imported vehicle IDs once, before any vehicle-specific planning or conversion. */
    private Vehicle[] checkVehicles(FlexiImporter importer, StatusManager status) {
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
            var selected = new PDPPreCheckService().precheck(nodes, vehicle);
            var excluded = new HashSet<Integer>();
            for (var node : selected) {
                if (node.getSiteType() != SiteType.CUSTOMER) {
                    continue;
                }
                var demand = node.getDemand();
                var capacity = vehicle.getCapacity();
                for (int i = 0; i < demand.length; i++) {
                    if (Math.abs(demand[i]) > capacity[i]) {
                        excluded.add(node.getShipmentIdx());
                    }
                }
                if (!node.getPresetBlockVehicleList().isEmpty() && !node.getPresetBlockVehicleList().contains(vehicle.getIdx())) {
                    excluded.add(node.getShipmentIdx());
                }
            }
            return Arrays.stream(selected).filter(node -> node.getSiteType() != SiteType.CUSTOMER
                    || !excluded.contains(node.getShipmentIdx())).toArray(Node[]::new);
        }

        return new VRPPreCheckService().precheck(nodes, vehicle);
    }
}
