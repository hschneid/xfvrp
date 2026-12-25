package xf.xfvrp

import spock.lang.Specification
import xf.xfvrp.base.*
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType
import xf.xfvrp.base.fleximport.FlexiImporter
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.Solution
import xf.xfvrp.opt.XFVRPOptTypes
import xf.xfvrp.opt.evaluation.EvaluationService
import xf.xfvrp.opt.init.ModelBuilder
import xf.xfvrp.report.StringWriter
import xf.xfvrp.report.build.ReportBuilder

import static xf.xfvrp.base.compartment.CompartmentType.*

class HubSpec extends Specification {

    def "Reports the imported profile of a transshipment hub without changing the direct PDP route"() {
        given:
        def vrp = createVrp([5, 7])
        vrp.parameters.setWithPDP(true)
        def capacity = [12, 0] as float[]
        def hub = vrp.addHub().setExternID('T').setStorageCapacity(capacity).setHubType(HubType.TRANSSHIPMENT)
                .setTimeWindow(40, 50).setOpen1(20).setClose1(30)
        if (delay != null) {
            hub.setTransferDelay(delay)
        }
        vrp.addCustomer().setExternID('P').setXlong(1).setShipID('S').setLoadType(LoadType.PICKUP).setDemand(1)
        vrp.addCustomer().setExternID('Z').setXlong(2).setShipID('S').setLoadType(LoadType.DELIVERY).setDemand(-1)

        when:
        vrp.executeRoutePlanning()
        capacity[0] = 100
        def report = vrp.report
        def node = report.model.nodes.find { it.externID == 'T' }
        def profile = node.transshipmentProfile
        def limits = profile.storageCapacity
        limits[1] = 100

        then:
        report.routes.size() == 1
        report.routes[0].events*.ID == ['D', 'P', 'Z', 'D']
        node.siteType == SiteType.HUB
        node.hubType == HubType.TRANSSHIPMENT
        node.getTimeWindow(25).toList() == [20, 30]
        node.getTimeWindow(45).toList() == [40, 50]
        profile.storageCapacity.toList() == [12, 0]
        profile.transferDelay == expectedDelay

        where:
        delay | expectedDelay
        null  | 0
        3.5f  | 3.5f
    }

    def "Rejects invalid hub settings through route planning"() {
        given:
        // The second compartment comes from the vehicle, not the customer or the hub.
        def vrp = createVrp([5, 7])
        vrp.addCustomer().setExternID('C').setDemand(1)
        def hub = vrp.addHub().setExternID('H').setHubType(type)
        if (capacity != null) {
            hub.setStorageCapacity(capacity as float[])
        }
        if (delay != null) {
            hub.setTransferDelay(delay)
        }

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains("Hub 'H'")
        error.message.contains(reason)

        where:
        type                  | capacity                     | delay                   | reason
        null                  | null                         | null                    | 'requires a hub type'
        HubType.TRANSSHIPMENT | null                         | null                    | 'Storage capacity is required'
        HubType.TRANSSHIPMENT | []                           | null                    | 'Expected 2 storage capacity values, but got 0'
        HubType.TRANSSHIPMENT | [1]                          | null                    | 'Expected 2 storage capacity values, but got 1'
        HubType.TRANSSHIPMENT | [1, 2, 3]                    | null                    | 'Expected 2 storage capacity values, but got 3'
        HubType.TRANSSHIPMENT | [1, -1]                      | null                    | 'compartment 2 must be finite and nonnegative'
        HubType.TRANSSHIPMENT | [1, Float.NaN]               | null                    | 'compartment 2 must be finite and nonnegative'
        HubType.TRANSSHIPMENT | [Float.POSITIVE_INFINITY, 1] | null                    | 'compartment 1 must be finite and nonnegative'
        HubType.TRANSSHIPMENT | [Float.NEGATIVE_INFINITY, 1] | null                    | 'compartment 1 must be finite and nonnegative'
        HubType.TRANSSHIPMENT | [1, 2]                       | -1f                     | 'Transfer delay must be finite and nonnegative'
        HubType.TRANSSHIPMENT | [1, 2]                       | Float.NaN               | 'Transfer delay must be finite and nonnegative'
        HubType.TRANSSHIPMENT | [1, 2]                       | Float.POSITIVE_INFINITY | 'Transfer delay must be finite and nonnegative'
        HubType.TRANSSHIPMENT | [1, 2]                       | Float.NEGATIVE_INFINITY | 'Transfer delay must be finite and nonnegative'
        HubType.REPLENISH     | [1, 2]                       | null                    | 'only allowed for transshipment hubs'
        HubType.REPLENISH     | null                         | 0f                      | 'only allowed for transshipment hubs'
    }

    def "Replenishment changes the capacity available to pickups and deliveries: #load, #types, hub=#replenish"() {
        given:
        def vrp = createVrp(capacity)
        vrp.addOptType(XFVRPOptTypes.ILS)
        types.each { vrp.addCompartment(it) }
        vrp.addHub().setExternID('T').setHubType(HubType.TRANSSHIPMENT).setYlat(5)
                .setStorageCapacity([2, 2] as float[])
        if (replenish) {
            vrp.addHub().setExternID('R').setHubType(HubType.REPLENISH).setYlat(5).setTimeWindow(1, 60)
        }
        vrp.addCustomer().setExternID('C1').setXlong(5).setYlat(5)
                .setLoadType(load).setDemand([1, 1] as float[])
        vrp.addCustomer().setExternID('C2').setXlong(-5).setYlat(5)
                .setLoadType(load).setDemand([1, 1] as float[])

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report
        def events = report.routes.collectMany { it.events }
        def hub = events.find { it.ID == 'R' }

        then:
        report.routes.size() == count
        report.summary.overloads.toList() == [0, 0]
        events.findAll { it.siteType == SiteType.CUSTOMER }*.ID.sort() == ['C1', 'C2']
        events.every { it.ID != 'T' }
        if (hubAmount != null) {
            assert hub.siteType == SiteType.HUB
            assert hub.hubType == HubType.REPLENISH
            assert hub.loadType == LoadType.PRELOAD_AT_DEPOT
            assert hub.amounts.toList() == hubAmount
            assert report.routes[0].events.first().amounts.toList() == depotAmount
            assert StringWriter.write(report).readLines().any { it.contains('; R;') && it.endsWith('; REPLENISH') }
        }

        where:
        replenish | load              | types                                          | capacity | count | hubAmount | depotAmount
        true      | LoadType.DELIVERY | []                                             | [1, 1]   | 1     | [1, 1]    | [1, 1]
        true      | LoadType.DELIVERY | [DELIVERY, DELIVERY]                           | [1, 1]   | 1     | [1, 1]    | [1, 1]
        true      | LoadType.DELIVERY | [DELIVERY, DELIVERY_NO_REPLENISH]              | [1, 2]   | 1     | [1, 0]    | [1, 2]
        true      | LoadType.DELIVERY | [DELIVERY, DELIVERY_NO_REPLENISH]              | [1, 1]   | 2     | null      | null
        true      | LoadType.DELIVERY | [DELIVERY_NO_REPLENISH, DELIVERY_NO_REPLENISH] | [1, 1]   | 2     | null      | null
        true      | LoadType.DELIVERY | [DELIVERY_NO_REPLENISH, DELIVERY_NO_REPLENISH] | [2, 2]   | 1     | null      | null
        false     | LoadType.DELIVERY | []                                             | [1, 1]   | 2     | null      | null
        true      | LoadType.PICKUP   | [PICKUP, PICKUP]                               | [1, 1]   | 1     | [0, 0]    | [0, 0]
        true      | LoadType.PICKUP   | [PICKUP, PICKUP_NO_REPLENISH]                  | [1, 1]   | 2     | null      | null
    }

    def "Replenishment preserves preset blocks and mixed compartments"() {
        given:
        def vrp = createVrp([5, 3])
        vrp.addOptType(XFVRPOptTypes.RELOCATE)
        vrp.addOptType(XFVRPOptTypes.ILS)
        vrp.addCompartment(MIXED_NO_REPLENISH)
        vrp.addCompartment(MIXED)
        vrp.addHub().setHubType(HubType.REPLENISH).setExternID('R').setXlong(80).setYlat(80)
        vrp.addCustomer().setExternID('A').setXlong(101).setYlat(101).setDemand([2, 1] as float[])
                .setLoadType(LoadType.PICKUP).setPresetBlockName('A').setPresetBlockPos(1)
        vrp.addCustomer().setExternID('B').setXlong(100).setYlat(100).setDemand([1, 2] as float[])
                .setLoadType(LoadType.DELIVERY).setPresetBlockName('A').setPresetBlockPos(2)
        vrp.addCustomer().setExternID('C').setXlong(103).setYlat(103).setDemand([2, 2] as float[])
                .setLoadType(LoadType.PICKUP).setPresetBlockName('B').setPresetBlockPos(1)
        vrp.addCustomer().setExternID('Z').setXlong(102).setYlat(102).setDemand([1, 1] as float[])
                .setLoadType(LoadType.DELIVERY).setPresetBlockName('B').setPresetBlockPos(2)

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report

        then:
        report.routes.size() == 1
        report.routes[0].events*.ID == ['D', 'A', 'B', 'R', 'C', 'Z', 'D']
        report.summary.overloads.toList() == [0, 0]
    }

    // Until XFVRP can build transfer routes itself, the transfer cases start with an internal solution.

    def "A transfer delays the receiver without changing either route's service times"() {
        given:
        def sol = plan(model(['X']), [['+X', 'ZX'], ['PX', '-X']])

        when:
        def result = new EvaluationService().evaluateTransferPlan(sol, true)
        def (receiver, sender) = new ReportBuilder().getReport(sol, result).routes

        then:
        result.feasible
        receiver.events*.ID == ['D', 'H', 'ZX', 'D']
        sender.events*.ID == ['D', 'PX', 'H', 'D']
        sender.events*.service == [0, 5, 2, 0]
        receiver.events*.service == [0, 5, 2, 0]
        sender.events[2].departure == 9
        receiver.events[1].arrival == 2
        receiver.events[1].serviceStart == 12
        receiver.events[1].waiting == 10
        receiver.events[1].transferId == 'X'
        sender.events[2].transferId == 'X'
        receiver.events[1].hubType == HubType.TRANSSHIPMENT
        receiver.events[1].loadType == LoadType.PICKUP
        sender.events[2].loadType == LoadType.DELIVERY
        receiver.events.last().departure == 23
        receiver.summary.nbrOfStops == 2
        sender.summary.pickups.toList() == [1, 0.5]
        sender.summary.deliveries.toList() == [0, 0]
        receiver.summary.pickups.toList() == [0, 0]
        receiver.summary.deliveries.toList() == [1, 0.5]
    }

    def "Rejects a transfer when the load cannot fit the hub window or waiting limit"() {
        given:
        def sol = plan(model(['X'], [hubCloses: [close], maxWaiting: maxWaiting]), [['PX', '-X'], ['+X', 'ZX']])
        def service = new EvaluationService()

        when:
        def result = service.evaluateTransferPlan(sol, true)

        then:
        !result.feasible
        result.routes().empty
        result.rejection().contains(reason)
        service.check(sol).penalty > 0
        sol.quality.cost == 0

        where:
        close | maxWaiting | reason
        13    | 100        | 'No service window'
        100   | 9          | 'Waiting time limit exceeded'
    }

    def "Waits for the next opening if the remaining time in the current window is too short"() {
        given:
        def sol = plan(model(['X'], [hubCloses: [13, 30]]), [['PX', '-X'], ['+X', 'ZX']])

        expect:
        new EvaluationService().evaluateTransferPlan(sol, true).routes()[1].transferEvents()[1].start() == 20
    }

    def "Waiting for a pickup on the sending route can make delivery after a transfer too late: #deliveryClose"() {
        given:
        def model = model(['X', 'A'], [hubCloses: [200], maxWaiting: 200,
                                      windows: [PX: [10, 50], PA: [100, 150], ZX: [0, deliveryClose]]])
        def sol = plan(model, [['PX', 'PA', '-X', '-A'], ['+X', '+A', 'ZX', 'ZA']])

        when:
        def result = new EvaluationService().evaluateTransferPlan(sol, true)

        then:
        result.feasible == feasible
        if (feasible) {
            def (sender, receiver) = result.routes()
            assert sender.transferEvents()[1].start() == 10
            assert sender.transferEvents()[2].start() == 100
            assert receiver.transferEvents()[1..2].every { it.start() > 100 }
            assert receiver.transferEvents().find { it.node().externID == 'ZX' }.start() > 100
        } else {
            assert result.routes().empty
            assert result.rejection() == 'No service window fits the operation at ZX.'
        }

        where:
        deliveryClose | feasible
        99            | false
        200           | true
    }

    def "Hub storage rejects overlap but frees capacity at the same timestamp: #secondPickup"() {
        given:
        def sol = plan(model(['X', 'Y'], [storageCapacity: [2, 0.75], windows: [PY: [secondPickup, 100]]]),
                [['PX', '-X'], ['+X', 'ZX'], ['PY', '-Y'], ['+Y', 'ZY']])

        when:
        def result = new EvaluationService().evaluateTransferPlan(sol, true)

        then:
        result.feasible == feasible
        if (!feasible) {
            assert result.routes().empty
            assert result.rejection().contains('Storage capacity exceeded at hub H, compartment 2')
        }

        where:
        secondPickup | feasible
        1            | false
        4            | true
    }

    def "Only a cycle between operations blocks a reciprocal transfer"() {
        given:
        def model = model(['X', 'Y'])
        def blocked = plan(model, [['PX', '+Y', '-X', 'ZY'], ['PY', '+X', '-Y', 'ZX']])
        def ordered = plan(model, [['PX', '-X', '+Y', 'ZY'], ['PY', '-Y', '+X', 'ZX']])
        def service = new EvaluationService()

        when:
        def failure = service.evaluateTransferPlan(blocked, true)

        then:
        failure.routes().empty
        failure.rejection().contains('Cyclic transfer dependencies')
        service.evaluateTransferPlan(ordered, false).feasible
    }

    def "A fractional vehicle overload rejects the whole transfer plan through the route penalty"() {
        given:
        def model = model(['X'], [vehicleCapacity: [0.9999f, 2]])
        def sol = plan(model, [['PX', '-X'], ['+X', 'ZX']])
        def service = new EvaluationService()

        expect:
        service.check(sol).penalty > 0
        service.evaluateTransferPlan(sol, false).rejection().contains('violates its route constraints')
    }

    def "Transfer presence follows route edits, copies and compaction"() {
        given:
        def sol = plan(model(['X']), [['PX', '-X'], ['+X', 'ZX']])
        def copy = sol.copy()
        def depot = sol.model.nodes[0]

        when:
        copy.deleteRoute(0)
        NormalizeSolutionService.finishOptimization(copy)

        then:
        copy.hasTransfers()
        copy.hasTransfers(0)
        !copy.hasTransfers(1)

        when:
        copy.setRoute(0, [depot, depot] as Node[])

        then:
        !copy.hasTransfers()
        sol.hasTransfers()
    }

    /** Creates a one-hub PDP fixture with integer travel times and different load and unload durations. */
    private static XFVRPModel model(List<String> shipments, Map options = [:]) {
        def importer = new FlexiImporter()
        importer.getDepotData().setExternID('D')
        def hub = importer.getHubData().setExternID('H').setXlong(2).setHubType(HubType.TRANSSHIPMENT)
                .setStorageCapacity(options.getOrDefault('storageCapacity', [2, 2]) as float[]).setTransferDelay(3)
        def closes = options.getOrDefault('hubCloses', [100])
        def windows = options.getOrDefault('windows', [:])
        closes.eachWithIndex { close, i -> hub.setTimeWindow(i * 20, close) }
        shipments.each { id ->
            def pickup = 'P' + id
            def delivery = 'Z' + id
            importer.getCustomerData().setExternID(pickup).setXlong(1).setShipID(id)
                    .setLoadType(LoadType.PICKUP).setServiceTime(5).setDemand([1, 0.5] as float[])
                    .setTimeWindow(windows.getOrDefault(pickup, [1, 100]) as float[])
            def drop = importer.getCustomerData().setExternID(delivery).setXlong(3).setShipID(id)
                    .setLoadType(LoadType.DELIVERY).setServiceTime(2).setDemand([-1, -0.5] as float[])
            if (windows.containsKey(delivery)) {
                drop.setTimeWindow(windows[delivery] as float[])
            }
        }
        importer.getVehicleData().setCapacity(options.getOrDefault('vehicleCapacity', [2, 2]) as float[])
                .setMaxWaitingTime(options.getOrDefault('maxWaiting', 100))
        importer.finishImport()
        def status = new StatusManager()
        def vehicles = importer.vehicles
        def params = new XFVRPParameter()
        params.setWithPDP(true)
        return new ModelBuilder().build(importer.getNodes(vehicles, status), importer.compartmentTypes,
                vehicles[0], new EucledianMetric(), params, status)
    }

    /** Converts named stops into fixed routes; +X and -X are the two hub operations for shipment X. */
    private static Solution plan(XFVRPModel model, List<List<String>> orders) {
        def stops = model.nodes.collectEntries { [(it.externID): it] }
        model.customerNodes.each { node ->
            def sign = '-'
            if (node.loadType == LoadType.PICKUP) {
                sign = '+'
            }
            stops[sign + node.shipID] = stops.H.createTransferOperation(node.shipID, node)
        }
        def solution = new Solution(model)
        orders.each { route -> solution.addRoute((['D'] + route + ['D']).collect { stops[it] } as Node[]) }
        return solution
    }

    private static XFVRP createVrp(List<Integer> capacity) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('D')
        vrp.addVehicle().setName('V').setCapacity(capacity as float[]).setFixCost(10)
        return vrp
    }
}
