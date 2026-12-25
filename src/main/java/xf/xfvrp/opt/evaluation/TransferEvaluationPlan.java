package xf.xfvrp.opt.evaluation;

import xf.xfvrp.base.Node;

import java.util.List;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** The result of checking a transfer plan, with route timings only when requested. */
public record TransferEvaluationPlan(List<TransferRoutePlan> routes, String rejection) {

    /** Returns whether the plan passed both route and shared hub constraints. */
    public boolean isFeasible() {
        return rejection == null;
    }

    /** Captures an evaluated route without report objects or mutable evaluation state. */
    public record TransferRoutePlan(List<TransferEvent> transferEvents, int stopCount) {}

    /** Values needed to display a stop without replaying its evaluation. */
    public record TransferEvent(Node node, float arrival, float start, float departure, float distance, float drive, float pause) {}
}
