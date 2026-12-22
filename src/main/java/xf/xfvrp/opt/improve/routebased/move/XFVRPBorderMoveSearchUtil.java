package xf.xfvrp.opt.improve.routebased.move;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.improve.routebased.RouteEdgeDistances;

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
        Node[][] routes = solution.getRoutes();
        float[][] edges = RouteEdgeDistances.optimizationDistances(solution);

        int nbrOfRoutes = routes.length;
        for (int srcRtIdx = 0; srcRtIdx < nbrOfRoutes; srcRtIdx++) {
            Node[] srcRoute = routes[srcRtIdx];
            if(srcRoute.length == 0)
                continue;
            float[] srcEdges = edges[srcRtIdx];

            for (int dstRtIdx = 0; dstRtIdx < nbrOfRoutes; dstRtIdx++) {
                Node[] dstRoute = routes[dstRtIdx];
                if(dstRoute.length == 0)
                    continue;
                float[] dstEdges = edges[dstRtIdx];

                var sameRoute = srcRtIdx == dstRtIdx;

                for (int srcPos = 1; srcPos < routes[srcRtIdx].length - 1; srcPos++) {
                    if(srcRoute[srcPos].getSiteType() == SiteType.DEPOT)
                        continue;

                    // Move before SRC to start of DST
                    if(!sameRoute)
                        searchInRoutes(
                                solution,
                                srcRoute, dstRoute,
                                srcEdges, dstEdges,
                                srcRtIdx, dstRtIdx,
                                1,
                                1, srcPos - 1,
                                improvingSteps, isInvertationActive);

                    // Move before SRC to end of DST
                    searchInRoutes(
                            solution,
                            srcRoute, dstRoute,
                            srcEdges, dstEdges,
                            srcRtIdx, dstRtIdx,
                            1,
                            dstRoute.length - 1, srcPos - 1,
                            improvingSteps, isInvertationActive);

                    // Move after SRC to start of DST
                    searchInRoutes(
                            solution,
                            srcRoute, dstRoute,
                            srcEdges, dstEdges,
                            srcRtIdx, dstRtIdx,
                            srcPos,
                            1, srcRoute.length - srcPos - 2,
                            improvingSteps, isInvertationActive);

                    // Move after SRC to end of DST
                    if(!sameRoute)
                        searchInRoutes(
                                solution,
                                srcRoute, dstRoute,
                                srcEdges, dstEdges,
                                srcRtIdx, dstRtIdx,
                                srcPos,
                                dstRoute.length - 1, srcRoute.length - srcPos - 2,
                                improvingSteps, isInvertationActive);
                }
            }
        }
    }

    private static void searchInRoutes(Solution solution, Node[] srcRoute, Node[] dstRoute, float[] srcEdges, float[] dstEdges,
                                       int srcRtIdx, int dstRtIdx, int srcPos, int dstPos, int segmentLength, Queue<float[]> improvingSteps, boolean isInvertationActive) {
        // Prevent Non-sense move
        if(srcRtIdx == dstRtIdx && dstPos - (srcPos + segmentLength) == 1)
            return;

        if(srcRtIdx == dstRtIdx && srcPos == dstPos)
            return;

        XFVRPMoveSearchUtil.searchInRoutes(solution, srcRoute, dstRoute, srcEdges, dstEdges,
                srcRtIdx, dstRtIdx, srcPos, dstPos, segmentLength, improvingSteps, isInvertationActive);
    }
}
