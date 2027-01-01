package xf.xfvrp.base;

import xf.xfvrp.base.preset.BlockNameConverter;
import xf.xfvrp.base.preset.BlockPositionConverter;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** 
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 *
 *
 * Nodes are the basic structure of this optimization model. The route representation
 * relies on nodes. Depots and customers are both Node objects, whereas the site type differs
 * between the two types.
 * 
 * @author hschneid
 *
 */
public class Node implements Cloneable {

	/* External name of this order, must be unique */
	private String externID;

	/* Local index of the node during optimization. unique only in an optimization model */
	private int idx;

	/* Global unique index of the node over all optimization processes */
	private final int globalIdx;

	/* Unique index of a shipment of a pair of nodes. Shipment name is memorized in FlexiConverter. */
	private int shipmentIdx = -1;

	private int geoId = -1;

	private final LoadType loadType;
	private final float xlong, ylat;
	private SiteType siteType;
	private final HubType hubType;
	private final TransshipmentProfile transshipmentProfile;
	private final String transferId;
	private final Vehicle vehicle;

	private float[] demand;

	private final float[][] timeWindowArr;
	private final float serviceTime;
	private final float serviceTimeForSite;
	private int depotId = -1;
	private final String shipID;

	/** Preset parameter **/
	private int presetBlockIdx = BlockNameConverter.UNDEF_BLOCK_IDX;
	private int presetBlockPos = BlockPositionConverter.UNDEF_POSITION;
	private int presetBlockRank;

	private final Set<Integer> presetBlockVehicleList = new HashSet<>();
	/** A list of depot node ids (global idx), where this customer must be allocated to one these depots. **/
	private final Set<Integer> presetDepotList = new HashSet<>();
	/** A list of node ids (global idx), which must not be routed with this node. **/
	private int[] presetRoutingBlackList = new int[0];

	/** Only for depots **/
	private final int maxNbrOfRoutes;

	/** If customer is invalid for whole route plan, the reason is written to invalid states **/
	private InvalidReason invalidReason = InvalidReason.NONE;

	private String invalidArguments = "";

	/**
	 * Constructor, which is used manly for testing
	 */
	Node() {
		externID = "";
		globalIdx = 0;
		
		demand = new float[1];

		loadType = LoadType.DELIVERY;
		hubType = null;
		transshipmentProfile = null;
		transferId = null;
		vehicle = null;
		xlong = 0;
		ylat = 0;
		timeWindowArr = new float[0][0];
		serviceTime = 0;
		serviceTimeForSite = 0;

		shipID = "";

		maxNbrOfRoutes = Integer.MAX_VALUE;
	}

	/**
	 * Node constructor. All external data of a node are set here.
	 * Hub nodes use the constructor that accepts an explicit hub type.
	 */
	public Node(
			int globalIdx,
			String externID,
			SiteType siteType,
			float xlong,
			float ylat,
			int geoId,
			float[] demand,
			float[][] timeWindow,
			float serviceTime,
			float serviceTimeForSite,
			LoadType loadType,
			int presetBlockRank,
			String shipID,
			int maxNbrOfRoutes
			) {
		this(globalIdx, externID, siteType, null, null, xlong, ylat, geoId, demand, timeWindow,
				serviceTime, serviceTimeForSite, loadType, presetBlockRank, shipID, maxNbrOfRoutes);
	}

	/**
	 * Creates a node with its site and load characteristics. Only hubs have a hub type,
	 * and a transshipment profile is required for transshipment hubs only.
	 */
	public Node(
			int globalIdx,
			String externID,
			SiteType siteType,
			HubType hubType,
			TransshipmentProfile transshipmentProfile,
			float xlong,
			float ylat,
			int geoId,
			float[] demand,
			float[][] timeWindow,
			float serviceTime,
			float serviceTimeForSite,
			LoadType loadType,
			int presetBlockRank,
			String shipID,
			int maxNbrOfRoutes
	) {
		this(globalIdx, externID, siteType, hubType, transshipmentProfile, xlong, ylat, geoId, demand,
				timeWindow, serviceTime, serviceTimeForSite, loadType, presetBlockRank, shipID, maxNbrOfRoutes, null, null);
	}

	private Node(int globalIdx, String externID, SiteType siteType, HubType hubType,
				 TransshipmentProfile transshipmentProfile, float xlong, float ylat, int geoId, float[] demand,
				 float[][] timeWindow, float serviceTime, float serviceTimeForSite, LoadType loadType,
				 int presetBlockRank, String shipID, int maxNbrOfRoutes, String transferId, Vehicle vehicle) {
		if ((siteType == SiteType.HUB) != (hubType != null)) {
			throw new IllegalArgumentException("A hub type must be provided for hub sites only.");
		}
		if ((hubType == HubType.TRANSSHIPMENT) != (transshipmentProfile != null)) {
			throw new IllegalArgumentException("A transshipment profile must be provided for transshipment hubs only.");
		}

		this.globalIdx = globalIdx;
		this.externID = externID;
		this.siteType = siteType;
		this.hubType = hubType;
		this.transshipmentProfile = transshipmentProfile;
		this.transferId = transferId;
		this.vehicle = vehicle;
		this.demand = demand;
		this.timeWindowArr = timeWindow;
		this.serviceTime = serviceTime;
		this.serviceTimeForSite = serviceTimeForSite;
		this.loadType = loadType;
		this.xlong = xlong;
		this.ylat = ylat;
		this.geoId = geoId;
		this.presetBlockRank = presetBlockRank;
		this.shipID = shipID;
		this.maxNbrOfRoutes = maxNbrOfRoutes;
	}

	/** Copies a physical depot as the start of a new route with a fixed vehicle type. */
	public Node createRouteStart(int routeDepotId, Vehicle vehicle) {
		if (getSiteType() != SiteType.DEPOT || this.vehicle != null) {
			throw new IllegalArgumentException("A new route start requires an unassigned depot node.");
		}
		var start = new Node(globalIdx, externID, siteType, null, null, xlong, ylat, geoId, demand.clone(),
				timeWindowArr, serviceTime, serviceTimeForSite, loadType, presetBlockRank, shipID, maxNbrOfRoutes,
				null, Objects.requireNonNull(vehicle));
		start.setIdx(idx);
		start.setDepotId(routeDepotId);
		return start;
	}

	/** Returns the fixed vehicle type of this route start, or null for ordinary nodes. */
	public Vehicle getVehicle() {
		return vehicle;
	}

	/**
	 * Creates a route operation at this transshipment site using the quantity, direction
	 * and service duration of a customer endpoint. The operation uses this site's metric
	 * index and windows; its matching operation on another route must use the same key.
	 */
	public Node createTransferOperation(String id, Node endpoint) {
		if (getHubType() != HubType.TRANSSHIPMENT || transferId != null) {
			throw new IllegalArgumentException("Transfer operations require a transshipment site.");
		}
		if (id == null || id.isBlank() || endpoint.getSiteType() != SiteType.CUSTOMER
				|| endpoint.getShipID() == null || endpoint.getShipID().isBlank()
				|| (endpoint.loadType != LoadType.PICKUP && endpoint.loadType != LoadType.DELIVERY)) {
			throw new IllegalArgumentException("A transfer operation requires a key and a PDP shipment endpoint.");
		}
		var op = new Node(globalIdx, externID, siteType, hubType, transshipmentProfile, xlong, ylat, geoId,
				endpoint.demand.clone(), timeWindowArr, endpoint.serviceTime, serviceTimeForSite,
				endpoint.loadType, 0, endpoint.shipID, maxNbrOfRoutes, id, null);
		op.setIdx(idx);
		op.setShipmentIdx(endpoint.shipmentIdx);
		return op;
	}

	/** Returns the shared key of a planned transfer operation, or {@code null} for other nodes. */
	public String getTransferId() {
		if (siteType != SiteType.HUB) {
			return null;
		}
		return transferId;
	}

	/** Returns whether a node serves a customer or performs a planned transfer, rather than marking a site. */
	public boolean isServiceStop() {
		return siteType == SiteType.CUSTOMER || getTransferId() != null;
	}

	/**
	 * Deep copy of this node
	 */
	public Node copy() {
		Node c = null;
		try {
			c = (Node) super.clone();
			c.demand = Arrays.copyOf(this.demand, this.demand.length);
		} catch (CloneNotSupportedException e) {
			e.printStackTrace();
		}
		return c;
	}

	/**
	 * @return the type
	 */
	public SiteType getSiteType() {
		return siteType;
	}

	/**
	 * Changes the site classification, for example for a pause copied from a route node.
	 * A node without a hub type cannot be changed to a hub.
	 */
	public void setSiteType(SiteType t) {
		if (t == SiteType.HUB && hubType == null) {
			throw new IllegalArgumentException("A hub site requires a hub type.");
		}
		this.siteType = t;
	}

	/**
	 * Returns the hub role, or {@code null} for other sites, including pauses copied from hubs.
	 */
	public HubType getHubType() {
		if (siteType != SiteType.HUB) {
			return null;
		}
		return hubType;
	}

	/**
	 * Returns the hub's storage and availability settings, or {@code null} if this node
	 * is not a transshipment hub, including a pause copied from a hub.
	 */
	public TransshipmentProfile getTransshipmentProfile() {
		if (siteType != SiteType.HUB) {
			return null;
		}
		return transshipmentProfile;
	}

	/**
	 * Returns whether this node resets or replenishes eligible compartments during a visit.
	 */
	public boolean isReplenishHub() {
		return siteType == SiteType.HUB && hubType == HubType.REPLENISH;
	}

	/**
	 * @return the xlong
	 */
	public float getXlong() {
		return xlong;
	}

	/**
	 * @return the ylat
	 */
	public float getYlat() {
		return ylat;
	}

	/**
	 * @return the demand
	 */
	public float[] getDemand() {
		return demand;
	}

	public int getIdx() {
		return idx;
	}

	@Override
	public String toString() {
		return this.externID+"";
	}

	/**
	 * @param idx - index in node array of current execution
	 */
	public void setIdx(int idx) {
		this.idx = idx;
	}

	/**
	 * @return global index of node - mostly used for meta-heuristics or distance matrix
	 */
	public int getGlobalIdx() {
		return globalIdx;
	}

	/**
	 * @param geoId - id in distance metrix
	 */
	public void setGeoId(int geoId) {
		this.geoId = geoId;
	}

	/**
	 * @return business id
	 */
	public String getExternID() {
		return externID;
	}

	public float getServiceTime() {
		return serviceTime;
	}

	public LoadType getLoadType() {
		return loadType;
	}

	public int getGeoId() {
		return geoId;
	}

	/**
	 * Returns the time window of the node. For multiple time windows the last valid
	 * time window is searched and returned. If the given time is beyond the last
	 * valid time, the last time of the window is returned.
	 * 
	 * @return time window that holds the given time
	 */
	public float[] getTimeWindow(float time) {
		if(timeWindowArr.length == 1)
			return timeWindowArr[0];

		// Choose first time window, that can hold the given time
		for (int i = 0; i < timeWindowArr.length; i++)
			if(time < timeWindowArr[i][1])
				return timeWindowArr[i];

		// If no time window can hold the given time, than return the last time window
		return timeWindowArr[timeWindowArr.length - 1];
	}

	/** Finds the first start that fits the entire operation, or infinity if no window can fit it. */
	public float findServiceStart(float earliest, float duration) {
		var best = Float.POSITIVE_INFINITY;
		for (var window : timeWindowArr) {
			var start = Math.max(earliest, window[0]);
			if (start + duration <= window[1]) {
				best = Math.min(start, best);
			}
		}
		return best;
	}

	public int getDepotId() {
		return depotId ;
	}

	public void setDepotId(int depotId) {
		this.depotId = depotId;
	}

	/**
	 * @return the shipID
	 */
	public final String getShipID() {
		return shipID;
	}

	public void setPresetBlockIdx(int blockIdx) {
		this.presetBlockIdx = blockIdx;
	}

	/**
	 * @return the presetBlockIdx
	 */
	public final int getPresetBlockIdx() {
		return presetBlockIdx;
	}

	/**
	 * @return the presetSequencePos
	 */
	public final int getPresetBlockPos() {
		return presetBlockPos;
	}

	public void setPresetBlockPos(int presetBlockPos) {
		this.presetBlockPos = presetBlockPos;
	}

	public int getPresetBlockRank() {
		return presetBlockRank;
	}

	public void setPresetBlockRank(int presetBlockRank) {
		this.presetBlockRank = presetBlockRank;
	}

	public Set<Integer> getPresetBlockVehicleList() {
		return presetBlockVehicleList;
	}
	
	public void addPresetVehicle(int vehicleIdx) {
		presetBlockVehicleList.add(vehicleIdx);
	}

	public float getServiceTimeForSite() {
		return serviceTimeForSite;
	}

	/**
	 * Returns list with node ids which are not allowed to be
	 * allocated with this node on one route together.
	 * 
	 * @return node id black list for routing on one route
	 */
	public int[] getPresetRoutingBlackList() {
		return presetRoutingBlackList;
	}

	public void setPresetRoutingBlackList(int[] presetRoutingBlackList) {
		this.presetRoutingBlackList = presetRoutingBlackList;
	}

	public int getShipmentIdx() {
		return shipmentIdx;
	}

	public void setShipmentIdx(int shipmentIdx) {
		this.shipmentIdx = shipmentIdx;
	}

	/**
	 * 
	 * @param r The reason why this customer leads to a invalid route plan
	 * @param a A description with more details of the invalid reason
	 */
	public void setInvalidReason(InvalidReason r, String a) {
		if (r != null && r.equals(InvalidReason.WRONG_VEHICLE_TYPE))
			return;
		this.invalidReason = r;
		this.invalidArguments = a;
	}

	public int getMaxNbrOfRoutes() {
		return maxNbrOfRoutes;
	}

	/**
	 * 
	 * @param reason The reason why this customer leads to a invalid route plan
	 */
	public void setInvalidReason(InvalidReason reason) {
		setInvalidReason(reason, "");
	}

	public String getInvalidArguments() {
		return invalidArguments;
	}

	public InvalidReason getInvalidReason() {
		return invalidReason;
	}

	public Set<Integer> getPresetDepotList() {
		return presetDepotList;
	}

	public boolean isInPresetDepotList(int globalIdx){
		return presetDepotList.contains(globalIdx);
	}

	public void addPresetDepot(int globalIdx) {
		presetDepotList.add(globalIdx);
	}

	public void setDemand(float val) {
		this.demand[0] = val;
	}

	public void setDemands(float[] demands) {
		this.demand = demands;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) return true;
		if (o == null || getClass() != o.getClass()) return false;
		Node node = (Node) o;
		if (transferId != null || node.transferId != null) {
			if (!Objects.equals(transferId, node.transferId) || loadType != node.loadType) {
				return false;
			}
		}
		return idx == node.idx && globalIdx == node.globalIdx && externID.equals(node.externID);
	}

	@Override
	public int hashCode() {
		if (transferId != null) {
			return Objects.hash(externID, idx, globalIdx, transferId, loadType);
		}
		return Objects.hash(externID, idx, globalIdx);
	}

	@Override
	protected Object clone() throws CloneNotSupportedException {
		return super.clone();
	}
}
