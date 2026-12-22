package xf.xfvrp.opt.improve.routebased.swap;

import xf.xfvrp.base.Node;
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
public class XFVRPBorderSwapSearchUtil {

    /**
     * Searches all improving steps in search space for a VRP.
     */
    public static void search(Solution solution, Queue<float[]> improvingSteps, boolean isInvertActive) {
        Node[][] routes = solution.getRoutes();
        float[][] edges = RouteEdgeDistances.swapDistances(solution);

        int nbrOfRoutes = routes.length;
        for (int aRtIdx = 0; aRtIdx < nbrOfRoutes; aRtIdx++) {
            Node[] aRoute = routes[aRtIdx];
            float[] aEdges = edges[aRtIdx];
            for (int bRtIdx = aRtIdx; bRtIdx < nbrOfRoutes; bRtIdx++) {
                Node[] bRoute = routes[bRtIdx];
                float[] bEdges = edges[bRtIdx];

                for (int aPos = 1; aPos < aRoute.length - 1; aPos++) {
                    float oldPrefix = aEdges[0] + aEdges[aPos];
                    float oldSuffix = aEdges[aPos - 1] + aEdges[aRoute.length - 2];

                    for (int bPos = 1; bPos < bRoute.length - 1; bPos++) {
                        // aPos must not be identical to bPos
                        if (aRtIdx == bRtIdx && aPos >= bPos) {
                            continue;
                        }

                        if(aRtIdx != bRtIdx) {
                            // Both before the pointers
                            XFVRPSwapSearchUtil.searchInRoutes(
                                    solution,
                                    aRoute, bRoute,
                                    aEdges, bEdges, oldPrefix,
                                    aRtIdx, bRtIdx,
                                    1, aPos - 1,
                                    1, bPos - 1,
                                    improvingSteps,
                                    isInvertActive
                            );

                            // Both A after and B before the pointers
                            XFVRPSwapSearchUtil.searchInRoutes(
                                    solution,
                                    aRoute, bRoute,
                                    aEdges, bEdges, oldSuffix,
                                    aRtIdx, bRtIdx,
                                    aPos, aRoute.length - aPos - 2,
                                    1, bPos - 1,
                                    improvingSteps,
                                    isInvertActive
                            );

                            // Both after the pointers
                            XFVRPSwapSearchUtil.searchInRoutes(
                                    solution,
                                    aRoute, bRoute,
                                    aEdges, bEdges, oldSuffix,
                                    aRtIdx, bRtIdx,
                                    aPos, aRoute.length - aPos - 2,
                                    bPos, bRoute.length - bPos - 2,
                                    improvingSteps,
                                    isInvertActive
                            );

                        }

                        // Both A before and B after the pointers
                        XFVRPSwapSearchUtil.searchInRoutes(
                                solution,
                                aRoute, bRoute,
                                aEdges, bEdges, oldPrefix,
                                aRtIdx, bRtIdx,
                                1, aPos - 1,
                                bPos, bRoute.length - bPos - 2,
                                improvingSteps,
                                isInvertActive
                        );

                    }
                }
            }
        }
    }
}
