package xf.xfvrp.report;

import util.ArrayUtil;
import xf.xfvrp.base.HubType;
import xf.xfvrp.base.LoadType;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.Vehicle;
import xf.xfvrp.opt.evaluation.Context;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 *
 *
 * Summary of a values for a route.
 *
 * Events can be added, where the values are updated directly.
 *
 * @author hschneid
 *
 */
public class RouteReportSummary {

	private final Vehicle vehicle;

	private int nbrOfRoutes = 1;
	private int nbrOfEvents = 0;
	private int nbrOfStops = 0;
	private float distance = 0;
	private float duration = 0;
	private float waitingTime = 0;
	private float delay = 0;

	// Capacity values per compartment
	private final float[] pickups;
	private final float[] deliveries;
	private final float[] overloads;

	public RouteReportSummary(Vehicle vehicle) {
		this.vehicle = vehicle;

		int nbrOfCompartments = (vehicle.getCapacity().length);
		pickups = new float[nbrOfCompartments];
		deliveries = new float[nbrOfCompartments];
		overloads = new float[nbrOfCompartments];
	}

	/**
	 * This method is used to aggregate the ReportSummary per vehicle type.
	 */
	public void add(RouteReportSummary addReport) {
		this.nbrOfEvents += addReport.nbrOfEvents;
		this.nbrOfStops += addReport.nbrOfStops;
		this.distance += addReport.distance;
		this.duration += addReport.duration;
		this.waitingTime += addReport.waitingTime;
		this.delay += addReport.delay;
		this.nbrOfRoutes += addReport.nbrOfRoutes;
		ArrayUtil.add(this.pickups, addReport.pickups, this.pickups);
		ArrayUtil.add(this.deliveries, addReport.deliveries, this.deliveries);
		ArrayUtil.add(this.overloads, addReport.overloads, this.overloads);
	}

	/**
	 * Adds an event to the summary object and aggregates its KPIs. Customer events change
	 * the reported customer amounts; only replenish hubs reset eligible vehicle compartments.
	 */
	public void add(Event e, Context context) {
		addTotals(e);
		var loads = context.getAmountsOfRoute();
		var signedDelivery = loads.length > 0 && e.getSiteType() == SiteType.CUSTOMER
				&& e.getLoadType() == LoadType.DELIVERY && context.getModel().getParameter().isWithPDP();
		addCustomerAmounts(e, signedDelivery, loads.length);

		for (int i = 0; i < loads.length; i++) {
			if (e.getHubType() == HubType.REPLENISH) {
				loads[i].replenish();
			} else if (e.getSiteType() == SiteType.CUSTOMER) {
				loads[i].addAmount(e.getAmounts(), e.getLoadType());
			}
			overloads[i] = loads[i].checkCapacity(vehicle.getCapacity());
		}

		setNbrOfStops(e);
	}

	/** Aggregates an already checked PDP event without replaying vehicle loads or counting transfers as customer work. */
	void addEvaluated(Event e) {
		addTotals(e);
		addCustomerAmounts(e, true, pickups.length);
	}

	private void addTotals(Event e) {
		distance += e.getDistance();
		duration += e.getDuration();
		delay += e.getDelay();
		waitingTime += e.getWaiting();
		nbrOfEvents++;
	}

	private void addCustomerAmounts(Event e, boolean pdp, int compartments) {
		if (e.getSiteType() != SiteType.CUSTOMER) {
			return;
		}
		var type = e.getLoadType();
		if (type != LoadType.PICKUP && type != LoadType.DELIVERY) {
			return;
		}
		for (int i = 0; i < compartments; i++) {
			var amount = e.getAmounts()[i];
			if (type == LoadType.PICKUP) {
				pickups[i] += amount;
			} else {
				if (pdp) {
					amount = -amount;
				}
				deliveries[i] += amount;
			}
		}
	}

	/** Uses the stop count of the evaluated route, including its transfer stops. */
	public void setEvaluatedStopCount(int count) {
		nbrOfStops = count;
	}

	private void setNbrOfStops(Event e) {
		if (e.getSiteType().equals(SiteType.CUSTOMER) && e.getDistance() > 0)
			nbrOfStops++;
	}

	/**
	 * @return the nbrCustomers
	 */
	public int getNbrOfEvents() {
		return nbrOfEvents;
	}

	/**
	 * @return the distance
	 */
	public float getDistance() {
		return distance;
	}

	/**
	 * @return the delay
	 */
	public float getDelay() {
		return delay;
	}

	public float[] getPickups() {
		return pickups;
	}

	public float[] getDeliveries() {
		return deliveries;
	}

	/**
	 * Cost function: fix + var * distance
	 */
	public float getCost() {
		return vehicle.getFixCost() + distance * vehicle.getVarCost();
	}

	public float getDuration() {
		return duration;
	}

	public float getWaitingTime() {
		return waitingTime;
	}

	public int getNbrOfStops() {
		return nbrOfStops;
	}

	public float[] getOverloads() {
		return overloads;
	}

	public void setDuration(float duration) {
		this.duration = duration;
	}

	public void setDelay(float delay) {
		this.delay = delay;
	}

	public int getNbrOfRoutes() {
		return nbrOfRoutes;
	}
}
