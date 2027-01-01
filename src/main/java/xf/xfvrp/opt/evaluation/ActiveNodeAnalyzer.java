package xf.xfvrp.opt.evaluation;

import xf.xfvrp.base.Node;

import static xf.xfvrp.base.SiteType.DEPOT;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class ActiveNodeAnalyzer {

    /**
     * Searches the route for nodes that can be ignored during evaluation, for example
     * unused depot markers or unnecessary replenishments. Replenish hubs can be redundant
     * next to depots or other replenish hubs; the rule does not apply to transfer operations.
     *
     * @return the active nodes in their original order; may return the input if no stops were filtered
     */
    public static Node[] getActiveNodes(Node[] route) {
        boolean[] activeFlags = new boolean[route.length];
        if (route.length == 0)
            return new Node[0];
        if (route.length == 2 && route[0].getSiteType() == DEPOT && route[1].getSiteType() == DEPOT)
            return route;

        int lastNodeIdx = 0;
        Node lastNode = route[lastNodeIdx];
        activeFlags[0] = true;
        int nbrOfInactiveNodes = 0;
        for (int i = 1; i < activeFlags.length; i++) {
            activeFlags[i] = true;

            Node currNode = route[i];

            if (currNode.getSiteType() == DEPOT &&
                    lastNode.getSiteType() == DEPOT) {
                activeFlags[lastNodeIdx] = false;
                nbrOfInactiveNodes++;
            } else if (lastNode.isReplenishHub() && (currNode.getSiteType() == DEPOT || currNode.isReplenishHub())) {
                activeFlags[lastNodeIdx] = false;
                nbrOfInactiveNodes++;
            } else if (currNode.isReplenishHub() && lastNode.getSiteType() == DEPOT) {
                activeFlags[i] = false;
                nbrOfInactiveNodes++;
            }

            if (activeFlags[i]) {
                lastNode = currNode;
                lastNodeIdx = i;
            }
        }
        // Start depot is always active
        if (!activeFlags[0]) nbrOfInactiveNodes--;
        activeFlags[0] = true;

        if (nbrOfInactiveNodes == 0) {
            return route;
        }
        return extract(route, activeFlags, nbrOfInactiveNodes);
    }

    private static Node[] extract(Node[] route, boolean[] activeFlags, int nbrOfInactiveNodes) {
        Node[] activeRoute = new Node[route.length - nbrOfInactiveNodes];

        int activeRouteIdx = 0;
        for (int oldRouteIdx = 0; oldRouteIdx < route.length; oldRouteIdx++) {
            if (activeFlags[oldRouteIdx])
                activeRoute[activeRouteIdx++] = route[oldRouteIdx];
        }

        return activeRoute;
    }
}
