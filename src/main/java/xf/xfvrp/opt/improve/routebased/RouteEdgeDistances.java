package xf.xfvrp.opt.improve.routebased;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.opt.Solution;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 * <p>
 * Distances of existing route edges, valid for one neighborhood search.
 **/
public final class RouteEdgeDistances {

    private RouteEdgeDistances() { }

    public static float[][] swapDistances(Solution solution) {
        return build(solution, false);
    }

    public static float[][] optimizationDistances(Solution solution) {
        return build(solution, true);
    }

    private static float[][] build(Solution solution, boolean forOptimization) {
        XFVRPModel model = solution.getModel();
        Node[][] routes = solution.getRoutes();
        float[][] edges = new float[routes.length][];
        for (int r = 0; r < routes.length; r++) {
            edges[r] = forRoute(model, routes[r], forOptimization);
        }
        return edges;
    }

    static float[] forRoute(XFVRPModel model, Node[] route, boolean forOptimization) {
        // Moves can insert into an empty depot-to-depot route; swaps need an interior node.
        int minRouteLength = forOptimization ? 2 : 3;
        if (route.length < minRouteLength) return null;

        float[] distances = new float[route.length - 1];
        for (int i = 0; i < distances.length; i++) {
            distances[i] = forOptimization
                    ? model.getDistanceForOptimization(route[i], route[i + 1])
                    : model.getDistance(route[i], route[i + 1]);
        }
        return distances;
    }
}
