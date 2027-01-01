package xf.xfvrp.base.fleximport;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.ShipmentConverter;
import xf.xfvrp.base.Vehicle;
import xf.xfvrp.base.compartment.CompartmentInitializer;
import xf.xfvrp.base.compartment.CompartmentType;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.base.monitor.StatusManager;
import xf.xfvrp.base.preset.*;

import java.util.ArrayList;
import java.util.List;

/** 
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 *
 *
 * FlexiImporter is the class which holds the concept for flexible and adaptive
 * import of data into the XFVRP suite. The general points are
 * - abstraction of data handling between chaotic user and stable algorithms
 * - abstraction of import sequence (which data is first?)
 * - Easy-to-fill data objects by eliminating import methods (set/add) with static parameters
 * - Handling of vehicles (default or fleet)
 * - Assiging the vehicle priority by sorting the vehicles with their capacities
 * 
 * After import collected data can be accessed XFVRP suite. 
 * 
 * @author hschneid
 *
 */
public class FlexiImporter {

	private final List<DepotData> depotList = new ArrayList<>();
	private final List<CustomerData> customerList = new ArrayList<>();
	private final List<HubData> hubList = new ArrayList<>();
	private final List<VehicleData> vehicleList = new ArrayList<>();
	private final List<CompartmentType> compartmentTypes = new ArrayList<>();

	public final VehicleData defaultVehicle = VehicleData.createDefault();

	private DepotData lastDepotData = null;
	private CustomerData lastCustomerData = null;
	private HubData lastHubData = null;
	private VehicleData lastVehicleData = null;

	/**
	 * Standard constructor
	 * 
	 * Here default vehicle is added to data.
	 */
	public FlexiImporter() {
		vehicleList.add(defaultVehicle);
	}

	/**
	 * Transforms the imported depots, hubs and customers into an array for the internal
	 * algorithms. Both hub roles are retained as locations, but only replenish hubs
	 * provide replenishment. Storage limits must match the final model compartments and are never padded.
	 */
	public Node[] getNodes(Vehicle[] vehicles, StatusManager statusManager) {
		int idx = 0;
		Node[] nodes = new Node[depotList.size() + hubList.size() + customerList.size()];
	
		// Depots
		for (DepotData dep : depotList) {
			nodes[idx] = dep.createDepot(idx);
			idx++;
		}
		
		// Replenishing depots and transshipment sites
		for (var hub : hubList) {
			nodes[idx] = hub.createHub(idx);
			idx++;
		}
	
		// Customers
		for (CustomerData cust : customerList) {
			nodes[idx] = cust.createCustomer(idx);
			idx++;
		}
		
		// Convert external node data to internal node data
		// Indexing, replacing, transforming
		CompartmentInitializer.check(nodes, compartmentTypes, vehicles);
		checkStorageCompartments(nodes);
		BlockedVehicleListConverter.convert(nodes, customerList, vehicles, statusManager);
		BlockNameConverter.convert(nodes, customerList);
		BlockPositionConverter.convert(nodes, customerList);
		PresetBlacklistedNodeConverter.convert(nodes, customerList);
		PresetDepotConverter.convert(nodes, customerList, statusManager);
		ShipmentConverter.convert(nodes, customerList);

		for (int i = 0; i < nodes.length; i++) {
			nodes[i].setIdx(i);
		}

		return nodes;
	}

	/** Validates the storage vector after the vehicle and customer compartments have been resolved. */
	private void checkStorageCompartments(Node[] nodes) {
		var start = depotList.size();
		var expected = compartmentTypes.size();
		for (int i = start; i < start + hubList.size(); i++) {
			var hub = nodes[i];
			var profile = hub.getTransshipmentProfile();
			if (profile != null && profile.getNbrOfCompartments() != expected) {
				throw new XFVRPException(XFVRPExceptionType.ILLEGAL_INPUT, "Hub '" + hub.getExternID()
						+ "': Expected " + expected + " storage capacity values, but got " + profile.getNbrOfCompartments() + ".");
			}
		}
	}

	/**
	 * If XFVRP suite begins execution, the import process is finished
	 * and all achieved data objects are finalized and inserted into the
	 * data lists.
	 */
	public void finishImport() {
		if(lastDepotData != null)
			depotList.add(lastDepotData);
		if(lastCustomerData != null)
			customerList.add(lastCustomerData);
		if (lastHubData != null) {
			hubList.add(lastHubData);
		}
		if(lastVehicleData != null)
			vehicleList.add(lastVehicleData);

		lastDepotData = null;
		lastCustomerData = null;
		lastHubData = null;
		lastVehicleData = null;
	}

	/**
	 * Achieve a depot data object, where user can import data in any
	 * sequence. The call of this method means, that the last achieved
	 * depot data object is finalized and added to the internal depot list.
	 * 
	 * @return Depot data, where user can import data in any sequence
	 */
	public DepotData getDepotData() {
		if(lastDepotData != null)
			depotList.add(lastDepotData);

		lastDepotData = new DepotData();

		return lastDepotData;
	}

	/**
	 * Achieve a customer data object, where user can import data in any
	 * sequence. The call of this method means, that the last achieved
	 * customer data object is finalized and added to the internal customer list.
	 * 
	 * @return Customer data, where user can import data in any sequence
	 */
	public CustomerData getCustomerData() {
		if(lastCustomerData != null)
			customerList.add(lastCustomerData);

		lastCustomerData = new CustomerData();

		return lastCustomerData;
	}

	/**
	 * Returns a data object describing a hub. At a replenish hub, eligible loaded amounts
	 * are cleared and replenished. Hubs are optional. Starting a new hub stores the
	 * previously configured one, if any.
	 * The caller must set the role before the imported nodes are built.
	 */
	public HubData getHubData() {
		if (lastHubData != null) {
			hubList.add(lastHubData);
		}
		lastHubData = new HubData();
		return lastHubData;
	}

	/**
	 * Achieve a vehicle data object, where user can import data in any
	 * sequence. The call of this method means, that the last achieved
	 * vehicle data object is finalized and added to the internal vehicle list.
	 * 
	 * By achieving a vehicle data object, the default vehicle is put out of
	 * vehicle list. So the default vehicle parameter have to be announced in
	 * specific own vehicle data.
	 * 
	 * @return Container data, where user can import data in any sequence
	 */
	public VehicleData getVehicleData() {
		// Zur Sicherheit wird das default-vehicle entfernt, auch wenn es
		// offensichtlich nicht mehr im Set drin ist.
		vehicleList.remove(defaultVehicle);

		if(lastVehicleData != null) {
			vehicleList.add(lastVehicleData);
		}

		lastVehicleData = new VehicleData();

		return lastVehicleData;
	}

	public void addCompartmentType(CompartmentType type) {
		compartmentTypes.add(type);
	}

	/**
	 * Clears all imported customers
	 */
	public void clearCustomers() {
		customerList.clear();
	}

	/**
	 * Clears all imported depots.
	 */
	public void clearDepots() {
		depotList.clear();
	}

	/**
	 * Removes all inserted vehicles and reset the planning parameters to default.
	 * (See setCapacity() and setMaxRouteDuration() )
	 */
	public void clearVehicles() {
		vehicleList.clear();
		vehicleList.add(defaultVehicle);
	}

	public List<DepotData> getDepotList() {
		return depotList;
	}

	public List<CustomerData> getCustomerList() {
		return customerList;
	}

	public CompartmentType[] getCompartmentTypes() {return compartmentTypes.toArray(new CompartmentType[0]);}

	public Vehicle[] getVehicles() throws XFVRPException {
		Vehicle[] vehicles = new Vehicle[vehicleList.size()];
		for (int i = 0; i < vehicleList.size(); i++) {
			vehicles[i] = vehicleList.get(i).createVehicle(i);
		}

		return vehicles;
	}
}
