package xf.xfvrp.base;

import xf.xfvrp.base.compartment.CompartmentType;
import xf.xfvrp.base.metric.InternalMetric;
import xf.xfvrp.base.preset.BlockNameConverter;
import xf.xfvrp.opt.init.precheck.CheckedPreset;

import java.util.Arrays;

/** 
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 *
 *
 * The XFVRPModel holds all necessary input data. The
 * nodes contains all read nodes with their attitudes.
 * The metric can only be reached through this model for
 * getting distances or times between nodes. 
 * 
 * @author hschneid
 *
 */
public class XFVRPModel {

	protected final int nbrOfDepots;
	private final int nbrOfHubs;
	private final boolean transshipmentSites;
	protected final int nbrOfShipments;

	protected final Node[] nodes;
	protected final CompartmentType[] compartments;

	private final Vehicle[] vehicles;
	private final InternalMetric[] metrics;
	private final InternalMetric[] optMetrics;
	private final boolean fleet;
	private final CheckedPreset presets;

	protected final XFVRPParameter parameter;
	
	/* Number of customer nodes for each preset block */
	protected final int[] blockCountArr;

	protected final int maxGlobalNodeIdx;
	
	protected XFVRPModel() {
		nbrOfDepots = 0;
		nbrOfHubs = 0;
		transshipmentSites = false;
		nbrOfShipments = 0;
		nodes = null;
		vehicles = new Vehicle[1];
		metrics = new InternalMetric[1];
		optMetrics = new InternalMetric[1];
		fleet = false;
		parameter = null;
		blockCountArr = null;
		compartments = null;
		maxGlobalNodeIdx = -1;
		presets = null;
	}

	/**
	 * Initializes an optimization model with the given input data. It contains the general
	 * parameters for all optimization procedures and holds no solution information.
	 * Nodes are ordered by depots, hubs and customers. Both hub roles remain in the metric,
	 * but only replenish hubs provide replenishment.
	 */
	public XFVRPModel(Node[] nodes, CompartmentType[] compartmentTypes, InternalMetric metric, InternalMetric optMetric, Vehicle vehicle, XFVRPParameter parameter, CheckedPreset presets) {
		this(nodes, compartmentTypes, new Vehicle[]{vehicle}, new InternalMetric[]{metric},
				new InternalMetric[]{optMetric}, parameter, false, presets);
	}

	/** Builds a shared model whose route metrics are indexed by the imported vehicle index. */
	public static XFVRPModel forFleet(Node[] nodes, CompartmentType[] compartments, Vehicle[] vehicles,
									  InternalMetric[] metrics, InternalMetric[] optMetrics, XFVRPParameter parameter, CheckedPreset presets) {
		return new XFVRPModel(nodes, compartments, vehicles.clone(), metrics, optMetrics, parameter, true, presets);
	}

	private XFVRPModel(Node[] nodes, CompartmentType[] compartmentTypes, Vehicle[] vehicles, InternalMetric[] metrics,
	                   InternalMetric[] optMetrics, XFVRPParameter parameter, boolean fleet, CheckedPreset presets) {
		this.nodes = nodes;
		this.vehicles = vehicles;
		this.metrics = metrics;
		this.optMetrics = optMetrics;
		this.fleet = fleet;
		this.parameter = parameter;

		// Counts the number of different depots and max block number
		int nbrOfDepots = 0;
		int nbrOfHubs = 0;
		boolean transshipmentSites = false;
		int nbrOfBlocks = BlockNameConverter.UNDEF_BLOCK_IDX;
		int maxGlobalNodeIdx = 0;
		int maxShipmentIdx = 0;
		for (var node : nodes) {
			if (node.getSiteType() == SiteType.DEPOT) {
				nbrOfDepots++;
			} else if (node.getSiteType() == SiteType.HUB) {
				nbrOfHubs++;
				transshipmentSites |= node.getHubType() == HubType.TRANSSHIPMENT;
			} else if (node.getSiteType() == SiteType.CUSTOMER) {
				maxShipmentIdx = Math.max(maxShipmentIdx, node.getShipmentIdx());
			}

			nbrOfBlocks = Math.max(nbrOfBlocks, node.getPresetBlockIdx());
			maxGlobalNodeIdx = Math.max(maxGlobalNodeIdx, node.getGlobalIdx());
		}
		
		// Counts for each block idx the number of nodes in it.
		blockCountArr = new int[Math.max(0, nbrOfBlocks) + 1];
		
		this.maxGlobalNodeIdx = maxGlobalNodeIdx;
		this.nbrOfDepots = nbrOfDepots;
		this.nbrOfHubs = nbrOfHubs;
		this.transshipmentSites = transshipmentSites;
		this.nbrOfShipments = maxShipmentIdx + 1;

		this.compartments = compartmentTypes;
		this.presets = presets;
	}

	/** Reports whether this model is for a plan whose routes are assigned from a fleet. */
	public boolean hasFleet() {
		return fleet;
	}

	/** Returns the vehicles in import order, or just the model vehicle for a single-type plan. */
	public Vehicle[] getVehicles() {
		return vehicles.clone();
	}

	int getNbrOfVehicles() {
		return vehicles.length;
	}

	Vehicle getVehicle(int index) {
		return vehicles[index];
	}

	/** Resolves a route's vehicle from its start depot, or from the single-type model. */
	public Vehicle getRouteVehicle(Node start) {
		if (!hasFleet()) {
			return getVehicle();
		}
		var assigned = start.getVehicle();
		if (assigned == null || assigned.getIdx() < 0 || assigned.getIdx() >= vehicles.length
				|| vehicles[assigned.getIdx()] != assigned) {
			throw new IllegalStateException("A route in a fixed fleet plan requires a vehicle from its model.");
		}
		return assigned;
	}

	/** Returns the travel metric of a vehicle in this model. */
	public InternalMetric getMetric(Vehicle type) {
		if (!hasFleet()) {
			return metrics[0];
		}
		return metrics[type.getIdx()];
	}

	/**
	 * Returns the customer nodes, excluding depots and all hub roles.
	 **/
	public Node[] getCustomerNodes() {
		return Arrays.copyOfRange(nodes, nbrOfDepots + nbrOfHubs, nodes.length);
	}

	/**
	 * Returns the customer nodes, excluding depots and all hub roles.
	 **/
	public Node[] getHubs() {
		return Arrays.copyOfRange(nodes, nbrOfDepots, nbrOfDepots + nbrOfHubs);
	}

	/**
	 * Returns the travel time between two given XFNodes
	 * 
	 * @param n1 source node
	 * @param n2 destination node
	 * @return travel time
	 */
	public float getTime(Node n1, Node n2) {
		return metrics[0].getTime(n1, n2);
	}

	/**
	 * Returns the distance between two given Nodes
	 * 
	 * @param n1 source node
	 * @param n2 destination node
	 * @return distance
	 */
	public float getDistance(Node n1, Node n2) {
		return metrics[0].getDistance(n1, n2);
	}
	
	/**
	 * Returns the distance between two given Nodes
	 * for the purposes of optimization. This value
	 * may differ from real distances.
	 * 
	 * @param n1 source node
	 * @param n2 destination node
	 * @return distance for optimization
	 */
	public float getDistanceForOptimization(Node n1, Node n2) {
		return optMetrics[0].getDistance(n1, n2);
	}

	/**
	 * Returns the distance and time between two given XFNodes
	 * 
	 * @param n1 source node
	 * @param n2 destination node
	 * @return a tupel of distance (0) and travel time (1)
	 */
	public float[] getDistanceAndTime(Node n1, Node n2) {
		return metrics[0].getDistanceAndTime(n1, n2);
	}

	public int getNbrOfDepots() {
		return nbrOfDepots;
	}
	
	/** Returns the number of hub nodes between the depots and customers, including all hub roles. */
	public int getNbrOfHubs() {
		return nbrOfHubs;
	}

	/** Reports whether the model contains a site that can participate in planned transfers. */
	public boolean hasTransshipmentSites() {
		return transshipmentSites;
	}

	/**
	 * 
	 * @return Number of Nodes in the current model (inclusive depots)
	 */
	public int getNbrOfNodes() {
		return nodes.length;
	}

	public Vehicle getVehicle() {
		return vehicles[0];
	}

	public XFVRPParameter getParameter() {
		return parameter;
	}

	public Node[] getNodes() {
		return nodes;
	}

	public CompartmentType[] getCompartments() {
		return compartments;
	}

	public int getNbrOfBlocks() {
		return blockCountArr.length;
	}

	public int[] getBlockPresetCountList() {
		return blockCountArr;
	}

	public int getMaxGlobalNodeIdx() {
		return maxGlobalNodeIdx;
	}

	public int getNbrOfShipments() {
		return nbrOfShipments;
	}

	/** Returns the checked initialization data belonging to this model. */
	public CheckedPreset getPresets() {
		return presets;
	}

}
