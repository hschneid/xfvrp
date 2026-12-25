package xf.xfvrp.base.fleximport;

import xf.xfvrp.base.*;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/**
 * Defines the fields for a hub location in XFVRP. Setters can be called in any order.
 * Fields use defaults where possible, but the hub role must be set before planning.
 *
 * <p>Each setter returns this data object, so settings can be chained. Setting a value
 * again replaces the previous value, except for {@link #setTimeWindow(float, float)},
 * which adds an opening interval. There is no setter to clear the opening interval list.
 *
 * @author hschneid
 */
public class HubData extends NodeData {

	private HubType hubType;
	private float[] storageCapacity;
	private Float transferDelay;

	/**
	 * Sets the hub role. A replenish hub can reset eligible compartments; a transshipment
	 * hub is currently a candidate site only and is not scheduled automatically.
	 */
	public HubData setHubType(HubType type) {
		hubType = type;
		return this;
	}

	/**
	 * Sets the storage limits for a transshipment hub, one finite, nonnegative value per
	 * compartment. Zero disallows storage in that compartment. The array is copied at import.
	 */
	public HubData setStorageCapacity(float[] capacity) {
		storageCapacity = capacity;
		return this;
	}

	/**
	 * Sets the minimum time between unloading and loading for a transshipment hub.
	 * This delay defaults to zero and does not include either operation's service time.
	 */
	public HubData setTransferDelay(float delay) {
		transferDelay = delay;
		return this;
	}

	/**
	 * Sets the external hub ID, which must be unique among the locations in the model.
	 * @param externID the external ID to set
	 */
	public HubData setExternID(String externID) {
		this.externID = externID;
		return this;
	}

	/**
	 * Sets the location ID used by metrics that look up travel data by ID.
	 * @param geoId the geographic ID to set
	 */
	public HubData setGeoId(int geoId) {
		this.geoId = geoId;
		return this;
	}

	/**
	 * Sets the hub longitude or X coordinate for coordinate-based metrics.
	 * @param xlong the X coordinate to set
	 */
	public HubData setXlong(float xlong) {
		this.xlong = xlong;
		return this;
	}

	/**
	 * Sets the hub latitude or Y coordinate for coordinate-based metrics.
	 * @param ylat the Y coordinate to set
	 */
	public HubData setYlat(float ylat) {
		this.ylat = ylat;
		return this;
	}

	/** Adds an opening window. Repeated calls add alternatives rather than replace earlier windows. */
	public HubData setTimeWindow(float open, float close) {
		this.timeWindowList.add(new float[]{open, close});
		return this;
	}

	/**
	 * Sets the start of the first window when configuring it through separate start and end values.
	 * @param open1 the first opening time to set
	 */
	public HubData setOpen1(float open1) {
		this.open1 = open1;
		return this;
	}

	/**
	 * Sets the end of the first window when configuring it through separate start and end values.
	 * @param close1 the first closing time to set
	 */
	public HubData setClose1(float close1) {
		this.close1 = close1;
		return this;
	}

	/**
	 * Sets the start of the optional second window.
	 * @param open2 the second opening time to set
	 */
	public HubData setOpen2(float open2) {
		this.open2 = open2;
		return this;
	}

	/**
	 * Sets the end of the optional second window.
	 * @param close2 the second closing time to set
	 */
	public HubData setClose2(float close2) {
		this.close2 = close2;
		return this;
	}

	/** Builds the site node. A transshipment site has no load operation of its own. */
	Node createHub(int idx) {
		if (hubType == null) {
			throw new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, "Hub '" + externID + "' requires a hub type.");
		}
		var profile = createTransshipmentProfile();
		checkTimeWindows();

		var load = LoadType.UNDEF;
		if (hubType == HubType.REPLENISH) {
			load = LoadType.REPLENISH;
		}

		return new Node(
				idx,
				externID,
				SiteType.HUB,
				hubType,
				profile,
				xlong,
				ylat,
				geoId,
				new float[0],
				timeWindowList.toArray(new float[0][]),
				0,
				0,
				load,
				0,
				"",
				0
		);
	}

	/** Builds and validates the transfer settings once the hub role is known. */
	private TransshipmentProfile createTransshipmentProfile() {
		if (hubType != HubType.TRANSSHIPMENT) {
			if (storageCapacity != null || transferDelay != null) {
				throw new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, "Hub '" + externID
						+ "': Storage capacity and transfer delay are only allowed for transshipment hubs.");
			}
			return null;
		}

		var delay = 0f;
		if (transferDelay != null) {
			delay = transferDelay;
		}
		try {
			return new TransshipmentProfile(storageCapacity, delay);
		} catch (IllegalArgumentException e) {
			throw new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, "Hub '" + externID + "': " + e.getMessage(), e);
		}
	}
}
