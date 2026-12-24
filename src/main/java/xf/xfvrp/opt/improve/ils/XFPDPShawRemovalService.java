package xf.xfvrp.opt.improve.ils;

import xf.xfvrp.base.LoadType;
import xf.xfvrp.base.Node;
import xf.xfvrp.base.NormalizeSolutionService;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.improve.ils.XFPDPRegretInsertion.Shipment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 * <p>
 * Shaw-style removal of related shipments followed by regret insertion.
 */
public class XFPDPShawRemovalService extends XFVRPOptBase implements XFRandomChangeService {

    private static final int MAX_REMOVALS = 5;
    private static final double RANK_BIAS = 6;
    private static final int REGRET_ORDER = 2;

    private XFPDPShawRelatedness relatedness;

    @Override
    public Solution change(Solution solution) {
        return execute(solution);
    }

    @Override
    protected Solution execute(Solution solution) {
        List<Shipment> shipments = findShipments(solution);
        if (shipments.size() < 2) {
            return solution;
        }

        List<Shipment> removed = chooseRelatedShipments(shipments, solution.getModel());
        Solution candidate = solution.copy();
        removeShipments(candidate, removed);

        Collections.shuffle(removed, rand);
        if (!new XFPDPRegretInsertion(REGRET_ORDER, evaluationService).repair(candidate, removed)) {
            return solution;
        }

        // Delete empty routes and their cached costs before the full evaluation.
        NormalizeSolutionService.normalizeRoute(candidate);
        return check(candidate).getPenalty() == 0 ? candidate : solution;
    }

    private List<Shipment> findShipments(Solution solution) {
        List<Shipment> shipments = new ArrayList<>();
        for (Node[] route : solution.getRoutes()) {
            Map<Integer, Node> open = new HashMap<>();
            for (Node node : route) {
                if (node.getSiteType() != SiteType.CUSTOMER) continue;
                if (node.getLoadType() == LoadType.PICKUP) {
                    open.put(node.getShipmentIdx(), node);
                } else if (node.getLoadType() == LoadType.DELIVERY) {
                    Node pickup = open.remove(node.getShipmentIdx());
                    if (pickup != null) shipments.add(new Shipment(pickup, node));
                }
            }
        }
        return shipments;
    }

    private List<Shipment> chooseRelatedShipments(List<Shipment> remaining, XFVRPModel model) {
        if (relatedness == null || relatedness.getModel() != model) {
            relatedness = new XFPDPShawRelatedness(model);
        }
        int count = Math.min(MAX_REMOVALS, remaining.size());
        List<Shipment> removed = new ArrayList<>(count);
        removed.add(remaining.remove(rand.nextInt(remaining.size())));
        while (removed.size() < count) {
            Shipment anchor = removed.get(rand.nextInt(removed.size()));
            remaining.sort(Comparator.comparingDouble(shipment -> relatedness.score(
                    anchor.pickup(), anchor.delivery(), shipment.pickup(), shipment.delivery())));
            int rank = (int) (Math.pow(rand.nextDouble(), RANK_BIAS) * remaining.size());
            removed.add(remaining.remove(rank));
        }
        return removed;
    }

    private void removeShipments(Solution solution, List<Shipment> removed) {
        Set<Node> stops = new HashSet<>();
        for (Shipment shipment : removed) {
            stops.add(shipment.pickup());
            stops.add(shipment.delivery());
        }
        Node[][] routes = solution.getRoutes();
        for (int i = 0; i < routes.length; i++) {
            Node[] route = routes[i];
            Node[] remaining = Arrays.stream(route).filter(node -> !stops.contains(node)).toArray(Node[]::new);
            if (remaining.length != route.length) solution.setRoute(i, remaining);
        }
    }
}
