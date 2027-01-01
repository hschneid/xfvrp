package xf.xfvrp.base.preset

import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.Node
import xf.xfvrp.base.Vehicle
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.base.metric.Metric
import xf.xfvrp.opt.Solution
import xf.xfvrp.opt.XFVRPOptTypes
import xf.xfvrp.opt.evaluation.EvaluationService

class VRPPresetSpec extends Specification {

    def "Forced joint planning reserves explicit types before filling unassigned and generated routes"() {
        given:
        def vrp = presetVrp('{[D1|](A),[D2|VAN](B)}', ['A', 'B', 'C'])

        when:
        vrp.executeRoutePlanning()
        def routes = vrp.report.routes

        then:
        routes*.vehicle*.name == ['LKW', 'VAN', 'LKW']
        routes.collect { it.events[1].ID } == ['A', 'B', 'C']
        routes[0].events*.ID == ['D1', 'A', 'D1']
        routes[1].events*.ID == ['D2', 'B', 'D2']
        vrp.report.model.nodes.every { it.vehicle == null }
    }

    def "Uses the depot given at either edge of a headed route"() {
        given:
        def vrp = presetVrp(preset, ['A'])

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes[0].events*.ID == ['D2', 'A', 'D2']
        vrp.report.routes[0].vehicle.name == 'VAN'

        where:
        preset << ['{[|VAN](A,D2)}', '{[|VAN](D2,A)}', '{[D2|VAN](D2,A,D2)}']
    }

    def "Uses the imported vehicle index for travel metrics rather than the route or metric ID"() {
        given:
        def vrp = presetVrp('{[D2|LKW](A),[D1|VAN](B)}', ['A', 'B'])
        vrp.setMetric(new EucledianMetric() {
            @Override
            float[] getDistanceAndTime(Node from, Node to, Vehicle vehicle) {
                def distance = getDistance(from, to, vehicle)
                return [distance, distance * (vehicle.idx + 1)] as float[]
            }
        })

        when:
        vrp.executeRoutePlanning()
        def routes = vrp.report.routes

        then:
        routes*.vehicle*.vehicleMetricId == [0, 0]
        routes*.vehicle*.idx == [1, 0]
        routes.collect { it.events[1].travelTime } == [14, 2]
    }

    def "Resolves quoted head IDs without treating their punctuation as syntax"() {
        given:
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('WEST|RAMPE')
        vrp.addVehicle().setName("O'Brien, ]").setCapacity([2] as float[])
        vrp.addCustomer().setExternID('A').setDemand(1)
        vrp.parameters.setPredefinedSolutionString("{[ 'WEST|RAMPE' | 'O''Brien, ]' ](A)}")

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes[0].events*.ID == ['WEST|RAMPE', 'A', 'WEST|RAMPE']
        vrp.report.routes[0].vehicle.name == "O'Brien, ]"
    }

    def "Keeps legacy VRP depot splitting for blocks without assignments"() {
        given:
        def vrp = presetVrp(preset, ['A', 'B'])

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes.collect { it.events*.ID }.contains(['D2', 'A', 'D2'])
        vrp.report.routes.collect { it.events*.ID }.contains(['D1', 'B', 'D1'])

        where:
        preset << ['{[|](D2,A,D1,B)}', '{[D2|VAN](A),(D1,B)}']
    }

    def "Rejects an invalid VRP fleet preset: #reason"() {
        given:
        def vrp = presetVrp(preset, ['A', 'B'])
        def metric = Mock(Metric)
        vrp.setMetric(metric)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains(reason)
        vrp.report == null
        0 * metric._

        where:
        preset                       | reason
        '{[D2](A,B)}'                | 'Invalid route preset syntax'
        '{[X|VAN](A,B)}'             | "Unknown depot ID 'X'"
        '{[D1|X](A,B)}'              | "Unknown vehicle ID 'X'"
        '{[D1|VAN](A,D2)}'           | 'Conflicting depots'
        '{[|VAN](D1,A,D2)}'          | 'Conflicting depots'
        '{[D1|VAN](A,D1,B)}'         | 'interior depot'
        '{[D1|VAN](A),[D2|VAN](B)}'  | "Not enough vehicles of type 'VAN'"
        '{[D1|VAN](A),[D1|LKW](B)}'  | 'Route limit exceeded at depot D1'
    }

    def "Rejects duplicate vehicle IDs even without a preset"() {
        given:
        def vrp = presetVrp(null, ['A'])
        vrp.addVehicle().setName('VAN').setCapacity([4] as float[])

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains("Duplicate vehicle ID 'VAN'")
        vrp.report == null
    }

    def "Keeps fixed types on separate starts at the same depot through copying and compaction"() {
        given:
        def vrp = presetVrp('{[D2|VAN](A),[D2|LKW](B)}', ['A', 'B'])
        vrp.executeRoutePlanning()
        def report = vrp.report
        def model = report.model
        def depot = model.nodes.find { it.externID == 'D2' }
        def original = new Solution(model)
        report.routes.eachWithIndex { route, i ->
            original.addRoute([depot.createRouteStart(i, route.vehicle), model.customerNodes[i], depot] as Node[])
        }

        when:
        def copy = original.copy()
        copy.deleteRoute(0)
        copy.compactRoutes()

        then:
        original.routes.collect { it[0].vehicle.name } == ['VAN', 'LKW']
        copy.routes[0][0].vehicle.name == 'LKW'
        copy.routes[0][0].depotId == 1
        depot.vehicle == null

        when:
        def start = copy.routes[0][0]
        copy.setRoute(0, copy.routes[0].clone())

        then:
        copy.routes[0][0].is(start)
    }

    def "Reevaluates a single independent route with its assigned vehicle in a mixed fleet"() {
        given:
        def vrp = presetVrp('{[D2|VAN](A),[D2|LKW](B)}', ['A', 'B'])
        vrp.executeRoutePlanning()
        def report = vrp.report
        def model = report.model
        def depot = model.nodes.find { it.externID == 'D2' }
        def plan = new Solution(model)
        report.routes.eachWithIndex { route, i ->
            plan.addRoute([depot.createRouteStart(i, route.vehicle), model.customerNodes[i], depot] as Node[])
        }
        def evaluator = new EvaluationService()
        def full = evaluator.check(plan)
        def unaffected = plan.routeQualities[0]

        when:
        def partial = evaluator.check(plan, 1, 1)

        then:
        partial.penalty == 0
        partial.cost == full.cost
        plan.routeQualities[0].is(unaffected)
        plan.routeQualities[1].cost == 24
    }

    def "Rejects a route head with an optimizer but permits empty heads"() {
        given:
        def vrp = presetVrp('{[D2|VAN](A)}', ['A'])
        vrp.addOptType(XFVRPOptTypes.RELOCATE)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.message.contains('XFVRPOptTypes.NONE')

        when:
        vrp.parameters.setForceHeterogeneousFleet(false)
        vrp.parameters.setPredefinedSolutionString('{[|](D2,A,D2)}')
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes.size() == 1
    }

    private static XFVRP presetVrp(String preset, List<String> customers) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.parameters.setForceHeterogeneousFleet(true)
        vrp.parameters.setPredefinedSolutionString(preset)
        vrp.addDepot().setExternID('D1').setMaxNbrRoutes(1)
        vrp.addDepot().setExternID('D2').setXlong(8)
        vrp.addVehicle().setName('VAN').setCapacity([4] as float[]).setCount(1).setPriority(1)
        vrp.addVehicle().setName('LKW').setCapacity([4] as float[]).setCount(3).setPriority(2).setVarCost(2)
        customers.eachWithIndex { id, i ->
            vrp.addCustomer().setExternID(id).setXlong(i + 1).setDemand(1)
        }
        return vrp
    }
}
