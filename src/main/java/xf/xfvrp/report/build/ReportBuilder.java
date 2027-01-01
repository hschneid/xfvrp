package xf.xfvrp.report.build;

import xf.xfvrp.base.LoadType;
import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.evaluation.*;
import xf.xfvrp.opt.evaluation.TransferEvaluationPlan.TransferEvent;
import xf.xfvrp.opt.evaluation.TransferEvaluationPlan.TransferRoutePlan;
import xf.xfvrp.report.Event;
import xf.xfvrp.report.Report;
import xf.xfvrp.report.RouteReport;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 *
 *
 * @author hschneid
 *
 */
public class ReportBuilder {

    private final ContextBuilder contextBuilder = new ContextBuilder();

    /** Builds the report on request, evaluating a shared schedule for transfer plans only when needed. */
    public Report getReport(Solution solution) throws XFVRPException {
        if (solution.getModel() == null) {
            return new Report(solution);
        }
        if (solution.hasTransfers()) {
            return getReport(
                    solution,
                    new EvaluationService().evaluateTransferPlan(solution, true)
            );
        } else {
            return getReportWithoutTransfers(solution);
        }
    }

    private Report getReportWithoutTransfers(Solution solution) throws XFVRPException {
        XFVRPModel model = solution.getModel();
        Report rep = new Report(solution);

        Context context = contextBuilder.build(model);
        for (Node[] route : solution) {
            if (FeasibilityAnalzer.checkFeasibility(route).hasServiceStops()) {
                rep.add(getRouteReport(route, context));
            }
        }

        return rep;
    }

    /** Builds the output from the supplied evaluation without running the routes again. */
    private Report getReport(Solution solution, TransferEvaluationPlan evaluation) {
        if (!evaluation.isFeasible() || evaluation.routes().isEmpty()) {
            throw new XFVRPException(XFVRPExceptionType.ILLEGAL_STATE,
                    "A transfer report requires a feasible plan with evaluated times.");
        }
        var report = new Report(solution);
        for (var route : evaluation.routes()) {
            report.add(getScheduledRouteReport(route, solution.getModel()));
        }
        return report;
    }

    private RouteReport getScheduledRouteReport(TransferRoutePlan route, XFVRPModel model) {
        var start = route.transferEvents().getFirst().node();
        var report = new RouteReport(model.getRouteVehicle(start));
        for (int i = 0; i < route.transferEvents().size(); i++) {
            var stop = route.transferEvents().get(i);
            if (stop.pause() > 0) {
                report.addEvaluated(createPauseEvent(stop));
            }
            report.addEvaluated(createScheduledEvent(stop, i == 0));
        }
        report.getSummary().setEvaluatedStopCount(route.stopCount());
        return report;
    }

    /** Translates stored times into the report fields; no time window or load is checked here. */
    private Event createScheduledEvent(TransferEvent transferEvent, boolean first) {
        var node = transferEvent.node();
        var event = new Event(node);
        if (node.isServiceStop()) {
            setAmountsToEvent(event, node.getDemand().clone(), node.getLoadType());
        } else if (first || node.isReplenishHub()) {
            setAmountsToEvent(event, node.getDemand().clone(), LoadType.PRELOAD_AT_DEPOT);
        }
        event.setArrival(transferEvent.arrival());
        event.setDeparture(transferEvent.departure());
        event.setWaiting(transferEvent.start() - transferEvent.arrival());
        event.setService(transferEvent.departure() - transferEvent.start());
        event.setDistance(transferEvent.distance());
        event.setTravelTime(transferEvent.drive());
        event.setDuration(transferEvent.drive() + transferEvent.departure() - transferEvent.arrival());
        return event;
    }

    private Event createPauseEvent(TransferEvent transferEvent) {
        var node = transferEvent.node().copy();
        node.setSiteType(SiteType.PAUSE);
        var event = new Event(node);
        event.setLoadType(LoadType.PAUSE);
        event.setDuration(transferEvent.pause());
        event.setArrival(transferEvent.arrival() - transferEvent.pause());
        event.setDeparture(transferEvent.arrival());
        return event;
    }

    private RouteReport getRouteReport(Node[] route, Context context) throws XFVRPException {
        var model = context.getModel();
        if (model.hasFleet()) {
            context = contextBuilder.buildForRoute(model, route[0]);
        }
        RouteReport routeReport = new RouteReport(context.getVehicle());

        route = ActiveNodeAnalyzer.getActiveNodes(route);
        context.setRouteInfos(RouteInfoBuilder.build(route, context));

        context.setCurrentNode(route[0]);
        routeReport.add(
                beginRoute(route, context),
                context
        );
        context.setNextNode(route[0]);
        for (int i = 1; i < route.length; i++) {
            context.setNextNode(route[i]);

            Event event = createEvent(context);

            drive(context, routeReport);

            fillEvent(event, context);

            routeReport.add(event, context);
        }

        return routeReport;
    }

    private Event beginRoute(Node[] route, Context context) throws XFVRPException {
        Node newDepot = context.getCurrentNode();
        Node nextNode = findNextCustomerNEW(route);

        XFVRPModel model = context.getModel();

        context.createNewRoute(newDepot);

        float earliestDepartureTime = (nextNode != null) ? nextNode.getTimeWindow(0)[0] - context.getMetric().getTime(newDepot, nextNode) : 0;

        // If loading time at depot should be considered, service time of all
        // deliveries at the route is added to starting time at depot
        float loadingTimeAtDepot = 0;
        if(model.getParameter().isWithLoadingTimeAtDepot() && nextNode != null)
            loadingTimeAtDepot = context.getLoadingServiceTimeAtDepot();

        context.setDepartureTimeAtDepot(earliestDepartureTime, loadingTimeAtDepot);

        // Add route start event
        Event e = new Event(newDepot);
        e.setDistance(0);
        e.setArrival(context.getFittingTimeWindow()[0]);
        e.setDeparture(context.getRouteVar()[Context.TIME]);
        e.setService(loadingTimeAtDepot);
        e.setWaiting(0);
        e.setDelay(0);
        e.setLoadType(null);
        e.setTravelTime(0);

        Amount deliveryAmount = Amount.ofDelivery(context.getRouteInfo());
        setAmountsToEvent(e,
                deliveryAmount.getAmounts(),
                LoadType.PRELOAD_AT_DEPOT
        );

        return e;
    }

    private void drive(Context context, RouteReport report) {
        float[] dist = context.getMetric().getDistanceAndTime(context.getLastNode(), context.getCurrentNode());
        context.drive(dist);

        // check max driving time per shift restrictions
        if(context.getDrivingTime() >= context.getVehicle().getMaxDrivingTimePerShift()) {
            context.resetDrivingTime();

            Node waitingNode = context.getCurrentNode().copy();
            waitingNode.setSiteType(SiteType.PAUSE);
            Event e = new Event(waitingNode); // Driver Pause
            e.setDuration(context.getVehicle().getWaitingTimeBetweenShifts());
            e.setLoadType(LoadType.PAUSE);

            report.add(e, context);
        }
    }

    /** Creates an event whose load data distinguishes replenishment from a plain hub visit. */
    private Event createEvent(Context context) {
        var node = context.getCurrentNode();
        var e = new Event(node);

        switch (node.getSiteType()) {
            case HUB:
                if (node.isReplenishHub() && context.getRouteInfo() != null) {
                    setAmountsToEvent(e,
                            Amount.ofDelivery(context.getRouteInfo()).getAmounts(),
                            LoadType.PRELOAD_AT_DEPOT
                    );
                }
                break;
            case CUSTOMER:
                setAmountsToEvent(e,
                        node.getDemand(),
                        node.getLoadType()
                );
                break;
            default: break;
        }

        e.setDelay(context.getRouteVar()[Context.DELAY]);

        return e;
    }

    private void fillEvent(Event event, Context context) {
        float[] dist = context.getMetric().getDistanceAndTime(context.getLastNode(), context.getCurrentNode());
        event.setDistance(dist[0]);
        event.setTravelTime(dist[1]);
        event.setArrival(context.getRouteVar()[Context.TIME]);

        float[] timeWindow = context.getFittingTimeWindow();

        // Depot service time at end depot
        float totalServiceTime = 0;
        if(context.getModel().getParameter().isWithUnloadingTimeAtDepot() &&
                context.getCurrentNode().getSiteType() == SiteType.DEPOT) {
            float unloadingServiceTimeAtDepot = context.getUnLoadingServiceTimeAtDepot();
            context.addToTime(unloadingServiceTimeAtDepot);
            context.addToDuration(unloadingServiceTimeAtDepot);

            totalServiceTime += unloadingServiceTimeAtDepot;
        }

        context.addDelayWithTimeWindow(timeWindow);
        event.setDelay(context.getDelay() - event.getDelay());

        float waitingTime = context.getWaitingTimeAtTimeWindow(timeWindow);

        float serviceTime = context.getServiceTime();
        totalServiceTime += serviceTime;

        context.setTimeToTimeWindow(timeWindow);
        context.addToTime(serviceTime);
        context.addToDuration(serviceTime + waitingTime);

        event.setDeparture(context.getRouteVar()[Context.TIME]);
        event.setService(event.getService() + totalServiceTime);
        event.setWaiting(waitingTime);
        event.setDuration(event.getTravelTime() + waitingTime + event.getService());
    }

    private Node findNextCustomerNEW(Node[] route) {
        for (int i = 1; i < route.length; i++) {
            if(route[i].getSiteType() == SiteType.CUSTOMER)
                return route[i];
        }
        return null;
    }

    private void setAmountsToEvent(Event e, float[] amounts, LoadType loadType) {
        e.setLoadType(loadType);

        if(amounts != null) {
            e.setAmounts(amounts);
        }
    }

}
