package xf.xfvrp.opt.improve.routebased.move;

import xf.xfvrp.base.Node;
import xf.xfvrp.opt.Solution;

import java.util.Arrays;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Reusable index of the selected shipment's legs. A valid chain visits each tour at most once. */
final class PDPTransShipmentChainService {

    private static final int ROUTE = 0, LOAD = 1, UNLOAD = 2, DISCARD = 3, LEG_SIZE = 4;
    private int[] legs = new int[LEG_SIZE * 4];
    private int size;

    /** Collects just the selected shipment in slot order; transfer IDs determine its chain order. */
    int collect(Solution solution, int src, int ship, int load, int unload) {
        size = 0;
        var source = -1;
        var routes = solution.getRoutes();
        for (int slot = 0; slot < routes.length; slot++) {
            if (slot == src) {
                source = size;
                addLeg(src, load, unload);
            } else if (solution.hasTransfers(slot)) {
                var route = routes[slot];
                var first = findStop(route, ship, 1, 1);
                if (first >= 0) {
                    addLeg(slot, first, findStop(route, ship, first + 1, 1));
                }
            }
        }
        return source;
    }

    /** Finds the next operation in this shipment, without assigning any meaning to intervening stops. */
    static int findStop(Node[] route, int ship, int start, int step) {
        for (int i = start; i > 0 && i < route.length - 1; i += step) {
            var node = route[i];
            if (node.getShipmentIdx() == ship && node.isServiceStop()) {
                return i;
            }
        }
        return -1;
    }

    /** Follows handoffs from the moved end, marking preceding legs for removal if the target is reached. */
    int follow(Node[][] routes, int srcLeg, int target, boolean pickup) {
        var leg = srcLeg;
        while (route(leg) != target) {
            var next = nextHandoff(routes, leg, pickup);
            if (next < 0) {
                break;
            }
            legs[leg + DISCARD] = 1;
            leg = next;
        }
        return leg;
    }

    /** Returns the leg reached by the handoff, or -1 at the customer end of the chain. */
    int nextHandoff(Node[][] routes, int leg, boolean pickup) {
        var edge = UNLOAD;
        var match = LOAD;
        if (!pickup) {
            edge = LOAD;
            match = UNLOAD;
        }
        var key = routes[route(leg)][legs[leg + edge]].getTransferId();
        if (key == null) {
            return -1;
        }
        return matchingLeg(routes, key, match);
    }

    private int matchingLeg(Node[][] routes, String key, int match) {
        for (int leg = 0; leg < size; leg += LEG_SIZE) {
            if (key.equals(routes[route(leg)][legs[leg + match]].getTransferId())) {
                return leg;
            }
        }
        throw new IllegalArgumentException("The selected shipment does not have a matching transfer operation.");
    }

    private void addLeg(int slot, int load, int unload) {
        if (size == legs.length) {
            legs = Arrays.copyOf(legs, legs.length * 2);
        }
        legs[size + ROUTE] = slot;
        legs[size + LOAD] = load;
        legs[size + UNLOAD] = unload;
        legs[size + DISCARD] = 0;
        size += LEG_SIZE;
    }

    int end() {
        return size;
    }

    int next(int leg) {
        return leg + LEG_SIZE;
    }

    int route(int leg) {
        return legs[leg + ROUTE];
    }

    int load(int leg) {
        return legs[leg + LOAD];
    }

    int unload(int leg) {
        return legs[leg + UNLOAD];
    }

    boolean discarded(int leg) {
        return legs[leg + DISCARD] != 0;
    }
}
