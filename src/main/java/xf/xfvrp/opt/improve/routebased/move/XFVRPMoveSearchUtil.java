package xf.xfvrp.opt.improve.routebased.move;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.XFVRPModel;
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
public class XFVRPMoveSearchUtil {

    private static final float EPSILON = 0.001f;

    /**
     * Searches all improving steps in search space for a VRP.
     */
    public static void search(Solution solution, Queue<float[]> improvingSteps, int maxSegmentLength, boolean isInvertationActive) {
        if (maxSegmentLength <= 0) return;
        RouteSearchContext context = new RouteSearchContext(solution);
        int nbrOfRoutes = context.getRoutes().length;
        for (int srcRtIdx = 0; srcRtIdx < nbrOfRoutes; srcRtIdx++) {
            for (int dstRtIdx = 0; dstRtIdx < nbrOfRoutes; dstRtIdx++) {
                searchDirectedRoutePair(context, improvingSteps, srcRtIdx, dstRtIdx, maxSegmentLength, isInvertationActive);
            }
        }
    }

    /**
     * Searches improving move steps from srcRtIdx to dstRtIdx (one direction).
     * This method does NOT search the reverse direction.
     */
    public static void searchDirectedRoutePair(Solution solution, Queue<float[]> improvingSteps, int srcRtIdx, int dstRtIdx, int maxSegmentLength, boolean isInvertationActive) {
        searchDirectedRoutePair(new RouteSearchContext(solution), improvingSteps, srcRtIdx, dstRtIdx, maxSegmentLength, isInvertationActive);
    }

    public static void searchDirectedRoutePair(RouteSearchContext context, Queue<float[]> improvingSteps, int srcRtIdx, int dstRtIdx, int maxSegmentLength, boolean isInvertationActive) {
        if (maxSegmentLength <= 0) return;
        Node[][] routes = context.getRoutes();
        Node[] srcRoute = routes[srcRtIdx];
        Node[] dstRoute = routes[dstRtIdx];
        if (srcRoute.length < 3 || dstRoute.length < 2) return;

        Solution solution = context.getSolution();
        float[] srcEdges = context.getOptimizationDistances(srcRtIdx);
        float[] dstEdges = context.getOptimizationDistances(dstRtIdx);
        for (int srcPos = 1; srcPos < srcRoute.length - 1; srcPos++) {
            // src node must not be a depot
            if (srcRoute[srcPos].getSiteType() == SiteType.DEPOT)
                continue;

            for (int dstPos = 1; dstPos < dstRoute.length; dstPos++) {
                // src and dst must be different positions
                if (srcRtIdx == dstRtIdx && (srcPos == dstPos || dstPos - srcPos == 1)) {
                    continue;
                }

                for (int segmentLength = 0; segmentLength < maxSegmentLength; segmentLength++) {
                    // src segment must not too big for src route
                    if ((srcPos + segmentLength) > srcRoute.length - 2) {
                        break;
                    }
                    // Dst must not lay in the segment or directly behind it (no-move)
                    if (srcRoute == dstRoute && dstPos <= srcPos + segmentLength + 1 && dstPos >= srcPos) {
                        break;
                    }

                    searchInRoutes(solution, srcRoute, dstRoute, srcEdges, dstEdges,
                            srcRtIdx, dstRtIdx, srcPos, dstPos, segmentLength, improvingSteps, isInvertationActive);
                }
            }
        }
    }

    static void searchInRoutes(Solution solution, Node[] srcRoute, Node[] dstRoute, float[] srcEdges, float[] dstEdges,
                               int srcRtIdx, int dstRtIdx, int srcPos, int dstPos, int segmentLength, Queue<float[]> improvingSteps, boolean isInvertationActive) {
        // dstPos is directly before src
        if (srcRtIdx == dstRtIdx && srcPos - dstPos == 1) {
            searchWithDstBefore(solution, srcRoute, srcEdges, srcRtIdx, dstRtIdx, srcPos, dstPos, segmentLength, improvingSteps, isInvertationActive);
        } else {
            searchNormal(solution, srcRoute, dstRoute, srcEdges, dstEdges, srcRtIdx, dstRtIdx, srcPos, dstPos, segmentLength, improvingSteps, isInvertationActive);
        }
    }

    private static void searchNormal(Solution solution, Node[] srcRoute, Node[] dstRoute, float[] srcEdges, float[] dstEdges,
                                     int srcRtIdx, int dstRtIdx, int srcPos, int dstPos, int segmentLength, Queue<float[]> improvingSteps, boolean isInvertationActive) {
        XFVRPModel model = solution.getModel();
        int srcEnd = srcPos + segmentLength;
        float old = srcEdges[srcPos - 1] + srcEdges[srcEnd] + dstEdges[dstPos - 1];
        float closedGap = model.getDistanceForOptimization(srcRoute[srcPos - 1], srcRoute[srcEnd + 1]);

        // No invert
        float val =
                old -
                        (closedGap +
                                model.getDistanceForOptimization(dstRoute[dstPos - 1], srcRoute[srcPos]) +
                                model.getDistanceForOptimization(srcRoute[srcEnd], dstRoute[dstPos]));
        addImprovingStep(solution, improvingSteps, val, srcRtIdx, dstRtIdx, srcPos, dstPos, segmentLength, XFVRPMoveUtil.NO_INVERT);

        // with invert
        if (isInvertationActive && segmentLength > 0) {
            val =
                    old -
                            (closedGap +
                                    model.getDistanceForOptimization(dstRoute[dstPos - 1], srcRoute[srcEnd]) +
                                    model.getDistanceForOptimization(srcRoute[srcPos], dstRoute[dstPos]));
            addImprovingStep(solution, improvingSteps, val, srcRtIdx, dstRtIdx, srcPos, dstPos, segmentLength, XFVRPMoveUtil.INVERT);
        }
    }

    private static void searchWithDstBefore(Solution solution, Node[] route, float[] edges, int srcRtIdx, int dstRtIdx, int srcPos, int dstPos, int segmentLength, Queue<float[]> improvingSteps, boolean isInvertationActive) {
        XFVRPModel model = solution.getModel();
        int srcEnd = srcPos + segmentLength;
        float old = edges[dstPos - 1] + edges[dstPos] + edges[srcEnd];
        float closedGap = model.getDistanceForOptimization(route[dstPos], route[srcEnd + 1]);

        // No invert
        float val =
                old -
                        (model.getDistanceForOptimization(route[dstPos - 1], route[srcPos]) +
                                model.getDistanceForOptimization(route[srcEnd], route[dstPos]) + closedGap);

        addImprovingStep(solution, improvingSteps, val, srcRtIdx, dstRtIdx, srcPos, dstPos, segmentLength, XFVRPMoveUtil.NO_INVERT);

        // with invert
        if (isInvertationActive && segmentLength > 0) {
            val =
                    old -
                            (model.getDistanceForOptimization(route[dstPos - 1], route[srcEnd]) +
                                    model.getDistanceForOptimization(route[srcPos], route[dstPos]) + closedGap);
            addImprovingStep(solution, improvingSteps, val, srcRtIdx, dstRtIdx, srcPos, dstPos, segmentLength, XFVRPMoveUtil.INVERT);
        }
    }

    // Ordinary and PDP moves use different position fields but the same gain and overhang rules.
    static void addImprovingStep(Solution solution, Queue<float[]> improvingSteps, float gain,
                                 int srcRtIdx, int dstRtIdx, int posA, int posB, int posC, int posD) {
        int overhang = XFVRPMoveUtil.NO_OVERHANG;
        if (srcRtIdx != dstRtIdx) {
            boolean[] overhangRoutes = solution.getOverhangRoutes();
            boolean srcOverhang = overhangRoutes[srcRtIdx];
            boolean dstOverhang = overhangRoutes[dstRtIdx];
            if (dstOverhang && !srcOverhang) return;

            // Removing overhang can make a non-improving move eligible.
            if (srcOverhang && !dstOverhang && gain <= 0) {
                gain = (EPSILON * 2) + (-gain / 10000f);
                overhang = XFVRPMoveUtil.IS_OVERHANG;
            }
        }

        if (gain > EPSILON) {
            improvingSteps.add(new float[]{gain, srcRtIdx, dstRtIdx, posA, posB, posC, posD, overhang});
        }
    }
}
