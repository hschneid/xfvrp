package xf.xfvrp.report;

import xf.xfvrp.base.HubType;
import xf.xfvrp.base.LoadType;
import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;

/** 
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 *
 *
 * The Event is the atomic structure of a report and represents the
 * visit of a truck at a certain node. The values in a event are not
 * cummulative, so the summary objects contain the summed values.
 * 
 * Events are built up in the simulation process, when report object is
 * requested in the solution object.
 *  
 * @author hschneid
 *
 */
public class Event {

	private String id;
	private String shipId;
	
	private float distance = 0;
	private float travelTime = 0;
	private float duration = 0;
	private float[] amounts;

	private LoadType loadType = LoadType.UNDEF;
	private final SiteType siteType;
	private final HubType hubType;
	private final String transferId;
	
	private float arrival = 0;
	private float departure = 0;
	private float service = 0;
	private float waiting = 0;
	
	private float delay = 0;
	
	/**
	 * Starts a report event from a route node. Hub events retain their hub role;
	 * customer, depot and pause events do not have one.
	 */
	public Event(Node node) {
		super();
		this.id = node.getExternID();
		this.shipId = node.getShipID();
		
		this.siteType = node.getSiteType();
		this.hubType = node.getHubType();
		this.transferId = node.getTransferId();

		amounts = node.getDemand();
	}
	
	/**
	 * @return the shipID
	 */
	public String getID() {
		return id;
	}
	
	/**
	 * @return the distance
	 */
	public float getDistance() {
		return distance;
	}
	/**
	 * @param distance the distance to set
	 */
	public void setDistance(float distance) {
		this.distance = distance;
	}
	/**
	 * @return the amount
	 */
	public float[] getAmounts() {
		return amounts;
	}

	/**
	 * 
	 * @return
	 */
	public SiteType getSiteType() {
		return siteType;
	}
	
	/** Returns the role of a hub event, or {@code null} for all other sites. */
	public HubType getHubType() {
		return hubType;
	}

	/** Returns the shared key of a transfer, or {@code null} for other events. */
	public String getTransferId() {
		return transferId;
	}

	/** Returns the beginning of service, excluding waiting time. */
	public float getServiceStart() {
		return departure - service;
	}

	/**
	 * 
	 * @return
	 */
	public LoadType getLoadType() {
		return loadType;
	}
	
	/**
	 * 
	 * @param loadType
	 */
	public void setLoadType(LoadType loadType) {
		this.loadType = loadType;
	}
	
	/**
	 * @return the arrival
	 */
	public float getArrival() {
		return arrival;
	}
	/**
	 * @param arrival the arrival to set
	 */
	public void setArrival(float arrival) {
		this.arrival = arrival;
	}
	/**
	 * @return the departure
	 */
	public float getDeparture() {
		return departure;
	}
	/**
	 * @param departure the departure to set
	 */
	public void setDeparture(float departure) {
		this.departure = departure;
	}
	/**
	 * @return the service
	 */
	public float getService() {
		return service;
	}
	/**
	 * @param service the service to set
	 */
	public void setService(float service) {
		this.service = service;
	}
	/**
	 * @return the waiting
	 */
	public float getWaiting() {
		return waiting;
	}
	/**
	 * @param waiting the waiting to set
	 */
	public void setWaiting(float waiting) {
		this.waiting = waiting;
	}
	
	/**
	 * 
	 * @return
	 */
	public float getDelay() {
		return delay;
	}
	
	/**
	 * 
	 * @param delay
	 */
	public void setDelay(float delay) {
		this.delay = delay;
	}
	
	/**
	 * 
	 * @return
	 */
	public float getTravelTime() {
		return travelTime;
	}
	
	/**
	 * 
	 * @param travelTime
	 */
	public void setTravelTime(float travelTime) {
		this.travelTime = travelTime;
	}
	
	/**
	 * 
	 * @param duration
	 */
	public void setDuration(float duration) {
		this.duration = duration;
	}
	
	/**
	 * 
	 * @return
	 */
	public float getDuration() {
		return duration;
	}

	/**
	 * @return the shipId
	 */
	public String getShipID() {
		return shipId;
	}

	public void setAmounts(float[] amounts) {
		this.amounts = amounts;
	}
}
