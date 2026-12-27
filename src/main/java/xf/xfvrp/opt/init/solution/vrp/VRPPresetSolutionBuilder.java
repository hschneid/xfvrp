package xf.xfvrp.opt.init.solution.vrp;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.base.monitor.StatusCode;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.init.PresetSolutionBuilderDataBag;
import xf.xfvrp.opt.init.precheck.CheckedPreset.Route;
import xf.xfvrp.opt.init.precheck.PresetPreCheck;
import xf.xfvrp.opt.init.solution.FleetPresetBuilder;
import xf.xfvrp.opt.init.solution.PresetRoutes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class VRPPresetSolutionBuilder {

    /**
     * Creates a first/initial solution from given preset information.
     * <p>
     * This builder is used, when user enters own solution data in input.
     */
    public Solution build(List<Node> nodes, XFVRPModel model, StatusManager statusManager) throws XFVRPException {
        var blocks = new PresetPreCheck().readRoutes(model.getParameter().getPredefinedSolutionString(), false,
                model.getNodes(), model.getVehicles());
        return build(nodes, model, statusManager, blocks);
    }

    /** Builds the solution from the already checked preset blocks. */
    public Solution build(List<Node> nodes, XFVRPModel model, StatusManager statusManager, List<Route> blocks) {
        return new VRPInitialSolutionBuilder().fillRemainder(model, apply(nodes, model, statusManager, blocks));
    }

    /** Applies the preset to the eligible nodes without creating routes for the unassigned customers. */
    public Plan apply(XFVRPModel model, StatusManager status, VRPPreset preset) {
        List<Node> nodes;
        if (model.hasFleet()) {
            nodes = Arrays.asList(model.getNodes());
        } else {
            nodes = VRPInitialSolutionBuilder.getValidNodes(model.getCustomerNodes(), model);
        }
        return apply(nodes, model, status, preset.blocks());
    }

    Plan apply(List<Node> nodes, XFVRPModel model, StatusManager statusManager, List<Route> blocks) {
        if (model.hasFleet()) {
            return applyFleet(nodes, model, statusManager, blocks);
        }
        if (blocks.stream().anyMatch(Route::hasAssignments)) {
            throw invalid("A preset with route assignments requires the full fleet model.");
        }
        var solution = new Solution(model);
        if (nodes == null) {
            return new Plan(solution, List.of(), List.of());
        }

        PresetSolutionBuilderDataBag dataBag = prepare(nodes, model);

        // Materialize each user-defined block.
        for (var block : blocks) {
            readPresetBlock(block.stops(), solution, dataBag, statusManager);
        }

        return new Plan(solution, List.of(), new ArrayList<>(dataBag.getAvailableCustomers()));
    }

    /** Keeps legacy splitting on bare blocks, but never splits a block that assigns a depot or vehicle. */
    private Plan applyFleet(List<Node> nodes, XFVRPModel model, StatusManager statusManager, List<Route> blocks) {
        var available = nodes.stream().filter(n -> n.getSiteType() == SiteType.CUSTOMER || n.isReplenishHub()).toList();
        var data = prepare(available, model);
        var drafts = new ArrayList<FleetPresetBuilder.Draft>();
        for (var block : blocks) {
            if (block.hasAssignments()) {
                drafts.add(readHeadedBlock(block, data));
            } else {
                var bare = new Solution(model);
                readPresetBlock(block.stops(), bare, data, statusManager);
                addOccupiedDrafts(bare, drafts, false);
            }
        }

        var remaining = data.getAvailableCustomers().stream().filter(n -> n.getSiteType() == SiteType.CUSTOMER)
                .toList();
        return new Plan(null, drafts, remaining);
    }

    private FleetPresetBuilder.Draft readHeadedBlock(Route block, PresetSolutionBuilderDataBag data) {
        var depot = data.getNextDepot();
        if (block.depot() != null) {
            depot = block.depot();
        }
        var route = new ArrayList<Node>();
        route.add(depot);
        for (var entry : block.stops()) {
            var node = data.getNode(entry.trim());
            if (node.getSiteType() != SiteType.DEPOT) {
                data.getAvailableCustomers().remove(node);
                route.add(node);
            }
        }
        route.add(depot);
        return new FleetPresetBuilder.Draft(route.toArray(Node[]::new), block.vehicle(), false);
    }

    static void addOccupiedDrafts(Solution solution, List<FleetPresetBuilder.Draft> drafts, boolean chooseDepot) {
        for (var route : solution) {
            if (Arrays.stream(route).anyMatch(Node::isServiceStop)) {
                drafts.add(new FleetPresetBuilder.Draft(route, null, chooseDepot));
            }
        }
    }

    /** The applied single-type solution or fleet drafts, and the orders still to assign. */
    public record Plan(Solution solution, List<FleetPresetBuilder.Draft> drafts, List<Node> remaining) implements PresetRoutes {}

    private XFVRPException invalid(String message) {
        return new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, message);
    }

    private PresetSolutionBuilderDataBag prepare(List<Node> nodes, XFVRPModel model) {
        PresetSolutionBuilderDataBag dataBag = new PresetSolutionBuilderDataBag();

        dataBag.setModel(model);
        dataBag.setNodes(Arrays.asList(model.getNodes()));

        // Generate a map for each extern id to a node index
        for (Node node : model.getNodes()) {
            dataBag.addNodeId(node, node.getIdx());
        }

        dataBag.setAvailableCustomers(new HashSet<>(nodes));
        return dataBag;
    }

    private void readPresetBlock(List<String> entries, Solution solution, PresetSolutionBuilderDataBag dataBag, StatusManager statusManager) {
        if (entries.isEmpty())
            return;

        // Every block has to start with a any depot
        List<Node> route = new ArrayList<>();
        route.add(dataBag.getNextDepot());

        // A block can hold customers and depots
        for (var entry : entries) {
            if (dataBag.containsNode(entry.trim())) {
                addEntry(route, dataBag, entry.trim(), solution, statusManager);
            } else {
                statusManager.fireMessage(StatusCode.RUNNING, " Init warning - Node " + entry + " is no valid customer (unknown).");
            }
        }

        // Every block has to end with a depot
        route.add(dataBag.getNextDepot(route.get(0)));

        solution.addRoute(route.toArray(new Node[0]));
    }

    /**
     * Adds a preset block to the solution
     * <p>
     * Each block is placed on one route. If block contains depots, if block is splited
     * into further single routes.
     */
    private void addEntry(List<Node> route, PresetSolutionBuilderDataBag dataBag, String entry, Solution solution, StatusManager statusManager) {
        Node n = dataBag.getNode(entry);

        if (n.getSiteType() == SiteType.DEPOT) {
            route.add(dataBag.getNextDepot(route.get(0)));
            solution.addRoute(route.toArray(new Node[0]));
            route.clear();
            route.add(dataBag.getNextDepot(n));
        } else if (dataBag.getAvailableCustomers().contains(n)) {
            route.add(n);
            dataBag.getAvailableCustomers().remove(n);
        } else {
            statusManager.fireMessage(StatusCode.RUNNING, " Init warning - Node " + entry + " is already in the solution.");
        }
    }

}
