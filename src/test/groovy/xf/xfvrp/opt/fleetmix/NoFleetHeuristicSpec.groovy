package xf.xfvrp.opt.fleetmix

import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.*
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType
import xf.xfvrp.base.fleximport.FlexiImporter
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.XFVRPOptBase
import xf.xfvrp.opt.XFVRPOptTypes
import xf.xfvrp.opt.init.precheck.PreCheckService

/** Shallow orchestration tests; move mechanics remain in MoveSpec and the operator specs. */
class NoFleetHeuristicSpec extends Specification {
    def "Selects one-type planning independently of #mode and its unit count"() {
        given:
        def importer = new FlexiImporter()
        importer.getDepotData().setExternID('D')
        importer.getVehicleData().setName('V').setCapacity([6] as float[]).setCount(5)
        def pick = importer.getCustomerData().setExternID('P').setDemand(1).setLoadType(LoadType.PICKUP)
        def drop = importer.getCustomerData().setExternID('Z').setDemand(amount).setLoadType(LoadType.DELIVERY)
        if (pdp) {
            pick.setShipID('S')
            drop.setShipID('S')
        }
        if (transfers) {
            importer.getHubData().setExternID('H').setHubType(HubType.TRANSSHIPMENT).setStorageCapacity([6] as float[])
        }
        def parameters = new XFVRPParameter()
        def input = new PreCheckService().readAndCheck(importer, parameters, new EucledianMetric(), [], new StatusManager())

        expect:
        input.nbrOfVehicles() == 1
        input.pdp() == pdp
        new FleetOptimizationSelector().select(input, parameters).class == NoFleetHeuristic

        where:
        mode               | pdp   | amount | transfers
        'VRPPD'            | false | 1      | false
        'PDP'              | true  | -1     | false
        'transfer input'   | true  | -1     | true
    }

    def "Enforces #limit and reports the leftover order without an INVALID tour"() {
        given:
        def vrp = ordinary(depotLimit)
        vrp.addVehicle().setName('V').setCapacity([6] as float[]).setCount(units)
        vrp.addCustomer().setExternID('A').setXlong(1).setDemand(1)
        vrp.addCustomer().setExternID('B').setXlong(4).setDemand(1)

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report

        then: 'the selected order is preserved, and the omitted order is identifiable'
        report.routes.collect { it.events*.ID } == [['D', 'A', 'D']]
        report.routes*.vehicle*.name == ['V']
        report.errors.statistics[InvalidReason.UNPLANNED.toString()] == 1
        report.errors.errorDescriptions.any { it.contains('B') && it.contains('UNPLANNED') }

        where:
        limit           | units | depotLimit
        'vehicle count' | 1     | 10
        'depot limit'   | 10    | 1
    }

    def "Runs ordinary optimization without interpreting a legacy mode switch as a shipment"() {
        given:
        def vrp = ordinary()
        vrp.parameters.setWithPDP(true)
        vrp.addVehicle().setName('V').setCapacity([6] as float[])
        vrp.addCustomer().setExternID('A').setXlong(1).setDemand(1).setLoadType(LoadType.PICKUP)
        vrp.addCustomer().setExternID('B').setXlong(2).setDemand(1).setLoadType(LoadType.DELIVERY)
        vrp.addOptType(XFVRPOptTypes.RELOCATE)

        when:
        vrp.executeRoutePlanning()

        then:
        !vrp.parameters.isWithPDP()
        vrp.report.routes.size() == 1
        vrp.report.routes[0].events.findAll { it.siteType == SiteType.CUSTOMER }*.ID as Set == ['A', 'B'] as Set
        vrp.report.errors.statistics.isEmpty()
    }

    def "Dispatches splitting for #mode without retesting move mechanics"() {
        given:
        def importer = new FlexiImporter()
        importer.getDepotData().setExternID('D')
        importer.getVehicleData().setName('V').setCapacity([6] as float[])
        importer.getCustomerData().setExternID('A').setXlong(1).setDemand(1)
        if (pdp) {
            importer.getCustomerData().setExternID('P').setShipID('S').setLoadType(LoadType.PICKUP).setDemand(1)
            importer.getCustomerData().setExternID('Z').setShipID('S').setLoadType(LoadType.DELIVERY).setDemand(-1)
        }
        if (transfers) {
            importer.getHubData().setExternID('H').setHubType(HubType.TRANSSHIPMENT).setStorageCapacity([6] as float[])
        }
        def parameters = new XFVRPParameter()
        parameters.setRouteSplitting(true)
        def calls = Collections.synchronizedList([])
        def optimizer = new XFVRPOptBase() {
            @Override
            protected Solution execute(Solution solution) {
                calls.add(solution)
                return solution
            }
        }
        optimizer.isSplittable = true
        optimizer.supportsPDP = true
        optimizer.supportsTransshipments = true
        def status = new StatusManager()
        def metric = new EucledianMetric()
        def input = new PreCheckService().readAndCheck(importer, parameters, metric, [optimizer], status)

        when: 'an internal probe is needed to observe splitter dispatch, not move correctness'
        def results = new FleetOptimizationSelector().select(input, parameters).execute(input, metric, parameters, [optimizer], status)

        then:
        if (transfers) {
            assert calls.size() == 1
        } else {
            assert calls.size() > 1
        }
        results[0].isValid()

        where:
        mode                     | pdp   | transfers
        'classical VRP'          | false | false
        'classical PDP'          | true  | false
        'VRP with hub'           | false | true
        'PDP with hub'           | true  | true
    }

    def "Rejects #reason before reading metrics, even alongside a correctly paired shipment"() {
        given:
        def vrp = ordinary()
        vrp.addVehicle().setName('V').setCapacity([6, 6] as float[])
        ['Good', 'Bad'].each { id ->
            vrp.addCustomer().setExternID('+' + id).setShipID(id).setLoadType(LoadType.PICKUP).setDemand([1, 2] as float[])
        }
        vrp.addCustomer().setExternID('-Good').setShipID('Good').setLoadType(LoadType.DELIVERY).setDemand([-1, -2] as float[])
        if (delivery != null) {
            vrp.addCustomer().setExternID('-Bad').setShipID('Bad').setLoadType(LoadType.DELIVERY).setDemand(delivery as float[])
        }
        def metric = Mock(xf.xfvrp.base.metric.Metric)
        vrp.setMetric(metric)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains(reason)
        error.message.contains('Bad')
        vrp.report == null
        0 * metric._

        where:
        delivery | reason
        null     | 'Incomplete shipment'
        [-1, -1] | 'Invalid quantities'
    }

    private static XFVRP ordinary(int maxNbrRoutes = Integer.MAX_VALUE) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('D').setMaxNbrRoutes(maxNbrRoutes)
        return vrp
    }
}
