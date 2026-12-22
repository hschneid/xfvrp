package xf.xfvrp.opt.improve.routebased.swap;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.improve.routebased.RouteSearchContext;
import xf.xfvrp.opt.improve.routebased.move.XFVRPMoveUtil;

import java.util.Queue;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class XFVRPSwapSearchUtil {

    private static final float EPSILON = 0.001f;

    /**
     * Searches all improving steps in search space for a VRP.
     */
    public static void search(Solution solution, Queue<float[]> improvingSteps, int maxSegmentLength, boolean isSegmentLengthEqual, boolean isInvertActive) {
        if (maxSegmentLength <= 0) return;
        RouteSearchContext context = new RouteSearchContext(solution);
        int nbrOfRoutes = context.getRoutes().length;
        for (int aRtIdx = 0; aRtIdx < nbrOfRoutes; aRtIdx++) {
            for (int bRtIdx = aRtIdx; bRtIdx < nbrOfRoutes; bRtIdx++) {
                searchRoutePair(context, improvingSteps, aRtIdx, bRtIdx, maxSegmentLength, isSegmentLengthEqual, isInvertActive);
            }
        }
    }

    /**
     * Searches improving swap steps between routes aRtIdx and bRtIdx.
     * Expects aRtIdx &lt;= bRtIdx.
     */
    public static void searchRoutePair(Solution solution, Queue<float[]> improvingSteps, int aRtIdx, int bRtIdx, int maxSegmentLength, boolean isSegmentLengthEqual, boolean isInvertActive) {
        searchRoutePair(new RouteSearchContext(solution), improvingSteps, aRtIdx, bRtIdx, maxSegmentLength, isSegmentLengthEqual, isInvertActive);
    }

    public static void searchRoutePair(RouteSearchContext context, Queue<float[]> improvingSteps, int aRtIdx, int bRtIdx, int maxSegmentLength, boolean isSegmentLengthEqual, boolean isInvertActive) {
        if (maxSegmentLength <= 0) return;
        Node[][] routes = context.getRoutes();
        Node[] aRoute = routes[aRtIdx];
        Node[] bRoute = routes[bRtIdx];
        if (aRoute.length < 3 || bRoute.length < 3) return;

        Solution solution = context.getSolution();
        float[] aEdges = context.getSwapDistances(aRtIdx);
        float[] bEdges = context.getSwapDistances(bRtIdx);
        for (int aPos = 1; aPos < aRoute.length - 1; aPos++) {
            int aMaxSegmentLength = Math.min(maxSegmentLength, aRoute.length - aPos - 1);
            for (int aSegmentLength = 0; aSegmentLength < aMaxSegmentLength; aSegmentLength++) {
                float oldA = aEdges[aPos - 1] + aEdges[aPos + aSegmentLength];

                for (int bPos = 1; bPos < bRoute.length - 1; bPos++) {
                    // aPos must not be identical to bPos
                    if (aRtIdx == bRtIdx && bPos == aPos) {
                        continue;
                    }

                    // Both segments must not overlap - Is bPos in A-segment
                    if (aRtIdx == bRtIdx && bPos >= aPos && bPos <= aPos + aSegmentLength) {
                        continue;
                    }

                    int bMaxSegmentLength = Math.min(maxSegmentLength, bRoute.length - bPos - 1);
                    for (int bSegmentLength = 0; bSegmentLength < bMaxSegmentLength; bSegmentLength++) {
                        // Both segments must not overlap - Is B-segment in A-segment
                        if (aRtIdx == bRtIdx && bPos < aPos && bPos + bSegmentLength >= aPos) {
                            continue;
                        }

                        // If segment length should be equal
                        if (isSegmentLengthEqual && aSegmentLength != bSegmentLength) {
                            continue;
                        }

                        searchInRoutes(
                                solution,
                                aRoute, bRoute,
                                aEdges, bEdges, oldA,
                                aRtIdx, bRtIdx,
                                aPos, aSegmentLength,
                                bPos, bSegmentLength,
                                improvingSteps,
                                isInvertActive
                        );
                    }
                }
            }
        }
    }

    static void searchInRoutes(
            Solution solution,
            Node[] aRoute,
            Node[] bRoute,
            float[] aEdges,
            float[] bEdges,
            float oldA,
            int aRtIdx,
            int bRtIdx,
            int aPos,
            int aSegmentLength,
            int bPos,
            int bSegmentLength,
            Queue<float[]> improvingSteps,
            boolean isInvertActive
    ) {
        // B-segment is directly before A-segment
        if (aRtIdx == bRtIdx && aPos - (bPos + bSegmentLength) == 1) {
            searchInRoutesBbeforeA(
                    solution,
                    aRoute,
                    aEdges,
                    aRtIdx,
                    aPos, aSegmentLength,
                    bPos, bSegmentLength,
                    improvingSteps,
                    isInvertActive
            );
        }
        // A-segment is directly before B-segment
        else if (aRtIdx == bRtIdx && bPos - (aPos + aSegmentLength) == 1) {
            searchInRoutesBbeforeA(
                    solution,
                    aRoute,
                    aEdges,
                    aRtIdx,
                    // Switched A and B to reuse same method
                    bPos, bSegmentLength,
                    aPos, aSegmentLength,
                    improvingSteps,
                    isInvertActive
            );
        } else {
            searchInRoutesNormal(
                    solution,
                    aRoute, bRoute,
                    bEdges, oldA,
                    aRtIdx, bRtIdx,
                    aPos, aSegmentLength,
                    bPos, bSegmentLength,
                    improvingSteps,
                    isInvertActive
            );
        }
    }

    private static void searchInRoutesNormal(Solution solution, Node[] aRoute, Node[] bRoute, float[] bEdges, float oldA, int aRtIdx, int bRtIdx, int aPos, int aSegmentLength, int bPos, int bSegmentLength, Queue<float[]> improvingSteps, boolean isInvertActive) {
        XFVRPModel model = solution.getModel();

        int aa = aPos + aSegmentLength;
        int bb = bPos + bSegmentLength;

        // Keep the original addition order for float rounding and ties.
        float old = oldA + bEdges[bPos - 1] + bEdges[bb];

        float intoB = model.getDistance(aRoute[aPos - 1], bRoute[bPos]);
        float outOfB = model.getDistance(bRoute[bb], aRoute[aa + 1]);
        float intoA = model.getDistance(bRoute[bPos - 1], aRoute[aPos]);
        float outOfA = model.getDistance(aRoute[aa], bRoute[bb + 1]);
        float val = old - (intoB + outOfB + intoA + outOfA);
        addImprovingStep(solution, improvingSteps, val, aRtIdx, bRtIdx, aPos, bPos, aSegmentLength, bSegmentLength, XFVRPSwapUtil.NO_INVERT);

        if (!isInvertActive || (aSegmentLength == 0 && bSegmentLength == 0)) return;
        float intoInvertedB = bSegmentLength > 0 ? model.getDistance(aRoute[aPos - 1], bRoute[bb]) : intoB;
        float outOfInvertedB = bSegmentLength > 0 ? model.getDistance(bRoute[bPos], aRoute[aa + 1]) : outOfB;
        float intoInvertedA = aSegmentLength > 0 ? model.getDistance(bRoute[bPos - 1], aRoute[aa]) : intoA;
        float outOfInvertedA = aSegmentLength > 0 ? model.getDistance(aRoute[aPos], bRoute[bb + 1]) : outOfA;

        if (aSegmentLength > 0 && bSegmentLength > 0) {
            val = old - (intoInvertedB + outOfInvertedB + intoInvertedA + outOfInvertedA);
            addImprovingStep(solution, improvingSteps, val, aRtIdx, bRtIdx, aPos, bPos, aSegmentLength, bSegmentLength, XFVRPSwapUtil.BOTH_INVERT);
        }
        // A INVERT
        if (aSegmentLength > 0) {
            val = old - (intoB + outOfB + intoInvertedA + outOfInvertedA);
            addImprovingStep(solution, improvingSteps, val, aRtIdx, bRtIdx, aPos, bPos, aSegmentLength, bSegmentLength, XFVRPSwapUtil.A_INVERT);
        }
        // B INVERT
        if (bSegmentLength > 0) {
            val = old - (intoInvertedB + outOfInvertedB + intoA + outOfA);
            addImprovingStep(solution, improvingSteps, val, aRtIdx, bRtIdx, aPos, bPos, aSegmentLength, bSegmentLength, XFVRPSwapUtil.B_INVERT);
        }
    }

    private static void searchInRoutesBbeforeA(Solution solution, Node[] route, float[] edges, int rtIdx, int aPos, int aSegmentLength, int bPos, int bSegmentLength, Queue<float[]> improvingSteps, boolean isInvertActive) {
        XFVRPModel model = solution.getModel();

        int aa = aPos + aSegmentLength;
        int bb = bPos + bSegmentLength;

        float old = edges[bPos - 1] + edges[bb] + edges[aa];

        float intoA = model.getDistance(route[bPos - 1], route[aPos]);
        float outOfB = model.getDistance(route[bb], route[aa + 1]);
        float val = old - (intoA + model.getDistance(route[aa], route[bPos]) + outOfB);
        addImprovingStep(solution, improvingSteps, val, rtIdx, rtIdx, aPos, bPos, aSegmentLength, bSegmentLength, XFVRPSwapUtil.NO_INVERT);

        if (!isInvertActive || (aSegmentLength == 0 && bSegmentLength == 0)) return;
        float intoInvertedA = aSegmentLength > 0 ? model.getDistance(route[bPos - 1], route[aa]) : intoA;
        float outOfInvertedB = bSegmentLength > 0 ? model.getDistance(route[bPos], route[aa + 1]) : outOfB;

        if (aSegmentLength > 0 && bSegmentLength > 0) {
            val = old - (intoInvertedA + model.getDistance(route[aPos], route[bb]) + outOfInvertedB);
            addImprovingStep(solution, improvingSteps, val, rtIdx, rtIdx, aPos, bPos, aSegmentLength, bSegmentLength, XFVRPSwapUtil.BOTH_INVERT);
        }
        // A INVERT
        if (aSegmentLength > 0) {
            val = old - (intoInvertedA + model.getDistance(route[aPos], route[bPos]) + outOfB);
            addImprovingStep(solution, improvingSteps, val, rtIdx, rtIdx, aPos, bPos, aSegmentLength, bSegmentLength, XFVRPSwapUtil.A_INVERT);
        }
        // B INVERT
        if (bSegmentLength > 0) {
            val = old - (intoA + model.getDistance(route[aa], route[bb]) + outOfInvertedB);
            addImprovingStep(solution, improvingSteps, val, rtIdx, rtIdx, aPos, bPos, aSegmentLength, bSegmentLength, XFVRPSwapUtil.B_INVERT);
        }
    }

    private static void addImprovingStep(Solution solution, Queue<float[]> improvingSteps, float gain,
                                         int aRtIdx, int bRtIdx, int aPos, int bPos, int aSegmentLength, int bSegmentLength, int invert) {
        if (!(gain > EPSILON)) return;

        // Prevent moving additional nodes to overhanging routes.
        if ((aSegmentLength > bSegmentLength && solution.getOverhangRoutes()[bRtIdx]) ||
                (bSegmentLength > aSegmentLength && solution.getOverhangRoutes()[aRtIdx])) return;

        improvingSteps.add(new float[]{gain, aRtIdx, bRtIdx, aPos, bPos, aSegmentLength, bSegmentLength,
                invert, XFVRPMoveUtil.NO_OVERHANG});
    }
}
