package xf.xfvrp.opt.fleetmix;

import xf.xfvrp.RoutingDataBag;
import xf.xfvrp.base.*;
import xf.xfvrp.base.compartment.CompartmentType;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.metric.Metric;
import xf.xfvrp.base.monitor.StatusCode;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.base.preset.BlockNameConverter;
import xf.xfvrp.base.preset.VehiclePriorityInitialiser;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.init.Input;
import xf.xfvrp.opt.init.ModelBuilder;
import xf.xfvrp.opt.init.solution.InitialSolutionBuilder;
import xf.xfvrp.report.Event;
import xf.xfvrp.report.Report;
import xf.xfvrp.report.RouteReport;
import xf.xfvrp.report.build.ReportBuilder;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 *
 * @author hschneid
 * <p>
 * InTurnMixedFleetHeuristic aims to distribute the set of generated routes fairly to the set of different vehicles
 */
@Deprecated
public class InTurnMixedFleetHeuristic implements IMixedFleetHeuristic {

    private List<Solution> vehicleSolutions;
    private String fallbackVehicleName;
    private Vehicle fallbackVehicle;

    /** Legacy callback confined to the deprecated heuristic. */
    public interface RoutePlanningFunction {
        Solution apply(RoutingDataBag bag) throws XFVRPException;
    }

    @Override
    public List<Solution> execute(Input input, Metric metric, XFVRPParameter parameter,
                                  List<XFVRPOptBase> optimizers, StatusManager status) {
        return execute(input.nodes(), input.compartments(), input.vehicles(), bag -> {
            var current = new Input(bag.nodes(), input.compartments(), input.vehicles(), input.preset(),
                    input.pdp(), input.hasTransshipmentPoints());
            var model = new ModelBuilder().build(current, bag.vehicle(), metric, parameter, status);
            var solution = new InitialSolutionBuilder().build(model, status);
            if (solution.isValid()) {
                for (var optimizer : optimizers) {
                    solution = optimizer.execute(solution, model, status);
                }
                NormalizeSolutionService.normalizeRoute(solution);
            }
            return solution;
        }, metric, parameter, status);
    }

    public List<Solution> execute(Node[] nodes, CompartmentType[] compartmentTypes, Vehicle[] vehicles, RoutePlanningFunction routePlanningFunction,
                                  Metric metric, XFVRPParameter parameter, StatusManager statusManager)
            throws XFVRPException {
        List<Node> unplannedNodes = Arrays.asList(nodes);

        if (fallbackVehicleName != null) {
            fallbackVehicle = Arrays.stream(vehicles).filter(v -> Objects.equals(v.getName(), fallbackVehicleName)).findFirst().get();
            vehicles = Arrays.stream(vehicles).filter(v -> !Objects.equals(v.getName(), fallbackVehicleName)).toArray(Vehicle[]::new);
        }
        vehicles = VehiclePriorityInitialiser.execute(vehicles);

        vehicleSolutions = new ArrayList<>();

        int[] vehCounts = Arrays.stream(vehicles).mapToInt(Vehicle::getNbrOfAvailableVehicles).toArray();
        int i = 0;
        while (countCustomersLeft(unplannedNodes) > 0 && countVehiclesLeft(vehCounts) > 0) {
            if (vehCounts[i] > 0) {

                Vehicle veh = vehicles[i];
                statusManager.fireMessage(StatusCode.RUNNING, "Run with vehicle " + veh.getName() + " started.");

                Vehicle instance = new Vehicle(veh);
                instance.setNbrOfAvailableVehicles(1);

                unplannedNodes = route(routePlanningFunction, unplannedNodes, compartmentTypes, instance);

                vehCounts[i] = vehCounts[i] - 1;
            }
            i = (i + 1) % vehicles.length;
        }

        if (countCustomersLeft(unplannedNodes) > 0 && fallbackVehicleName != null) {
            statusManager.fireMessage(StatusCode.RUNNING, "No vehicle left and not every customer assigned -> using fallback vehicle");
            unplannedNodes = route(routePlanningFunction, unplannedNodes, compartmentTypes, fallbackVehicle);
        }

        // Insert invalid and unplanned nodes into solution
        Solution unplannedNodesSolution = insertUnplannedNodes(unplannedNodes, compartmentTypes, metric, parameter, statusManager);
        if (unplannedNodesSolution != null)
            vehicleSolutions.add(unplannedNodesSolution);

        return vehicleSolutions;
    }

    private List<Node> route(RoutePlanningFunction routePlanningFunction, List<Node> unplannedNodes, CompartmentType[] compartmentTypes, Vehicle instance) {
        // Optimize all nodes with current vehicle type
        Solution solution = routePlanningFunction.apply(new RoutingDataBag(unplannedNodes.toArray(new Node[0]), compartmentTypes, instance));

        if (solution.hasTransfers()) {
            vehicleSolutions.add(solution);
            return getUnusedNodes(solution, unplannedNodes);
        }

        // Point out best routes for this vehicle type
        InTurnMixedFleetSelector selector = getSelector();
        selector.setNumberOfRoutes(instance.getNbrOfAvailableVehicles());

        List<RouteReport> bestRoutes = selector.getBestRoutes(instance, getReportBuilder().getReport(solution));

        if (bestRoutes.size() > 0) {
            // Add selected routes to overall best solution
            vehicleSolutions.add(reconstructSolution(bestRoutes, solution.getModel()));

            // Remove customers from best routes for next planning stage
            unplannedNodes = getUnusedNodes(bestRoutes, unplannedNodes);
        }
        return unplannedNodes;
    }

    private int countVehiclesLeft(int[] vehCounts) {
        return Arrays.stream(vehCounts).sum();
    }

    private long countCustomersLeft(List<Node> unplannedNodes) {
        return unplannedNodes.stream().filter(f -> f.getSiteType().equals(SiteType.CUSTOMER)).count();
    }

    /**
     * Custom implementation of a "best" route selector
     *
     * @return the route with the highest density of stops
     */
    public InTurnMixedFleetSelector getSelector() {
        return new InTurnMixedFleetSelector();
    }

    private ReportBuilder getReportBuilder() {
        return new ReportBuilder();
    }

    private List<Node> getUnusedNodes(List<RouteReport> routes, List<Node> input) {
        var served = routes.stream().flatMap(route -> route.getEvents().stream())
                .filter(event -> event.getSiteType() == SiteType.CUSTOMER).map(Event::getID)
                .collect(Collectors.toSet());
        return input.stream().filter(node -> !served.contains(node.getExternID())).collect(Collectors.toCollection(ArrayList::new));
    }

    private List<Node> getUnusedNodes(Solution solution, List<Node> input) {
        var served = new HashSet<String>();
        for (var route : solution.getRoutes()) {
            for (var node : route) {
                if (node.getSiteType() == SiteType.CUSTOMER) {
                    served.add(node.getExternID());
                }
            }
        }
        return input.stream().filter(node -> !served.contains(node.getExternID())).map(Node::copy)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private Solution reconstructSolution(List<RouteReport> routes, XFVRPModel model) {
        var nodes = Arrays.stream(model.getNodes()).collect(Collectors.toMap(Node::getExternID, node -> node));
        var solution = new Solution(model);
        var id = new java.util.concurrent.atomic.AtomicInteger();
        for (var route : routes) {
            if (route.getEvents().size() <= 2) {
                continue;
            }
            solution.addRoute(route.getEvents().stream().filter(event -> event.getLoadType() != LoadType.PAUSE)
                    .map(event -> nodes.get(event.getID())).map(node -> {
                        if (node.getSiteType() == SiteType.DEPOT) {
                            return Util.createIdNode(node, id.getAndIncrement());
                        }
                        return node;
                    }).toArray(Node[]::new));
        }
        return solution;
    }

    private Solution insertUnplannedNodes(List<Node> nodes, CompartmentType[] compartments, Metric metric,
                                          XFVRPParameter parameter, StatusManager status) {
        var result = new Solution(null);
        for (var node : nodes) {
            if (node.getSiteType() == SiteType.CUSTOMER) {
                if (node.getInvalidReason() == InvalidReason.NONE) {
                    node.setInvalidReason(InvalidReason.UNPLANNED);
                }
                result.addUnplannedNode(node);
            }
        }
        if (result.getUnplannedNodes().isEmpty()) {
            return null;
        }
        return result;
    }

    private Solution buildSolutionForInvalidNodes(List<Node> nodes, Node depot, XFVRPModel model, StatusManager status) {
        var solution = new Solution(model);
        var blocks = new LinkedHashMap<Integer, List<Node>>();
        for (var node : nodes) {
            if (node.getPresetBlockIdx() == BlockNameConverter.DEFAULT_BLOCK_IDX) {
                solution.addRoute(new Node[]{Util.createIdNode(depot, 0), node, Util.createIdNode(depot, 1)});
            } else {
                blocks.computeIfAbsent(node.getPresetBlockIdx(), key -> new ArrayList<>()).add(node);
            }
        }
        for (var block : blocks.values()) {
            block.sort(Comparator.comparingInt(Node::getPresetBlockPos));
            var route = new ArrayList<Node>();
            route.add(Util.createIdNode(depot, 0));
            route.addAll(block);
            route.add(Util.createIdNode(depot, 1));
            solution.addRoute(route.toArray(Node[]::new));
        }
        return solution;
    }

    private static class InTurnMixedFleetSelector implements IMixedFleetSelector {
        int numberOfRoutes;

        @Override
        public List<RouteReport> getBestRoutes(Vehicle veh, Report rep) {
            List<RouteReport> routes = rep.getRoutes()
                    .stream()
                    .sorted(Comparator.comparingDouble(this::getStopDensity))
                    .collect(Collectors.toList());
            List<RouteReport> bestRoutes = new ArrayList<>();
            for (int i = 0; i < routes.size(); i++) {
                if (i < numberOfRoutes)
                    bestRoutes.add(routes.get(i));
            }
            return bestRoutes;
        }

        private float getStopDensity(RouteReport r) {
            return r.getSummary().getDistance() / r.getSummary().getNbrOfStops();
        }

        public void setNumberOfRoutes(int numberOfRoutes) {
            this.numberOfRoutes = numberOfRoutes;
        }
    }
}
