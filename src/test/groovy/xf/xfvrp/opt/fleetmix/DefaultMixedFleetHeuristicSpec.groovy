package xf.xfvrp.opt.fleetmix

import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.*
import xf.xfvrp.base.fleximport.FlexiImporter
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.XFVRPOptTypes
import xf.xfvrp.opt.init.precheck.PreCheckService
import xf.xfvrp.report.Report
import xf.xfvrp.report.RouteReport

/** Greedy type order, route ranking, and retention of orders for subsequent vehicle runs. */
class DefaultMixedFleetHeuristicSpec extends Specification {
    def "Selects greedy planning for multiple types with #mode, ignoring replenishment and preset heads"() {
        given:
        def importer = new FlexiImporter()
        importer.getDepotData().setExternID('D')
        ['V', 'W'].each { importer.getVehicleData().setName(it).setCapacity([6] as float[]) }
        def pick = importer.getCustomerData().setExternID('P').setDemand(1).setLoadType(LoadType.PICKUP)
        def drop = importer.getCustomerData().setExternID('Z').setDemand(amount).setLoadType(LoadType.DELIVERY)
        if (pdp) {
            pick.setShipID('S')
            drop.setShipID('S')
        }
        if (replenish) {
            importer.getHubData().setExternID('R').setHubType(HubType.REPLENISH)
        }
        def parameters = new XFVRPParameter()
        if (headed) {
            parameters.setPredefinedSolutionString('{[D|V](P,Z)}')
        }
        def input = new PreCheckService().readAndCheck(importer, parameters, new EucledianMetric(), [], new StatusManager())

        expect:
        new FleetOptimizationSelector().select(input, parameters).class == DefaultMixedFleetHeuristic
        input.pdp() == pdp

        where:
        mode               | pdp   | amount | replenish | headed
        'headed VRPPD'     | false | 1      | false     | true
        'PDP'              | true  | -1     | false     | false
        'PDP with refill'  | true  | -1     | true      | false
    }

    def "Distributes all customers by priority and capacity, respecting a customer restriction (#restricted)"() {
        given:
        def vrp = ordinary()
        vrp.addVehicle().setName('V1').setPriority(1).setCapacity([4] as float[]).setCount(1).setFixCost(11).setVarCost(4)
        vrp.addVehicle().setName('V2').setPriority(2).setCapacity([3] as float[]).setCount(1).setFixCost(11).setVarCost(5)
        vrp.addVehicle().setName('V3').setPriority(3).setCapacity([2] as float[]).setCount(1).setFixCost(14).setVarCost(6)
        (1..6).each { i ->
            def customer = vrp.addCustomer().setExternID('n' + i).setDemand(1)
            if (restricted && i == 6) {
                customer.setPresetBlockVehicleList(['V3'] as Set)
            }
        }
        vrp.addOptType(XFVRPOptTypes.RELOCATE)

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report

        then: 'every order is served exactly once, and type-specific allocation is visible'
        report.routes.collectMany { it.events }.findAll { it.siteType == SiteType.CUSTOMER }*.ID.sort() == (1..6).collect { 'n' + it }
        report.errors.statistics.isEmpty()
        report.routes.find { it.vehicle.name == 'V1' }.events.size() == 6
        if (restricted) {
            assert report.routes*.vehicle*.name == ['V1', 'V2', 'V3']
            assert report.routes.find { it.vehicle.name == 'V3' }.events*.ID == ['D', 'n6', 'D']
        } else {
            assert report.routes*.vehicle*.name == ['V1', 'V2']
            assert report.routes.find { it.vehicle.name == 'V2' }.events.size() == 4
        }

        where:
        restricted << [false, true]
    }

    def "Skips the first type due to #reason, serves feasible shipments and reports only the infeasible shipment"() {
        given:
        def vrp = ordinary()
        vrp.addVehicle().setName('Unused').setPriority(1).setCapacity([firstCapacity] as float[]).setCount(1)
        vrp.addVehicle().setName('Big').setPriority(2).setCapacity([6] as float[]).setCount(1)
        ['Good': 2, 'Bad': 7].each { id, amount ->
            def pickup = vrp.addCustomer().setExternID('+' + id).setShipID(id).setLoadType(LoadType.PICKUP).setDemand(amount).setXlong(1)
            def delivery = vrp.addCustomer().setExternID('-' + id).setShipID(id).setLoadType(LoadType.DELIVERY).setDemand(-amount).setXlong(2)
            if (restricted && id == 'Good') {
                pickup.setPresetBlockVehicleList(['Big'] as Set)
                delivery.setPresetBlockVehicleList(['Big'] as Set)
            }
        }

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes*.vehicle*.name == ['Big']
        vrp.report.routes[0].events*.ID == ['D', '+Good', '-Good', 'D']
        vrp.report.errors.statistics == [(InvalidReason.UNPLANNED.toString()): 2]
        ['+Bad', '-Bad'].every { id -> vrp.report.errors.errorDescriptions.any { it.contains(id) } }

        where:
        reason               | firstCapacity | restricted
        'capacity'           | 1             | false
        'vehicle allowlist'  | 6             | true
    }

    def "Does not reserve a later headed tour ahead of the greedy first order"() {
        given:
        def vrp = ordinary()
        vrp.addVehicle().setName('First').setPriority(1).setCapacity([6] as float[]).setCount(1)
        vrp.addVehicle().setName('Second').setPriority(2).setCapacity([6] as float[]).setCount(1)
        vrp.addCustomer().setExternID('A').setDemand(1)
        vrp.addCustomer().setExternID('B').setDemand(1)
        vrp.parameters.setPredefinedSolutionString('{(A),[D|First](B)}')

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes*.vehicle*.name == ['First']
        vrp.report.routes[0].events*.ID == ['D', 'A', 'D']
        vrp.report.errors.statistics[InvalidReason.UNPLANNED.toString()] == 1
        vrp.report.errors.errorDescriptions.any { it.contains('B') && it.contains('UNPLANNED') }
    }

    def "Ranks by cost per amount and excludes delayed routes while honoring available units"() {
        given: 'a unit test isolates ranking from route construction and optimization'
        def vehicle = new util.instances.TestVehicle(capacity: [6], fixCost: 10, varCost: 5).getVehicle()
        vehicle.setNbrOfAvailableVehicles(2)
        def report = new Report((XFVRPModel) null)
        def expensive = route(vehicle, 10, 2, 0) // 30 per amount
        def economical = route(vehicle, 20, 10, 0) // 11 per amount
        def best = route(vehicle, 10, 10, 0) // 6 per amount
        def delayed = route(vehicle, 1, 100, 1)
        [expensive, economical, best, delayed].each { report.add(it) }

        expect:
        new MixedFleetSelector().getBestRoutes(vehicle, report) == [best, economical]
        new MixedFleetSelector().getBestRoutes(vehicle, new Report((XFVRPModel) null)).isEmpty()
        def zeroAmount = route(vehicle, 0, 0, 0)
        def withZeroAmount = new Report((XFVRPModel) null)
        [zeroAmount, best, economical, delayed].each { withZeroAmount.add(it) }
        new MixedFleetSelector().getBestRoutes(vehicle, withZeroAmount) == [zeroAmount, best]
    }

    private static RouteReport route(Vehicle vehicle, int duration, int amount, int delay) {
        def report = new RouteReport(vehicle)
        report.summary.duration = duration
        report.summary.pickups[0] = amount
        report.summary.delay = delay
        report.summary.nbrOfEvents = 1
        return report
    }

    private static XFVRP ordinary() {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('D')
        return vrp
    }
}
