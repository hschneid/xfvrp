package xf.xfvrp.opt.init.solution.vrp;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.NormalizeSolutionService;
import xf.xfvrp.base.Util;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.base.preset.BlockNameConverter;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.evaluation.EvaluationService;
import xf.xfvrp.opt.init.check.vrp.CheckService;
import xf.xfvrp.opt.init.precheck.CheckedPreset.Route;
import xf.xfvrp.opt.init.precheck.PresetPreCheck;
import xf.xfvrp.opt.init.solution.FleetPresetBuilder;

import java.util.*;
import java.util.function.Function;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 * <p>
 * <p>
 * Creates a trivial solution out of the model.
 * <p>
 * The solution must be feasible/valid, but no optimization is
 * applied.
 *
 * @author hschneid
 */
public class VRPInitialSolutionBuilder {

    /**
     * Builds the first solution.
     */
    public Solution build(Node[] customerNodes, XFVRPModel model, StatusManager statusManager) throws XFVRPException {
        var text = model.getParameter().getPredefinedSolutionString();
        if (text == null) {
            return build(customerNodes, model, statusManager, null);
        }
        var blocks = new PresetPreCheck().readRoutes(text, false, model.getNodes(), model.getVehicles());
        return build(customerNodes, model, statusManager, blocks);
    }

    /** Creates initial routes without reparsing a preset checked during input preparation. */
    public Solution build(Node[] customerNodes, XFVRPModel model, StatusManager statusManager, List<Route> blocks) {
        if (blocks != null) {
            var nodes = Arrays.asList(model.getNodes());
            if (!model.hasFleet()) {
                nodes = getValidNodes(customerNodes, model);
            }
            var plan = new VRPPresetSolutionBuilder().apply(nodes, model, statusManager, blocks);
            return complete(model, plan);
        }
        var nodes = getValidNodes(customerNodes, model);
        var solution = new Solution(model);
        if (nodes != null) {
            solution = generateSolution(nodes, model);
        }
        return NormalizeSolutionService.normalizeRoute(solution);
    }

    /** Adds default routes for the customers left unplanned by the preset. */
    public Solution complete(XFVRPModel model, VRPPresetSolutionBuilder.Plan plan) {
        var solution = fillRemainder(model, plan);
        if (!model.hasFleet()) {
            NormalizeSolutionService.normalizeRoute(solution);
        }
        return solution;
    }

    Solution fillRemainder(XFVRPModel model, VRPPresetSolutionBuilder.Plan plan) {
        if (model.hasFleet()) {
            return completeFleet(model, plan);
        }
        var solution = plan.solution();
        // Put the unassigned customers with single routes into the solution.
        if (!plan.remaining().isEmpty()) {
            solution.addRoutes(generateSolution(plan.remaining(), model).getRoutes());
        }
        return solution;
    }

    private Solution completeFleet(XFVRPModel model, VRPPresetSolutionBuilder.Plan plan) {
        var drafts = new ArrayList<>(plan.drafts());
        if (!plan.remaining().isEmpty()) {
            var remaining = plan.remaining().stream().sorted(Comparator.comparingInt(Node::getPresetBlockIdx)
                    .thenComparingInt(Node::getPresetBlockPos).thenComparingInt(Node::getPresetBlockRank)
                    .thenComparingInt(Node::getIdx)).toList();
            VRPPresetSolutionBuilder.addOccupiedDrafts(generateSolution(remaining, model), drafts, true);
        }
        var evaluator = new EvaluationService();
        var solution = FleetPresetBuilder.assign(model, drafts, evaluator);
        if (evaluator.check(solution).getPenalty() != 0) {
            throw new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, "The completed VRP fleet routes violate their route constraints.");
        }
        return solution;
    }

    public Solution generateSolution(List<Node> customers, XFVRPModel model) {
        Solution solution = new Solution(model);
        List<Node> route = new ArrayList<>();

        // Create single routes for each block or single customer without block
        // Consider preset depot
        // GlobalIndex -> Depot
        Map<Integer, Node> depotMap = new HashMap<>();
        for (int i = 0; i < model.getNbrOfDepots(); i++)
            depotMap.put(model.getNodes()[i].getGlobalIdx(), model.getNodes()[i]);

        // Create single routes for each block or single customer without block
        int depotIdx = 0;
        int maxIdx = 0;
        int lastBlockIdx = Integer.MAX_VALUE;
        for (int i = 0; i < customers.size(); i++) {
            Node currNode = customers.get(i);

            // Reduce allowed depots to preset allowed depots
            List<Integer> allowedDepots = getAllowedDepots(currNode, depotMap.keySet());

            // Add a depot after each change of block or unblocked customer
            final int blockIdx = currNode.getPresetBlockIdx();
            if (blockIdx == BlockNameConverter.DEFAULT_BLOCK_IDX || blockIdx != lastBlockIdx) {
                // Finish old route
                if (route.size() > 0) {
                    route.add(Util.createIdNode(route.get(0), maxIdx++));
                    solution.addRoute(route.toArray(new Node[0]));
                    route = new ArrayList<>();
                }

                // Start new route
                // Get an index for an element of allowed depots
                int idx = depotIdx % allowedDepots.size();
                // Add depot with new own id
                route.add(Util.createIdNode(depotMap.get(allowedDepots.get(idx)), maxIdx++));
            }

            // Add customer
            route.add(currNode);

            depotIdx++;
            lastBlockIdx = blockIdx;
        }

        // Add last depot
        route.add(Util.createIdNode(route.get(0), maxIdx));
        solution.addRoute(route.toArray(new Node[0]));

        return solution;
    }

    public Solution generateSolution(Node depot, List<Node> customers, XFVRPModel model) {
        Map<Integer, List<Node>> customerGroups = group(customers, Node::getPresetBlockIdx);

        Solution solution = new Solution(model);

        // Add unblocked customers
        int maxIdx = 0;
        if (customerGroups.containsKey(BlockNameConverter.DEFAULT_BLOCK_IDX)) {
            List<Node> unblockedCustomers = customerGroups.get(BlockNameConverter.DEFAULT_BLOCK_IDX);
            for (Node customer : unblockedCustomers) {
                solution.addRoute(new Node[]{
                        Util.createIdNode(depot, maxIdx++),
                        customer,
                        Util.createIdNode(depot, maxIdx++)
                });
            }
            customerGroups.remove(BlockNameConverter.DEFAULT_BLOCK_IDX);
        }

        // Add blocked customers
        for (List<Node> group : customerGroups.values()) {
            Node[] route = new Node[group.size() + 2];
            route[0] = Util.createIdNode(depot, maxIdx++);
            for (int customerIdx = 0; customerIdx < group.size(); customerIdx++) {
                route[customerIdx + 1] = group.get(customerIdx);
            }
            route[route.length - 1] = Util.createIdNode(depot, maxIdx++);

            solution.addRoute(route);
        }

        return solution;
    }

    private <K, V> Map<K, List<V>> group(List<V> values, Function<V, K> keyMapping) {
        Map<K, List<V>> map = new HashMap<>();
        for (int i = values.size() - 1; i >= 0; i--) {
            V value = values.get(i);
            if (value == null)
                continue;
            K key = keyMapping.apply(value);
            if (key == null)
                continue;

            if (!map.containsKey(key)) {
                map.put(key, new ArrayList<>());
            }

            map.get(key).add(value);
        }

        return map;
    }

    private List<Integer> getAllowedDepots(Node currNode, Set<Integer> depots) {
        if (currNode.getPresetDepotList().size() > 0) {
            Set<Integer> allowedDepots = new HashSet<>(depots);
            allowedDepots.retainAll(currNode.getPresetDepotList());
            return new ArrayList<>(allowedDepots);
        }

        return new ArrayList<>(depots);
    }

    static List<Node> getValidNodes(Node[] customers, XFVRPModel model) throws XFVRPException {
        SolutionBuilderDataBag solutionBuilderDataBag = new CheckService().check(customers, model);

        // If all customers are invalid for this vehicle and parameters optimization has to be skipped.
        if (solutionBuilderDataBag.getValidCustomers().size() == 0) {
            return null;
        }

        // Consider Preset Rank and Position
        solutionBuilderDataBag.getValidCustomers().sort(
                Comparator
                        .comparingInt(Node::getPresetBlockIdx)
                        .thenComparingInt(Node::getPresetBlockPos)
                        .thenComparingInt(Node::getPresetBlockRank)
        );

        List<Node> validNodes = new ArrayList<>();
        validNodes.addAll(solutionBuilderDataBag.getValidDepots());
        validNodes.addAll(solutionBuilderDataBag.getValidReplenish());
        validNodes.addAll(solutionBuilderDataBag.getValidCustomers());

        return validNodes;
    }

}
