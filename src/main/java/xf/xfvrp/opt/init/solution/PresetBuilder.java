package xf.xfvrp.opt.init.solution;

import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.init.precheck.CheckedPreset;
import xf.xfvrp.opt.init.solution.pdp.PDPPreset;
import xf.xfvrp.opt.init.solution.pdp.PDPPresetSolutionBuilder;
import xf.xfvrp.opt.init.solution.vrp.VRPPreset;
import xf.xfvrp.opt.init.solution.vrp.VRPPresetSolutionBuilder;

/** Applies checked preset routes without filling in unplanned orders. */
final class PresetBuilder {

    PresetRoutes build(XFVRPModel model, StatusManager status, CheckedPreset preset) {
        if (preset == null) {
            return null;
        }
        if (model.getParameter().isWithPDP()) {
            return new PDPPresetSolutionBuilder().apply(model, (PDPPreset) preset);
        }
        return new VRPPresetSolutionBuilder().apply(model, status, (VRPPreset) preset);
    }
}
