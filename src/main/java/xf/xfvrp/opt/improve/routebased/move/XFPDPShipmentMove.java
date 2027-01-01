package xf.xfvrp.opt.improve.routebased.move;

import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.improve.routebased.ChangedRoutes;
import xf.xfvrp.opt.improve.routebased.RouteSearchContext;
import xf.xfvrp.opt.improve.routebased.XFVRPOptImpBase;

import java.util.PriorityQueue;
import java.util.Queue;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** A single search pass over the full and partial PDP shipment neighborhoods. */
public final class XFPDPShipmentMove extends XFVRPOptImpBase {

    public XFPDPShipmentMove() {
        supportsPDP = true;
        supportsTransshipments = true;
    }

    @Override
    protected void searchRoutePair(RouteSearchContext context, Queue<float[]> queue, int routeIdxA, int routeIdxB) {
        // Unused
    }

    @Override
    protected ChangedRoutes change(Solution solution, float[] changeParameter) throws XFVRPException {
        return XFPDPMoveUtil.fullShipmentMove(solution, changeParameter);
    }

    @Override
    protected Queue<float[]> search(RouteSearchContext context) {
        PriorityQueue<float[]> queue = new PriorityQueue<>((o1, o2) -> Float.compare(o2[0], o1[0]));
        XFPDPShipmentMoveSearch.search(context.getSolution(), queue);

        return queue;
    }
}
