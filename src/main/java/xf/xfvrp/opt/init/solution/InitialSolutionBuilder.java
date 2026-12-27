package xf.xfvrp.opt.init.solution;

import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.init.precheck.CheckedPreset;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 * <p>
 * <p>
 * Creates a trivial solution out of the model.
 * <p>
 * The solution must be feasible/valid, but no optimization is
 * applied.
 *
 * @author hschneid
 */
public class InitialSolutionBuilder {

    /** Builds the initial solution using the preset checked before model construction, if present. */
    public Solution build(XFVRPModel model, StatusManager status, CheckedPreset preset) {
        var routes = new PresetBuilder().build(model, status, preset);
        return new DefaultSolutionBuilder().build(model, status, routes);
    }
}
