package xf.xfvrp.opt.improve.routebased;

import xf.xfvrp.base.Node;
import xf.xfvrp.opt.Solution;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** The affected route slots and their original arrays, in matching order. */
public record ChangedRoutes(int[] routeIndices, Node[][] oldRoutes) {

    private static final ChangedRoutes EMPTY = new ChangedRoutes(new int[0], new Node[0][]);

    /** Returns the result for a move that left all routes unchanged. */
    public static ChangedRoutes empty() {
        return EMPTY;
    }

    /** Records the original array of one replaced route. */
    public static ChangedRoutes of(int routeIdx, Node[] oldRoute) {
        return new ChangedRoutes(new int[]{routeIdx}, new Node[][]{oldRoute});
    }

    /** Records the original arrays of two distinct replaced routes. */
    public static ChangedRoutes of(int firstIdx, Node[] firstOld, int secondIdx, Node[] secondOld) {
        return new ChangedRoutes(new int[]{firstIdx, secondIdx}, new Node[][]{firstOld, secondOld});
    }

    /** Restores the original arrays with fresh route IDs, without restoring their evaluation. */
    public void reverseChange(Solution solution) {
        for (int i = 0; i < routeIndices.length; i++) {
            solution.setRoute(routeIndices[i], oldRoutes[i]);
        }
        solution.resetQualities();
    }
}
