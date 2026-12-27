package xf.xfvrp;

import xf.xfvrp.base.NormalizeSolutionService;
import xf.xfvrp.base.XFVRPModel;
import xf.xfvrp.base.XFVRPParameter;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.base.monitor.StatusCode;
import xf.xfvrp.base.xfvrp.XFVRPData;
import xf.xfvrp.opt.Solution;
import xf.xfvrp.opt.XFVRPOptBase;
import xf.xfvrp.opt.XFVRPOptSplitter;
import xf.xfvrp.opt.XFVRPOptType;
import xf.xfvrp.opt.fleetmix.DefaultMixedFleetHeuristic;
import xf.xfvrp.opt.fleetmix.IMixedFleetHeuristic;
import xf.xfvrp.opt.fleetmix.IMixedFleetHeuristic.RoutePlanningFunction;
import xf.xfvrp.opt.improve.XFVRPNoOpt;
import xf.xfvrp.opt.init.ModelBuilder;
import xf.xfvrp.opt.init.precheck.CheckedPreset;
import xf.xfvrp.opt.init.precheck.CheckedPreset.Scope;
import xf.xfvrp.opt.init.precheck.PreCheckService;
import xf.xfvrp.opt.init.precheck.PreCheckService.Input;
import xf.xfvrp.opt.init.solution.InitialSolutionBuilder;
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
	private IMixedFleetHeuristic mixedFleetHeuristic = new DefaultMixedFleetHeuristic();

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
		var optimize = optList.stream().anyMatch(opt -> !(opt instanceof XFVRPNoOpt));
		var input = new PreCheckService().readAndCheck(importer, parameters, metric, optimize, statusManager);
		vehicleSolutionList.addAll(planRoutes(input));

		statusManager.fireMessage(StatusCode.FINISHED, "XFVRP finished successfully.");
	}

	/** Dispatches the checked input: joint plans are not split by the mixed fleet selector. */
	private List<Solution> planRoutes(Input input) {
		var preset = input.preset();
		var modelBuilder = new ModelBuilder();
		if (preset != null && preset.scope() == Scope.FLEET_PLAN) {
			var model = modelBuilder.buildFleet(input.nodes(), input.compartments(), input.vehicles(), metric, parameters, statusManager);
			return List.of(buildAndOptimize(model, preset));
		}

		var precheck = new PreCheckService();
		RoutePlanningFunction planVehicle = bag -> {
			// Eligibility depends on the vehicle and on what remains after the previous fleet step.
			var nodes = precheck.selectForVehicle(bag.nodes(), bag.vehicle(), parameters.isWithPDP(), preset != null);
			var model = modelBuilder.build(nodes, bag.compartmentTypes(), bag.vehicle(), metric, parameters, statusManager);
			return buildAndOptimize(model, preset);
		};
		if (preset != null && preset.scope() == Scope.SINGLE_PLAN) {
			return planIntact(input, planVehicle);
		}
		return mixedFleetHeuristic.execute(input.nodes(), input.compartments(), input.vehicles(),
				planVehicle, metric, parameters, statusManager);
	}

	/** Keeps the first feasible single-type plan intact instead of selecting or reconstructing its tours. */
	private List<Solution> planIntact(Input input, RoutePlanningFunction planning) {
		XFVRPException rejection = null;
		for (var vehicle : input.vehicles()) {
			try {
				return List.of(planning.apply(new RoutingDataBag(input.nodes(), input.compartments(), vehicle)));
			} catch (XFVRPException e) {
				if (e.getType() != XFVRPExceptionType.ILLEGAL_INPUT) {
					throw e;
				}
				rejection = e;
			}
		}
		if (rejection != null) {
			throw rejection;
		}
		return List.of();
	}

	private Solution buildAndOptimize(XFVRPModel model, CheckedPreset preset) {
		var solution = new InitialSolutionBuilder().build(model, statusManager, preset);
		// VRP optimizations, if initiated solution has appropriate length
		if (!model.hasFleet() && solution.isValid()) {
			solution = optimize(solution, model);
			NormalizeSolutionService.normalizeRoute(solution);
		}
		lastModel = model;
		return solution;
	}

	private Solution optimize(Solution solution, XFVRPModel model) {
		/*
		 * For each optimization procedure the current plan is searched for improvements.
		 * Where supported, splitting a large plan into smaller plans speeds up this search.
		 */
		var splitter = new XFVRPOptSplitter();
		for (var optimizer : optList) {
			statusManager.fireMessage(StatusCode.RUNNING, "Optimization for algorithm " + optimizer.getClass().getSimpleName() + " started.");
			try {
				if (parameters.isRouteSplittingAllowed() && optimizer.isSplittable) {
					solution = splitter.execute(solution, model, statusManager, optimizer);
				} else {
					solution = optimizer.execute(solution, model, statusManager);
				}
			} catch (UnsupportedOperationException e) {
				statusManager.fireMessage(StatusCode.EXCEPTION, "Splitting encountert problem:\n" + e.getMessage());
			}
		}
		return solution;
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
		if(vehicleSolutionList.size() > 0) {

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
