package xf.xfvrp.opt.improve.routebased.move;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.improve.routebased.RouteSearchContext;

import java.util.Queue;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class XFVRPBorderMoveSearchUtil {

    /**
     * Searches all improving steps in search space for a VRP.
     */
    public static void search(Solution solution, Queue<float[]> improvingSteps, boolean isInvertationActive) {
        RouteSearchContext context = new RouteSearchContext(solution);
        int nbrOfRoutes = context.getRoutes().length;
        for (int srcRtIdx = 0; srcRtIdx < nbrOfRoutes; srcRtIdx++) {
            for (int dstRtIdx = 0; dstRtIdx < nbrOfRoutes; dstRtIdx++) {
                searchDirectedRoutePair(context, improvingSteps, srcRtIdx, dstRtIdx, isInvertationActive);
            }
        }
    }

    /**
     * Searches improving border-move steps from srcRtIdx to dstRtIdx (one direction).
     */
    public static void searchDirectedRoutePair(Solution solution, Queue<float[]> improvingSteps, int srcRtIdx, int dstRtIdx, boolean isInvertationActive) {
        searchDirectedRoutePair(new RouteSearchContext(solution), improvingSteps, srcRtIdx, dstRtIdx, isInvertationActive);
    }

    public static void searchDirectedRoutePair(RouteSearchContext context, Queue<float[]> improvingSteps, int srcRtIdx, int dstRtIdx, boolean isInvertationActive) {
        Node[][] routes = context.getRoutes();
        Node[] srcRoute = routes[srcRtIdx];
        Node[] dstRoute = routes[dstRtIdx];
        if (srcRoute.length < 3 || dstRoute.length < 2) return;

        Solution solution = context.getSolution();
        float[] srcEdges = context.getOptimizationDistances(srcRtIdx);
        float[] dstEdges = context.getOptimizationDistances(dstRtIdx);
        boolean sameRoute = srcRtIdx == dstRtIdx;

        for (int srcPos = 1; srcPos < srcRoute.length - 1; srcPos++) {
            if (srcRoute[srcPos].getSiteType() == SiteType.DEPOT)
                continue;

            // Move before SRC to start of DST
            if (!sameRoute)
                searchInRoutes(solution, srcRoute, dstRoute, srcEdges, dstEdges,
                        srcRtIdx, dstRtIdx, 1, 1, srcPos - 1, improvingSteps, isInvertationActive);

            // Move before SRC to end of DST
            searchInRoutes(solution, srcRoute, dstRoute, srcEdges, dstEdges,
                    srcRtIdx, dstRtIdx, 1, dstRoute.length - 1, srcPos - 1, improvingSteps, isInvertationActive);

            // Move after SRC to start of DST
            searchInRoutes(solution, srcRoute, dstRoute, srcEdges, dstEdges,
                    srcRtIdx, dstRtIdx, srcPos, 1, srcRoute.length - srcPos - 2, improvingSteps, isInvertationActive);

            // Move after SRC to end of DST
            if (!sameRoute)
                searchInRoutes(solution, srcRoute, dstRoute, srcEdges, dstEdges,
                        srcRtIdx, dstRtIdx, srcPos, dstRoute.length - 1, srcRoute.length - srcPos - 2, improvingSteps, isInvertationActive);
        }
    }

    private static void searchInRoutes(Solution solution, Node[] srcRoute, Node[] dstRoute, float[] srcEdges, float[] dstEdges,
                                       int srcRtIdx, int dstRtIdx, int srcPos, int dstPos, int segmentLength, Queue<float[]> improvingSteps, boolean isInvertationActive) {
        // Prevent Non-sense move
        if (srcRtIdx == dstRtIdx && dstPos - (srcPos + segmentLength) == 1)
            return;

        if (srcRtIdx == dstRtIdx && srcPos == dstPos)
            return;

        XFVRPMoveSearchUtil.searchInRoutes(solution, srcRoute, dstRoute, srcEdges, dstEdges,
                srcRtIdx, dstRtIdx, srcPos, dstPos, segmentLength, improvingSteps, isInvertationActive);
    }
}
