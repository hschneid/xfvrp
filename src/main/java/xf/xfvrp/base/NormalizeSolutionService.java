package xf.xfvrp.base;

import xf.xfvrp.opt.Solution;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class NormalizeSolutionService {

	/**
	 * Removes unused routes and restores depot and replenish templates without moving
	 * occupied routes to different array indices. Empty slots can be reused.
	 */
	public static Solution normalizeRoute(Solution solution) {
		removeEmptyRoutes(solution);
		return addRouteTemplates(solution);
	}

	/**
	 * Prepares the result for the next optimization. Occupied routes are compacted in order
	 * before new templates are added, so cached route indices from the search must not be reused.
	 */
	public static Solution finishOptimization(Solution solution) {
		removeEmptyRoutes(solution);
		solution.compactRoutes();
		return addRouteTemplates(solution);
	}

	private static Solution addRouteTemplates(Solution solution) {
		addEmptyRoutes(solution);
		addReplenishRoute(solution);

		updateOverhangingRoutes(solution);

		return solution;
	}

	private static void removeEmptyRoutes(Solution solution) {
		for (int routeIndex = 0; routeIndex < solution.getRoutes().length; routeIndex++) {
			Node[] route = solution.getRoutes()[routeIndex];

			if (route == null || route.length == 0) {
				continue;
			}

			// If route contains no customers, remove route
			if(isEmptyRoute(route)) {
				solution.deleteRoute(routeIndex);
				continue;
			}

			removeObsoleteReplenishments(routeIndex, solution);
		}
	}

	/** Removes redundant consecutive replenish stops without treating other hubs as replenishment. */
	private static void removeObsoleteReplenishments(int routeIndex, Solution solution) {
		Node[] route = solution.getRoutes()[routeIndex];

		List<Node> cleanedRoute = new ArrayList<>();
		for (int i = 0; i < route.length - 1; i++) {
			if (route[i].isReplenishHub() && route[i + 1].isReplenishHub()) {
				i++;
			}

			cleanedRoute.add(route[i]);
		}
		cleanedRoute.add(route[route.length - 1]);

		if(cleanedRoute.size() != route.length) {
			solution.setRoute(routeIndex, cleanedRoute.toArray(new Node[0]));
		}
	}

	private static void addEmptyRoutes(Solution solution) {
		var model = solution.getModel();
		for (int i = 0; i < model.getNbrOfDepots(); i++) {
			var depot = Util.createIdNode(model.getNodes()[i], i);
			solution.addRoute(new Node[]{depot, depot});
		}
	}

	/** Places only replenish hubs on the template used by the existing search operators. */
	private static void addReplenishRoute(Solution solution) {
		var model = solution.getModel();
		if (model.getNbrOfHubs() == 0) {
			return;
		}

		var start = model.getNbrOfDepots();
		var nodes = model.getNodes();
		var hubs = Arrays.stream(nodes, start, start + model.getNbrOfHubs())
				.filter(Node::isReplenishHub)
				.map(Node::copy)
				.toArray(Node[]::new);
		if (hubs.length == 0) {
			return;
		}

		var route = new Node[hubs.length + 2];
		var depot = Util.createIdNode(nodes[0], start);
		route[0] = depot;
		System.arraycopy(hubs, 0, route, 1, hubs.length);
		route[route.length - 1] = depot;
		solution.addRoute(route);
	}

	/** Marks excess routes in reverse slot order, skipping slots without a route. */
	private static void updateOverhangingRoutes(Solution solution) {
		var routes = solution.getRoutes();
		var overhang = solution.getOverhangRoutes();
		var count = solution.getNbrRoutesOfDepot().clone();

		for (int i = routes.length - 1; i >= 0; i--) {
			var route = routes[i];
			overhang[i] = false;
			if (route == null || route.length == 0) {
				continue;
			}
			var depot = route[0];
			var idx = depot.getIdx();
			if (count[idx] > depot.getMaxNbrOfRoutes()) {
				overhang[i] = true;
				count[idx]--;
			}
		}
	}

	private static boolean isEmptyRoute(Node[] route) {
		if(route.length <= 2)
			return true;

		if(route[1].getSiteType() == SiteType.CUSTOMER ||
				route[route.length - 2].getSiteType() == SiteType.CUSTOMER
		)
			return false;

		for (Node node : route) {
			if (node.getSiteType() == SiteType.CUSTOMER)
				return false;
		}

		return true;
	}

}
