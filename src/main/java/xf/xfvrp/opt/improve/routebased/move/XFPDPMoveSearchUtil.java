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
public class XFPDPMoveSearchUtil {

    /**
     * Searches all improving steps in search space for a PDP.
     */
    public static void search(Solution solution, Queue<float[]> improvingSteps) {
        RouteSearchContext context = new RouteSearchContext(solution);
        int nbrOfRoutes = context.getRoutes().length;
        for (int srcRtIdx = 0; srcRtIdx < nbrOfRoutes; srcRtIdx++) {
            for (int dstRtIdx = 0; dstRtIdx < nbrOfRoutes; dstRtIdx++) {
                searchDirectedRoutePair(context, improvingSteps, srcRtIdx, dstRtIdx);
            }
        }
    }

    /**
     * Searches improving PDP move steps from srcRtIdx to dstRtIdx (one direction).
     */
    public static void searchDirectedRoutePair(Solution solution, Queue<float[]> improvingSteps, int srcRtIdx, int dstRtIdx) {
        searchDirectedRoutePair(new RouteSearchContext(solution), improvingSteps, srcRtIdx, dstRtIdx);
    }

    public static void searchDirectedRoutePair(RouteSearchContext context, Queue<float[]> improvingSteps, int srcRtIdx, int dstRtIdx) {
        Node[][] routes = context.getRoutes();
        Node[] srcRoute = routes[srcRtIdx];
        Node[] dstRoute = routes[dstRtIdx];
        if (srcRoute.length < 3 || dstRoute.length < 2) return;

        Solution solution = context.getSolution();
        float[] srcEdges = context.getOptimizationDistances(srcRtIdx);
        float[] dstEdges = context.getOptimizationDistances(dstRtIdx);
        for (int srcPos = 1; srcPos < srcRoute.length - 1; srcPos++) {
            if (srcRoute[srcPos].getSiteType() != SiteType.CUSTOMER)
                continue;

            if (srcRoute[srcPos].getDemand()[0] < 0)
                continue;

            var shipment = srcRoute[srcPos].getShipmentIdx();
            if (context.getDeliveryRouteIndex(shipment) != srcRtIdx) {
                continue;
            }
            int srcDeliveryPos = context.getDeliveryPosition(shipment);

            for (int dstPickupPos = 1; dstPickupPos < dstRoute.length; dstPickupPos++) {
                for (int dstDeliveryPos = dstPickupPos; dstDeliveryPos < dstRoute.length; dstDeliveryPos++) {
                    if (srcRtIdx == dstRtIdx && (srcPos == dstPickupPos || dstPickupPos - srcPos == 1)) {
                        continue;
                    }

                    if (srcRoute == dstRoute &&
                            dstPickupPos - srcPos != 0 && dstPickupPos - srcPos != 1 &&
                            dstDeliveryPos - srcDeliveryPos != 0 && dstDeliveryPos - srcDeliveryPos != 1) {
                        continue;
                    }

                    search(solution, srcRoute, dstRoute, srcEdges, dstEdges,
                            srcRtIdx, dstRtIdx, srcPos, srcDeliveryPos, dstPickupPos, dstDeliveryPos, improvingSteps);
                }
            }
        }
    }

    private static void search(
            Solution solution,
            Node[] srcRoute,
            Node[] dstRoute,
            float[] srcEdges,
            float[] dstEdges,
            int srcRtIdx,
            int dstRtIdx,
            int srcPickupPos,
            int srcDeliveryPos,
            int dstPickupPos,
            int dstDeliveryPos,
            Queue<float[]> improvingSteps
    ) {
        XFVRPModel model = solution.getModel();
        float val = 0;

        // Einfache Opteration:
        // Schiebe eine Sendung (P & D) nach rechts. Es wird immer nach einem
        // Zielpunkt eingef�gt. Daher soll srcA ungleich (dstA & dstA - 1) sein UND srcB ungleich (dstB & dstB - 1).
        // Da B immer nach A sein muss, muss dstB gr��er dstA sein.
        // Verschiedene Sachen noch ungel�st:
        //  - Verschieben nach links
        //  - srcA und srcB werden mit dstA und dstB ineinander gewurschtelt
        //  - A und B liegen jetzt direkt nebeneinander

        val -= srcEdges[srcPickupPos - 1];
        val -= srcEdges[srcPickupPos];
        val -= srcEdges[srcDeliveryPos];
        // Wenn A und B nicht direkt nebeneinander liegen.
        if (srcDeliveryPos - srcPickupPos != 1)
            val -= srcEdges[srcDeliveryPos - 1];
        // Wenn A und B nicht direkt vor dstA weggeschoben werden
        if (srcRtIdx != dstRtIdx || (dstPickupPos - srcPickupPos != 1 && dstPickupPos - srcDeliveryPos != 1))
            val -= dstEdges[dstPickupPos - 1];
        // Wenn A und B nicht direkt vor dstB weggeschoben werden UND dstA und dstB nicht gleich sind
        if (srcRtIdx != dstRtIdx || (dstDeliveryPos - srcPickupPos != 1 && dstDeliveryPos - srcDeliveryPos != 1 && dstPickupPos != dstDeliveryPos))
            val -= dstEdges[dstDeliveryPos - 1];

        int offset = (srcRtIdx == dstRtIdx && (dstPickupPos - srcDeliveryPos == 1 || dstPickupPos - srcPickupPos == 1)) ?
                (srcDeliveryPos - srcPickupPos == 1) ? 3 : 2
                : 1;
        val += model.getDistanceForOptimization(dstRoute[dstPickupPos - offset], srcRoute[srcPickupPos]);
        if (dstPickupPos != dstDeliveryPos) {
            val += model.getDistanceForOptimization(srcRoute[srcPickupPos], dstRoute[dstPickupPos]);
            val += model.getDistanceForOptimization(dstRoute[dstDeliveryPos - 1], srcRoute[srcDeliveryPos]);
        } else
            val += model.getDistanceForOptimization(srcRoute[srcPickupPos], srcRoute[srcDeliveryPos]);

        val += model.getDistanceForOptimization(srcRoute[srcDeliveryPos], dstRoute[dstDeliveryPos]);

        // Wenn vor dstB NICHT irgend etwas weggeschoben wird
        offset = (srcDeliveryPos - srcPickupPos == 1) ? 2 : 1;
        if (srcRtIdx == dstRtIdx && dstDeliveryPos - srcPickupPos != offset && dstPickupPos - srcPickupPos != offset) {
            // Wenn srcA und srcB direkt nebeneinander liegen, dann �berspringe srcB
            offset = (srcDeliveryPos - srcPickupPos == 1) ? 2 : 1;
            val += model.getDistanceForOptimization(srcRoute[srcPickupPos - 1], srcRoute[srcPickupPos + offset]);
        }
        // Wenn nicht gilt, dass srcB vor dstA eingefügt wird oder
        // srcA vor dstA eingefügt wird und srcA und srcB hintereinander liegen
        if (srcDeliveryPos - srcPickupPos != 1 && !(dstPickupPos - srcDeliveryPos == 1 || (dstPickupPos - srcPickupPos == 1 && srcDeliveryPos - srcPickupPos == 1)))
            val += model.getDistanceForOptimization(srcRoute[srcDeliveryPos - 1], srcRoute[srcDeliveryPos + 1]);

        XFVRPMoveSearchUtil.addImprovingStep(solution, improvingSteps, -val, srcRtIdx, dstRtIdx,
                srcPickupPos, srcDeliveryPos, dstPickupPos, dstDeliveryPos);
    }
}
