package xf.xfvrp.opt.evaluation;

import xf.xfvrp.base.*;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.preset.BlockNameConverter;
import xf.xfvrp.base.quality.RouteQuality;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.evaluation.TransferEvaluationPlan.TransferEvent;

import java.util.BitSet;
import java.util.List;

import static xf.xfvrp.opt.evaluation.TransferEvaluationService.InvalidPlan;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 *
 * @author hschneid
 */
public class EvaluationService {

    private final ContextBuilder contextBuilder = new ContextBuilder();

    /**
     * Evaluates the costs and validates the restrictions of the given solution.
     * The costs include driven distance. The first and last node of a route must be a depot.
     * A plan with explicit transfers also needs a common timetable and a hub storage check;
     * a failed transfer plan has a penalty. No reporting data is collected here.
     */
    public Quality check(Solution solution) throws XFVRPException {
        if (solution.hasTransfers()) {
            // Extended evaluation because of interdependencies between routes (time windows, capacity, etc.)
            // Qualities per route are updated in solution
            var evaluationResult = evaluateTransferPlan(solution, false);
            if (!evaluationResult.isFeasible()) {
                var q = new Quality();
                q.addPenalty(1, Quality.PENALTY_REASON_TRANSFER);
                return q;
            }
        } else {
            // Classic evaluation with route by route
            // Qualities per route are updated in solution
            checkRoutes(solution, contextBuilder.build(solution.getModel()));
        }
        return new Quality(solution.getQuality());
    }

    /**
     * Schedules fixed sequences with explicit transfers and retains the times for later
     * reporting. A rejected plan has no schedule and does not update route qualities.
     */
    public TransferEvaluationPlan evaluateTransferPlan(Solution solution, boolean captureTime) {
        return TransferEvaluationService.evaluate(solution, this, contextBuilder, captureTime);
    }

    /** Checks one independent route without allocating an index array. */
    public Quality check(Solution solution, int routeIdx) throws XFVRPException {
        assertIndependentRoutes(solution);
        checkChangedRoute(routeIdx, solution, contextBuilder.build(solution.getModel()));
        return new Quality(solution.getQuality());
    }

    /**
     * Checks the listed independent routes and returns the updated solution quality.
     * Each route is checked and saved for undo once, using its assigned vehicle type.
     * Partial evaluation does not apply to transfers because waiting and storage depend on other routes.
     */
    public Quality check(Solution solution, int... routeIndices) throws XFVRPException {
        assertIndependentRoutes(solution);
        if (routeIndices.length == 0) {
            return new Quality(solution.getQuality());
        }

        routeIndices = removeDuplicates(routeIndices);
        var context = contextBuilder.build(solution.getModel());
        for (int i = 0; i < routeIndices.length; i++) {
            var route = routeIndices[i];
            checkChangedRoute(route, solution, context);
        }

        return new Quality(solution.getQuality());
    }

    private static int[] removeDuplicates(int[] routeIndices) {
        BitSet set = new BitSet();
        for (int i = 0; i < routeIndices.length; i++) {
            set.set(routeIndices[i]);
        }
        routeIndices = set.stream().toArray();
        return routeIndices;
    }

    private static void assertIndependentRoutes(Solution solution) {
        if (solution.hasTransfers()) {
            throw new UnsupportedOperationException("Transfer plans require full evaluation.");
        }
    }

    private void checkChangedRoute(int routeIdx, Solution solution, Context context) {
        solution.invalidateRouteQuality(routeIdx);
        checkAndUpdateRoutes(routeIdx, solution, context);
    }

    private void checkRoutes(Solution solution, Context context) throws XFVRPException {
        Node[][] routes = solution.getRoutes();

        for (int i = 0, routesLength = routes.length; i < routesLength; i++) {
            checkAndUpdateRoutes(i, solution, context);
        }
    }

    private void checkAndUpdateRoutes(int routeIdx, Solution solution, Context context) throws XFVRPException {
        Node[] route = solution.getRoutes()[routeIdx];
        if (route.length == 0) {
            solution.setRouteQuality(routeIdx, new RouteQuality(-1, null));
            return;
        }

        var feasibility = FeasibilityAnalzer.checkFeasibility(route);
        if (solution.getModel().hasFleet()) {
            if (!feasibility.hasServiceStops()) {
                solution.setRouteQuality(routeIdx, new RouteQuality(-1, null));
                return;
            }
            context = contextBuilder.buildForRoute(solution.getModel(), route[0]);
        }
        Quality routeQuality = checkRoute(routeIdx, route, context, feasibility.hasTransfer());

        solution.setRouteQuality(routeIdx, routeQuality);
    }

    /**
     * Checks a route in isolation. For transfers, this is a necessary check only:
     * it does not verify matching operations, shared storage, or the resulting wait at each stop.
     */
    public boolean isRouteLocallyFeasible(Node[] route, XFVRPModel model, Vehicle vehicle) {
        return isRouteLocallyFeasible(route, model, vehicle, FeasibilityAnalzer.checkFeasibility(route));
    }

    /** Checks a candidate using the report from a prior shape check of the same route. */
    public boolean isRouteLocallyFeasible(Node[] route, XFVRPModel model, Vehicle vehicle, FeasibilityReport feasibility) {
        try {
            var context = contextBuilder.build(model, vehicle);
            return checkRoute(0, route, context, feasibility.hasTransfer()).getPenalty() == 0;
        } catch (InvalidPlan e) {
            return false;
        }
    }

    private Quality checkRoute(int routeIdx, Node[] route, Context context, boolean transfer) throws XFVRPException {
        RouteQuality q = new RouteQuality(routeIdx, null);

        if (transfer) {
            TransferEvaluationService.checkTransferRouteStops(route);
        }
        route = ActiveNodeAnalyzer.getActiveNodes(route);
        initializeRoute(route, context, transfer, null);

        for (int i = 1; i < route.length; i++) {
            evaluateStop(q, context, route[i], transfer, 0, null, false);
        }

        // Check of block preset penalty after last node
        int penalty = context.checkPresetBlockCount();
        q.addPenalty(penalty, Quality.PENALTY_REASON_PRESETTING);

        return q;
    }

    /** Advances one route by a stop, with an optional release from another route. */
    float evaluateStop(Quality q, Context ctx, Node node, boolean transferRoute, float release, List<TransferEvent> transferEvents) {
        return evaluateStop(q, ctx, node, transferRoute, release, transferEvents, true);
    }

    private float evaluateStop(Quality q, Context ctx, Node node, boolean transferRoute, float release,
                               List<TransferEvent> transferEvents, boolean checkTransferWait) {
        ctx.setNextNode(node);

        // Times and distances
        drive(ctx);

        // Count each stop at a different location.
        checkStop(ctx);

        // Driver time restrictions for European drivers
        var pause = checkDriverRestrictions(ctx);
        var arrival = ctx.getRouteVar()[Context.TIME];
        var service = ctx.getServiceTime();

        // Time window constraint for VRPTW and the release of transferred cargo
        var start = checkTimeWindow(q, ctx, arrival, service, transferRoute, release, checkTransferWait);

        // Load, unload or replenish the amount on the vehicle.
        loadAmounts(ctx);

        // Presets
        checkPreset(q, ctx);

        // Finalize the route when it reaches the next depot.
        if (node.getSiteType() == SiteType.DEPOT) {
            finishRoute(q, ctx);
        }
        if (transferEvents != null) {
            var travel = ctx.getLastDrivenDistance();
            var rest = 0f;
            if (pause) {
                rest = ctx.getVehicle().getWaitingTimeBetweenShifts();
            }
            transferEvents.add(new TransferEvent(node, arrival, start, ctx.getRouteVar()[Context.TIME], travel[0], travel[1], rest));
        }
        return start;
    }

    /** Initializes a route and records its departure before any transfer wait is known. */
    void initializeRoute(Node[] route, Context ctx, boolean transferRoute, List<TransferEvent> transferEvents) {
        var depot = route[0];
        ctx.setRouteInfos(RouteInfoBuilder.build(route, ctx));
        ctx.setCurrentNode(depot);
        if (transferRoute) {
            ctx.createNewRoute(depot);
            var start = depot.findServiceStart(0, 0);
            if (!Float.isFinite(start)) {
                throw new InvalidPlan("No departure window at depot " + depot.getExternID() + ".");
            }
            ctx.setDepartureTimeAtDepot(start, 0);
        } else {
            beginRoute(depot, findNextCustomer(route), ctx);
        }
        ctx.setNextNode(depot);

        if (transferEvents != null) {
            var departure = ctx.getRouteVar()[Context.TIME];
            var start = departure - ctx.getDuration();
            transferEvents.add(new TransferEvent(depot, start, start, departure, 0, 0, 0));
        }
    }

    private void checkStop(Context context) {
        if (context.getCurrentNode().isServiceStop())
            context.addStop();

        if (context.getLastNode().isServiceStop()
                && context.getCurrentNode().isServiceStop()
                && context.getLastDrivenDistance()[0] == 0)
            context.removeStop();
    }

    /**
     * Loads, unloads or replenishes the amount on the vehicle. Transfers change the
     * load just like customer operations; only a replenish hub can reset compartments.
     */
    private void loadAmounts(Context context) {
        var node = context.getCurrentNode();
        if (node.isReplenishHub()) {
            context.resetAmountsOfRoute();
        } else if (node.isServiceStop()) {
            for (var amount : context.getAmountsOfRoute()) {
                amount.addAmount(node.getDemand(), node.getLoadType());
            }
        }
    }

    private float checkTimeWindow(Quality q, Context context, float serviceTime) {
        Node currentNode = context.getCurrentNode();
        XFVRPModel model = context.getModel();

        // Service time at depot should be considered into time window
        if (model.getParameter().isWithUnloadingTimeAtDepot() && currentNode.getSiteType() == SiteType.DEPOT) {
            float depotServiceTime = context.getUnLoadingServiceTimeAtDepot();
            context.addToTime(depotServiceTime);
            context.addToDuration(depotServiceTime);
        }

        float[] timeWindow = context.getFittingTimeWindow();

        context.addDelayWithTimeWindow(timeWindow);

        // Wenn der letzte Knoten ein Depot war, wird die
        // Wartezeit nicht mitberechnet, die er h�tte sp�ter abfahren k�nnen
        float waiting = context.getWaitingTimeAtTimeWindow(timeWindow);

        // Check maxWaiting penalty
        if (waiting > context.getVehicle().getMaxWaitingTime())
            q.addPenalty(1, Quality.PENALTY_REASON_DURATION);

        context.setTimeToTimeWindow(timeWindow);
        var start = context.getRouteVar()[Context.TIME];
        context.addToTime(serviceTime);
        context.addToDuration(serviceTime + waiting);
        return start;
    }

    /** Waits for both the window and transfer release, then fits the entire operation. */
    private float checkFullServiceWindow(Context ctx, float arrival, float release, float service, boolean checkWait) {
        var node = ctx.getCurrentNode();
        var start = node.findServiceStart(Math.max(arrival, release), service);
        if (!Float.isFinite(start)) {
            throw new InvalidPlan("No service window fits the operation at " + node.getExternID() + ".");
        }
        var waiting = start - arrival;
        if (checkWait && waiting > ctx.getVehicle().getMaxWaitingTime()) {
            throw new InvalidPlan("Waiting time limit exceeded at " + node.getExternID() + ".");
        }
        ctx.getRouteVar()[Context.TIME] = start + service;
        ctx.addToDuration(waiting + service);
        return start;
    }

    /**
     * Checks for a lot of preset restrictions or prepare
     * for later preset restriction checks.
     */
    private void checkPreset(Quality q, Context context) {
        Node currNode = context.getCurrentNode();

        int blockIndex = currNode.getPresetBlockIdx();

        // Only for non default blocks
        if (blockIndex > BlockNameConverter.DEFAULT_BLOCK_IDX) {
            int penalty = context.setAndCheckPresetBlock(blockIndex);
            q.addPenalty(penalty, Quality.PENALTY_REASON_PRESETTING);
        }

        // Sequence rank of current node must be greater or equal than last node
        if (blockIndex >= BlockNameConverter.DEFAULT_BLOCK_IDX) {
            int penalty = context.setAndCheckPresetSequence(blockIndex);
            q.addPenalty(penalty, Quality.PENALTY_REASON_PRESETTING);
        }

        // Set information for black listed nodes restriction (currently only for customer)
        context.setPresetRouting();

        // Check PresetPosition restriction
        // If last and current node have blocks and blocks are same then a non-default position must be in right order
        int penalty = context.checkPresetPosition();
        q.addPenalty(penalty, Quality.PENALTY_REASON_PRESETTING);

        // Check Preset Depot
        // If current depot is not in the preset depot list of customer
        penalty = context.checkPresetDepot();
        q.addPenalty(penalty, Quality.PENALTY_REASON_PRESETTING);
    }

    private boolean checkDriverRestrictions(Context context) {
        // check max driving time per shift restrictions
        if (context.getDrivingTime() >= context.getVehicle().getMaxDrivingTimePerShift()) {
            context.resetDrivingTime();
            return true;
        }
        return false;
    }

    private void drive(Context context) {
        float[] dist = context.getMetric().getDistanceAndTime(context.getLastNode(), context.getCurrentNode());

        context.drive(dist);
    }

    private void finishRoute(Quality q, Context context) {
        Vehicle v = context.getVehicle();

        float capacityPenalty = context.checkCapacities();
        float stopCountPenalty = Math.max(0, context.getNbrOfStops() - v.getMaxStopCount());
        float durationPenalty = Math.max(0, context.getDuration() - v.getMaxRouteDuration());
        float delayPenalty = context.getDelay();

        q.addPenalty(capacityPenalty, Quality.PENALTY_REASON_CAPACITY);
        q.addPenalty(stopCountPenalty, Quality.PENALTY_REASON_STOPCOUNT);
        q.addPenalty(delayPenalty, Quality.PENALTY_REASON_DELAY);
        q.addPenalty(durationPenalty, Quality.PENALTY_REASON_DURATION);

        addRouteCosts(q, context, v);

        // Check for black listed nodes on route
        // Afterwards reset the arrays for next route
        int penalty = context.checkPresetBlackList();
        q.addPenalty(penalty, Quality.PENALTY_REASON_BLACKLIST);
    }

    private float checkTimeWindow(Quality quality, Context context, float arrival, float service, boolean transfer,
                                  float release, boolean checkTransferWait) {
        if (transfer) {
            return checkFullServiceWindow(context, arrival, release, service, checkTransferWait);
        }
        return checkTimeWindow(quality, context, service);
    }

    /** Adds the distance and fixed costs, preserving the legacy distance objective for unassigned starts. */
    private void addRouteCosts(Quality quality, Context context, Vehicle vehicle) {
        var distanceCost = context.getLength();
        if (context.getCurrentDepot().getVehicle() != null) {
            distanceCost *= vehicle.getVarCost();
        }
        quality.addCost(distanceCost);
        if (context.getNbrOfStops() > 0) {
            quality.addCost(vehicle.getFixCost());
        }
    }

    private void beginRoute(Node newDepot, Node nextNode, Context context) throws XFVRPException {
        XFVRPModel model = context.getModel();

        context.createNewRoute(newDepot);

        float earliestDepartureTime = (nextNode != null) ? nextNode.getTimeWindow(0)[0] - context.getMetric().getTime(newDepot, nextNode) : 0;

        // If loading time at depot should be considered, service time of all
        // deliveries at the route is added to starting time at depot
        float loadingTimeAtDepot = 0;
        if (model.getParameter().isWithLoadingTimeAtDepot() && nextNode != null)
            loadingTimeAtDepot = context.getLoadingServiceTimeAtDepot();

        context.setDepartureTimeAtDepot(earliestDepartureTime, loadingTimeAtDepot);
    }

    private Node findNextCustomer(Node[] route) {
        for (int i = 1; i < route.length; i++) {
            if (route[i].getSiteType() == SiteType.CUSTOMER)
                return route[i];
        }
        return null;
    }
}
