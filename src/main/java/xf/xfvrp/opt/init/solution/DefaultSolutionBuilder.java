package xf.xfvrp.opt.init.solution;

import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.init.solution.pdp.PDPInitialSolutionBuilder;
import xf.xfvrp.opt.init.solution.pdp.PDPPresetSolutionBuilder;
import xf.xfvrp.opt.init.solution.vrp.VRPInitialSolutionBuilder;
import xf.xfvrp.opt.init.solution.vrp.VRPPresetSolutionBuilder;

/** Completes the initial plan with the default routes for the requested problem type. */
final class DefaultSolutionBuilder {

    Solution build(XFVRPModel model, StatusManager status, PresetRoutes preset) {
        if (model.getParameter().isWithPDP()) {
            return buildForPDP(model, preset);
        } else {
            return buildForVRP(model, status, preset);
        }
    }

    private static Solution buildForVRP(XFVRPModel model, StatusManager status, PresetRoutes preset) {
        var builder = new VRPInitialSolutionBuilder();
        if (preset != null) {
            return builder.complete(model, (VRPPresetSolutionBuilder.Plan) preset);
        }
        return builder.build(model.getCustomerNodes(), model, status, null);
    }

    private static Solution buildForPDP(XFVRPModel model, PresetRoutes preset) {
        var builder = new PDPInitialSolutionBuilder();
        if (preset != null) {
            return builder.complete(model, (PDPPresetSolutionBuilder.Plan) preset);
        }
        return builder.buildOrdinary(model);
    }
}
