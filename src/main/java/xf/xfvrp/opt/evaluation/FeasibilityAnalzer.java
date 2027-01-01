package xf.xfvrp.opt.evaluation;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class FeasibilityAnalzer {

    // These are the only possible results; reuse them rather than allocating on each route check.
    private static final FeasibilityReport EMPTY = new FeasibilityReport(false, false);
    private static final FeasibilityReport DIRECT = new FeasibilityReport(true, false);
    private static final FeasibilityReport TRANSFER = new FeasibilityReport(true, true);

    /** Checks route shape and collects service and transfer flags in a single pass. */
    public static FeasibilityReport checkFeasibility(Node[] route) throws XFVRPException {
        if (route == null || route.length == 0)
            throw new XFVRPException(XFVRPExceptionType.ILLEGAL_STATE, "Empty route is not allowed to report");
        var report = EMPTY;
        for (var node : route) {
            if (node == null) {
                throw new XFVRPException(XFVRPExceptionType.ILLEGAL_STATE, "Route contains null objects!");
            }
            if (report != TRANSFER) {
                if (node.getSiteType() == SiteType.CUSTOMER) {
                    report = DIRECT;
                } else if (node.getTransferId() != null) {
                    report = TRANSFER;
                }
            }
        }
        if (route[0].getSiteType() != SiteType.DEPOT)
            throw new XFVRPException(XFVRPExceptionType.ILLEGAL_STATE, "First node in route is not a depot.");
        if (route[route.length - 1].getSiteType() != SiteType.DEPOT)
            throw new XFVRPException(XFVRPExceptionType.ILLEGAL_STATE, "Last node in route is not a depot.");
        return report;
    }
}
