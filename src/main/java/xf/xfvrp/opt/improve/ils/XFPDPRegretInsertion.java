package xf.xfvrp.opt.improve.ils;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.evaluation.EvaluationService;
import xf.xfvrp.opt.improve.routebased.move.XFPDPMoveUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 * <p>
 * Regret-k repair using the cheapest feasible insertion per distinct route.
 */
final class XFPDPRegretInsertion {

    private static final Comparator<Insertion> BY_COST = Comparator.comparingDouble(Insertion::cost);
    private static final Comparator<Choice> BY_PRIORITY = Comparator.comparingInt(Choice::missingAlternatives)
            .thenComparingDouble(Choice::regret)
            .thenComparingDouble(choice -> -choice.insertion().cost());

    private final int order;
    private final EvaluationService evaluator;

    XFPDPRegretInsertion(int order, EvaluationService evaluator) {
        if (order < 2) throw new IllegalArgumentException("Regret order must be at least 2");
        this.order = order;
        this.evaluator = evaluator;
    }

    /** Repairs in place. The caller must discard the candidate on failure. */
    boolean repair(Solution candidate, List<Shipment> shipments) {
        Node[][] routes = candidate.getRoutes();
        // Trial insertions check only the changed route, not routes still awaiting repair.
        Solution probe = new Solution(candidate.getModel());
        Insertion[][] options = new Insertion[shipments.size()][routes.length];
        for (int s = 0; s < shipments.size(); s++) {
            for (int r = 0; r < routes.length; r++) {
                options[s][r] = bestInsertion(probe, routes[r], r, shipments.get(s));
            }
        }

        for (int left = shipments.size(); left > 0; left--) {
            Choice choice = choose(options);
            if (choice == null) return false;

            Insertion insertion = choice.insertion();
            int r = insertion.route();
            candidate.setRoute(r, insertion.nodes());
            options[choice.shipment()] = null;

            // A committed pair only changes the alternatives on its own route.
            for (int s = 0; s < options.length; s++) {
                if (options[s] != null) options[s][r] = bestInsertion(probe, routes[r], r, shipments.get(s));
            }
        }
        return true;
    }

    private Choice choose(Insertion[][] options) {
        Choice bestActive = null;
        Choice bestEmpty = null;
        for (int s = 0; s < options.length; s++) {
            if (options[s] == null) continue;
            List<Insertion> active = new ArrayList<>();
            List<Insertion> empty = new ArrayList<>();
            for (Insertion insertion : options[s]) {
                if (insertion != null) (insertion.opensRoute() ? empty : active).add(insertion);
            }
            if (!active.isEmpty()) {
                Choice choice = rank(s, active);
                if (bestActive == null || BY_PRIORITY.compare(choice, bestActive) > 0) bestActive = choice;
            } else if (!empty.isEmpty()) {
                Choice choice = rank(s, empty);
                if (bestEmpty == null || BY_PRIORITY.compare(choice, bestEmpty) > 0) bestEmpty = choice;
            }
        }
        // Only open a route when no remaining pair has a feasible insertion into an active route.
        return bestActive != null ? bestActive : bestEmpty;
    }

    private Choice rank(int shipment, List<Insertion> alternatives) {
        alternatives.sort(BY_COST);
        Insertion best = alternatives.getFirst();
        double regret = 0;
        int considered = Math.min(order, alternatives.size());
        for (int i = 1; i < considered; i++) {
            regret += alternatives.get(i).cost() - best.cost();
        }
        return new Choice(shipment, best, order - considered, regret);
    }

    private Insertion bestInsertion(Solution probe, Node[] route, int routeIdx, Shipment shipment) {
        if (route.length < 2) return null;
        XFVRPModel model = probe.getModel();
        boolean opensRoute = Arrays.stream(route).noneMatch(node -> node.getSiteType() == SiteType.CUSTOMER);
        double baseCost = 0;
        if (opensRoute) {
            for (int i = 1; i < route.length; i++) baseCost += model.getDistance(route[i - 1], route[i]);
        }

        List<Position> positions = new ArrayList<>();
        for (int p = 1; p < route.length; p++) {
            for (int d = p; d < route.length; d++) {
                positions.add(new Position(p, d, baseCost + insertionCost(route, shipment, p, d, model)));
            }
        }
        positions.sort(Comparator.comparingDouble(Position::cost));
        for (Position position : positions) {
            Node[] withPair = XFPDPMoveUtil.insertPair(route, shipment.pickup(), shipment.delivery(),
                    position.pickup(), position.delivery());
            probe.setRoute(0, withPair);
            if (evaluator.check(probe).getPenalty() == 0) {
                return new Insertion(routeIdx, withPair, opensRoute, position.cost());
            }
        }
        return null;
    }

    private double insertionCost(Node[] route, Shipment shipment, int p, int d, XFVRPModel model) {
        Node pickup = shipment.pickup();
        Node delivery = shipment.delivery();
        if (p == d) {
            return model.getDistance(route[p - 1], pickup) + model.getDistance(pickup, delivery)
                    + model.getDistance(delivery, route[p]) - model.getDistance(route[p - 1], route[p]);
        }
        return model.getDistance(route[p - 1], pickup) + model.getDistance(pickup, route[p])
                - model.getDistance(route[p - 1], route[p]) + model.getDistance(route[d - 1], delivery)
                + model.getDistance(delivery, route[d]) - model.getDistance(route[d - 1], route[d]);
    }

    record Shipment(Node pickup, Node delivery) {}

    private record Choice(int shipment, Insertion insertion, int missingAlternatives, double regret) {}

    private record Insertion(int route, Node[] nodes, boolean opensRoute, double cost) {}

    private record Position(int pickup, int delivery, double cost) {}
}
