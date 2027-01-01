package xf.xfvrp.opt.init.precheck;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.Vehicle;
import xf.xfvrp.base.XFVRPParameter;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.opt.init.precheck.CheckedPreset.Route;
import xf.xfvrp.opt.init.solution.PresetSyntax;
import xf.xfvrp.opt.init.solution.PresetSyntax.Block;
import xf.xfvrp.opt.init.solution.pdp.PDPPreset;
import xf.xfvrp.opt.init.solution.vrp.VRPPreset;

import java.util.*;

/** Validates preset syntax and input references without accessing travel metrics. */
public final class PresetPreCheck {

    /** Returns a checked preset, or null when the caller requested an ordinary initial solution. */
    public CheckedPreset check(XFVRPParameter parameter, Node[] nodes, Vehicle[] vehicles) {
        var text = parameter.getPredefinedSolutionString();
        if (text == null) {
            return null;
        }
        var routes = readRoutes(text, parameter.isWithPDP(), nodes, vehicles);
        if (parameter.isWithPDP()) {
            return PDPPreset.parse(routes, nodes);
        }
        return new VRPPreset(routes);
    }

    /** Resolves route heads and validates headed VRP stops; bare VRP blocks keep their warning behavior. */
    public List<Route> readRoutes(String text, boolean pdp, Node[] nodes, Vehicle[] vehicles) {
        var blocks = PresetSyntax.read(text, pdp);
        if (blocks.stream().noneMatch(Block::hasAssignments)) {
            return blocks.stream().map(block -> new Route(stops(block, pdp), false, null, null)).toList();
        }
        var byId = new HashMap<String, Node>();
        for (var node : nodes) {
            byId.put(node.getExternID(), node);
        }
        var byName = new HashMap<String, Vehicle>();
        var reservedVehicles = new HashMap<Vehicle, Integer>();
        var reservedDepots = new HashMap<Node, Integer>();
        for (var vehicle : vehicles) {
            byName.put(vehicle.getName(), vehicle);
        }
        var used = new HashSet<Node>();
        var routes = new ArrayList<Route>(blocks.size());
        for (var block : blocks) {
            var stops = stops(block, pdp);
            if (!pdp) {
                checkVRPStops(block, stops, byId, used);
            }
            Node depot = null;
            Vehicle vehicle = null;
            if (block.hasAssignments()) {
                depot = resolveDepot(block, stops, byId);
                if (depot != null && reservedDepots.merge(depot, 1, Integer::sum) > depot.getMaxNbrOfRoutes()) {
                    throw invalid("Route limit exceeded at depot " + depot.getExternID() + ".");
                }
                if (block.vehicle() != null) {
                    vehicle = byName.get(block.vehicle());
                    if (vehicle == null) {
                        throw invalid("Unknown vehicle ID '" + block.vehicle() + "'.");
                    }
                    if (reservedVehicles.merge(vehicle, 1, Integer::sum) > vehicle.getNbrOfAvailableVehicles()) {
                        throw invalid("Not enough vehicles of type '" + vehicle.getName() + "'.");
                    }
                }
            }
            routes.add(new Route(stops, block.hasAssignments(), depot, vehicle));
        }
        return List.copyOf(routes);
    }

    private List<String> stops(Block block, boolean pdp) {
        if (pdp || block.hasAssignments()) {
            return List.of(block.stops().split(",", -1));
        }
        // Legacy VRP ignores trailing empty stops.
        return List.of(block.stops().split(","));
    }

    /** Bare blocks may skip unknown or repeated stops; a headed route requires every stop to be usable. */
    private void checkVRPStops(Block block, List<String> stops, Map<String, Node> nodes, Set<Node> used) {
        var hasCustomer = false;
        for (var token : stops) {
            var id = token.trim();
            var node = nodes.get(id);
            if (node == null) {
                if (block.hasAssignments()) {
                    throw invalid("Unknown node '" + id + "' in a headed route.");
                }
                continue;
            }
            if (node.getSiteType() == SiteType.DEPOT) {
                continue;
            }
            if (node.getSiteType() == SiteType.CUSTOMER) {
                hasCustomer = true;
            }
            var usable = (node.getSiteType() == SiteType.CUSTOMER || node.isReplenishHub()) && used.add(node);
            if (block.hasAssignments() && !usable) {
                throw invalid("Node '" + id + "' is invalid or already used in the preset.");
            }
        }
        if (block.hasAssignments() && !hasCustomer) {
            throw invalid("A headed VRP route requires a customer stop.");
        }
    }

    /** A headed route uses one depot, named in the head or at either edge of the stop list. */
    private Node resolveDepot(Block block, List<String> stops, Map<String, Node> nodes) {
        Node depot = null;
        if (block.depot() != null) {
            depot = nodes.get(block.depot());
            if (depot == null || depot.getSiteType() != SiteType.DEPOT) {
                throw invalid("Unknown depot ID '" + block.depot() + "'.");
            }
        }
        for (int i = 0; i < stops.size(); i++) {
            var node = nodes.get(stops.get(i).trim());
            if (node == null || node.getSiteType() != SiteType.DEPOT) {
                continue;
            }
            if (i != 0 && i != stops.size() - 1) {
                throw invalid("A headed route cannot contain an interior depot stop.");
            }
            if (depot != null && depot != node) {
                throw invalid("Conflicting depots '" + depot.getExternID() + "' and '" + node.getExternID() + "' on a headed route.");
            }
            depot = node;
        }
        return depot;
    }

    private static XFVRPException invalid(String message) {
        return new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, message);
    }
}
