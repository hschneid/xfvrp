package xf.xfvrp.opt.fleetmix;

import xf.xfvrp.base.XFVRPParameter;
import xf.xfvrp.base.metric.Metric;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.init.Input;

import java.util.List;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 *
 * @author hschneid
 */
public interface IMixedFleetHeuristic {

    /** Plans checked input using the configured optimizers and returns complete result plans. */
    List<Solution> execute(Input input, Metric metric, XFVRPParameter parameter,
                           List<XFVRPOptBase> optimizers, StatusManager statusManager);

}
