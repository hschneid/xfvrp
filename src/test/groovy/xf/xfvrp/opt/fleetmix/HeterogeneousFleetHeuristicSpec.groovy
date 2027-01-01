package xf.xfvrp.opt.fleetmix

import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.*
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType
import xf.xfvrp.base.fleximport.FlexiImporter
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.base.metric.Metric
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.XFVRPOptBase
import xf.xfvrp.opt.XFVRPOptTypes
import xf.xfvrp.opt.init.precheck.PreCheckService

/** Shared-model planning, vehicle-bound metrics, and joint-plan restrictions. */
class HeterogeneousFleetHeuristicSpec extends Specification {
    def "Selects joint planning for #reason"() {
        given:
        def importer = new FlexiImporter()
        importer.getDepotData().setExternID('D')
        (0..<types).each { importer.getVehicleData().setName('V' + it).setCapacity([6] as float[]) }
        importer.getCustomerData().setExternID('A').setDemand(1)
        if (hub) {
            importer.getHubData().setExternID('H').setHubType(HubType.TRANSSHIPMENT).setStorageCapacity([6] as float[])
        }
        def parameter = new XFVRPParameter()
        parameter.setForceHeterogeneousFleet(force)
        def input = new PreCheckService().readAndCheck(importer, parameter, new EucledianMetric(), [], new StatusManager())

        expect:
        new FleetOptimizationSelector().select(input, parameter).class == HeterogeneousFleetHeuristic

        where:
        reason                        | types | hub   | force
        'multiple types and hub'      | 2     | true  | false
        'forced single type'          | 1     | false | true
        'force over greedy selection' | 2     | false | true
    }

    def "Binds suitable available types with their own travel times and leaves infeasible shipments unplanned"() {
        given:
        def vrp = ordinary()
        vrp.parameters.setForceHeterogeneousFleet(true)
        vrp.addVehicle().setName('Small').setPriority(1).setCapacity([1] as float[]).setCount(1)
        vrp.addVehicle().setName('Big').setPriority(2).setCapacity([6] as float[]).setCount(1)
        vrp.addOptType(XFVRPOptTypes.NONE)
        shipment(vrp, 'A', 1)
        shipment(vrp, 'B', 2)
        shipment(vrp, 'Bad', 7)
        vrp.setMetric(new EucledianMetric() {
            @Override
            float[] getDistanceAndTime(Node from, Node to, Vehicle type) {
                float distance = getDistance(from, to, type)
                return [distance, distance * (type.idx + 1)] as float[]
            }
        })

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report

        then:
        report.model.hasFleet()
        report.routes*.vehicle*.name == ['Small', 'Big']
        report.routes.collect { it.events*.ID } == [['D', '+A', '-A', 'D'], ['D', '+B', '-B', 'D']]
        report.routes.collect { it.events[1].travelTime } == [1, 2]
        report.errors.statistics == [(InvalidReason.UNPLANNED.toString()): 2]
        ['+Bad', '-Bad'].every { id -> report.errors.errorDescriptions.any { it.contains(id) } }
    }

    def "Forced single-type planning builds a bound shared model rather than greedy NoFleet output"() {
        given:
        def vrp = ordinary()
        vrp.parameters.setForceHeterogeneousFleet(true)
        vrp.addVehicle().setName('V').setCapacity([6] as float[]).setCount(1)
        vrp.addCustomer().setExternID('A').setDemand(1).setXlong(1)

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.model.hasFleet()
        vrp.report.routes*.vehicle*.name == ['V']
        vrp.report.routes[0].events*.ID == ['D', 'A', 'D']
        vrp.report.errors.statistics.isEmpty()
    }

    def "Rejects an incompatible forced-fleet optimizer before any travel metric query"() {
        given:
        def vrp = ordinary()
        vrp.parameters.setForceHeterogeneousFleet(true)
        vrp.addVehicle().setName('V').setCapacity([6] as float[])
        vrp.addCustomer().setExternID('A').setDemand(1)
        vrp.addOptType(XFVRPOptTypes.RELOCATE)
        def metric = Mock(Metric)
        vrp.setMetric(metric)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains('heterogeneous fleet')
        vrp.report == null
        0 * metric._
    }

    def "Retains inferred handoff tours and matching transfer IDs without requiring preset heads"() {
        given:
        def vrp = ordinary()
        vrp.addVehicle().setName('V').setPriority(1).setCapacity([6] as float[]).setCount(1)
        vrp.addVehicle().setName('W').setPriority(2).setCapacity([6] as float[]).setCount(1)
        vrp.addHub().setExternID('H').setXlong(1).setHubType(HubType.TRANSSHIPMENT).setStorageCapacity([6] as float[])
        shipment(vrp, 'S', 2)
        vrp.parameters.setPredefinedSolutionString('{(+S,H),(H,-S)}')

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report

        then:
        report.model.hasFleet()
        report.routes*.vehicle*.name == ['V', 'W']
        report.routes.collect { it.events*.ID } == [['D', '+S', 'H', 'D'], ['D', 'H', '-S', 'D']]
        def transfers = report.routes.collectMany { it.events }.findAll { it.transferId != null }
        transfers.size() == 2
        transfers[0].transferId == transfers[1].transferId
    }

    def "Does not split and invokes each optimizer once in configured order"() {
        given:
        def importer = new FlexiImporter()
        importer.getDepotData().setExternID('D')
        importer.getVehicleData().setName('V').setCapacity([6] as float[])
        importer.getCustomerData().setExternID('A').setDemand(1)
        def parameter = new XFVRPParameter()
        parameter.setForceHeterogeneousFleet(true)
        parameter.setRouteSplitting(true)
        def calls = []
        def optimizers = ['first', 'second'].collect { name ->
            def optimizer = new XFVRPOptBase() {
                @Override
                protected Solution execute(Solution solution) {
                    calls.add(name)
                    return solution
                }
            }
            optimizer.isSplittable = true
            optimizer.supportsHeterogeneousFleet = true
            return optimizer
        }
        def status = new StatusManager()
        def metric = new EucledianMetric()
        def input = new PreCheckService().readAndCheck(importer, parameter, metric, optimizers, status)

        when: 'an internal probe observes dispatch that is not exposed in the report'
        def results = new FleetOptimizationSelector().select(input, parameter).execute(input, metric, parameter, optimizers, status)

        then:
        calls == ['first', 'second']
        results[0].isValid()
    }

    private static XFVRP ordinary() {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('D')
        return vrp
    }

    private static void shipment(XFVRP vrp, String id, int amount) {
        vrp.addCustomer().setExternID('+' + id).setShipID(id).setLoadType(LoadType.PICKUP).setDemand(amount).setXlong(1)
        vrp.addCustomer().setExternID('-' + id).setShipID(id).setLoadType(LoadType.DELIVERY).setDemand(-amount).setXlong(2)
    }
}
