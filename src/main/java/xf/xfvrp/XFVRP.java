package xf.xfvrp;

import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.XFVRPParameter;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.monitor.StatusCode;
import xf.xfvrp.base.xfvrp.XFVRPData;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.XFVRPOptType;
import xf.xfvrp.opt.fleetmix.FleetOptimizationSelector;
import xf.xfvrp.opt.init.precheck.PreCheckService;
import xf.xfvrp.report.Report;
import xf.xfvrp.report.build.ReportBuilder;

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
 * XFVRP is central user interface for this suite. 
 * It combines all methods for data import, optimization execution, parameters and
 * retrieval of solutions.
 *
 * The modeling of this class represents a state machine, where iteratively several 
 * methods must be called. The execution method take all inserted data and parameters
 * and start the optimizers.
 *
 *
 * @author hschneid
 *
 */
public class XFVRP extends XFVRPData {

	private final XFVRPParameter parameters = new XFVRPParameter();

	/* List of optimization procedures */
	private final List<XFVRPOptBase> optList = new ArrayList<>();

	/* Last model for the last created solution */
	private XFVRPModel lastModel;

	/* Solutions - List of generated solutions per each vehicle type*/
	private final List<Solution> vehicleSolutionList = new ArrayList<>();

	/**
	 * Calculates the VRP with the before inserted data
	 * by addDepot(), addCustomer(), addMetric() and 
	 * addVehicle() or the parameters setCapacity() and setMaxRouteDuration()
	 */
	public void executeRoutePlanning() throws XFVRPException {
		statusManager.fireMessage(StatusCode.RUNNING, "XFVRP started");
		statusManager.setStartTime();

		vehicleSolutionList.clear();
		lastModel = null;

		// Convert and check input
		var input = new PreCheckService().readAndCheck(importer, parameters, metric, optList, statusManager);

		// Optimize
		var heuristic = new FleetOptimizationSelector().select(input, parameters);
		var vehicleSolutions = heuristic.execute(input, metric, parameters, optList, statusManager);

		vehicleSolutionList.addAll(vehicleSolutions);
		for (var solution : vehicleSolutions) {
			if (solution.getModel() != null) {
				lastModel = solution.getModel();
			}
		}

		statusManager.fireMessage(StatusCode.FINISHED, "XFVRP finished successfully.");
	}

	/**
	 * Uses the last planned solution and turns it
	 * into a report representation.
	 *
	 * All route plan informations can be akquired by this report.
	 *
	 * @return A report data structure with detailed information about the route plan or null if no solution was calculated.
	 */
	public Report getReport() throws XFVRPException {
		if(!vehicleSolutionList.isEmpty()) {
			Report rep = new Report(lastModel);
			for (Solution sol : vehicleSolutionList)
				rep.importReport(new ReportBuilder().getReport(sol));

			return rep;
		}
		return null;
	}

	/**
	 * Adds a certain optimization algorithm out
	 * of the spectrum of accessible methods in
	 * the enumeration XFVRPOptType.
	 *
	 * @param type algorithm type. it can't be null.
	 */
	public void addOptType(XFVRPOptType type) throws XFVRPException {
		if(type != null)
			optList.add(type.create());
	}

	/**
	 * Clears all added optimization algorithms
	 */
	public void clearOptTypes() {
		optList.clear();
	}

	public XFVRPParameter getParameters() {
		return parameters;
	}

	// TODO: Obsolete
	public XFVRPData getData() {
		return this;
	}
}
