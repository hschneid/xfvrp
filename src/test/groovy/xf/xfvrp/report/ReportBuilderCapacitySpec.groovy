package xf.xfvrp.report

import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.metric.EucledianMetric

class ReportBuilderCapacitySpec extends Specification {

    def "Reports leg distances and total distance of a fixed route"() {
        given:
        def vrp = setupVrp([3, 3], '{(1,2,3)}', [LoadType.DELIVERY] * 3, [[1, 1]] * 3)

        when:
        vrp.executeRoutePlanning()
        def routes = vrp.report.routes

        then:
        routes.size() == 1
        routes[0].summary.overloads.toList() == [0, 0]
        routes[0].summary.nbrOfEvents == 5
        routes[0].events*.ID == ['DEP', '1', '2', '3', 'DEP']
        routes[0].events*.distance.withIndex().every { actual, i ->
            Math.abs(actual - [0, 1.414, 1, 1.414, 1][i]) < 0.001
        }
        Math.abs(routes[0].summary.distance - 4.828) < 0.001
    }

    def "Reports compartment loads and overloads for #type with capacities #capacity"() {
        given:
        def vrp = setupVrp(capacity, '{(1,2,3)}', [type] * 3, [[1, 1]] * 3)

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report
        def route = report.routes[0]

        then:
        report.routes.size() == 1
        report.summary.overloads.toList() == overload
        report.summary.getOverload(route.vehicle) == overload[0]
        route.summary.deliveries.toList() == deliveries
        route.summary.pickups.toList() == pickups
        route.events*.loadType == [LoadType.PRELOAD_AT_DEPOT, type, type, type, LoadType.UNDEF]
        route.events.collect { it.amounts.toList() } == [deliveries, [1, 1], [1, 1], [1, 1], [0, 0]]

        where:
        type              | capacity | overload | deliveries | pickups
        LoadType.DELIVERY | [3, 3]   | [0, 0]   | [3, 3]     | [0, 0]
        LoadType.DELIVERY | [1, 3]   | [2, 0]   | [3, 3]     | [0, 0]
        LoadType.DELIVERY | [3, 2]   | [0, 1]   | [3, 3]     | [0, 0]
        LoadType.PICKUP   | [3, 3]   | [0, 0]   | [0, 0]     | [3, 3]
        LoadType.PICKUP   | [1, 3]   | [2, 0]   | [0, 0]     | [3, 3]
        LoadType.PICKUP   | [3, 2]   | [0, 1]   | [0, 0]     | [3, 3]
    }

    def "Reports how the order of mixed stops affects peak load: #order"() {
        given:
        def types = [LoadType.DELIVERY, LoadType.PICKUP, LoadType.DELIVERY]
        def demands = [[1, 1], [3, 1], [2, 1]]
        def vrp = setupVrp([3, 3], '{(' + order.join(',') + ')}', types, demands)

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report
        def route = report.routes[0]

        then:
        report.routes.size() == 1
        report.summary.overloads.toList() == overload
        route.summary.deliveries.toList() == [3, 2]
        route.summary.pickups.toList() == [3, 1]
        route.events*.ID == ['DEP'] + order*.toString() + ['DEP']
        route.events*.loadType == [LoadType.PRELOAD_AT_DEPOT] + order.collect { types[it - 1] } + [LoadType.UNDEF]
        route.events.collect { it.amounts.toList() } == [[3, 2]] + order.collect { demands[it - 1] } + [[0, 0]]

        where:
        order     | overload
        [1, 3, 2] | [0, 0]
        [1, 2, 3] | [2, 0]
    }

    private static XFVRP setupVrp(List<Integer> capacity, String preset, List<LoadType> types, List<List<Integer>> demands) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('DEP').setTimeWindow(0, 99)
        vrp.addVehicle().setName('V1').setCapacity(capacity as float[]).setCount(1)
        [[1, 1], [0, 1], [1, 0]].eachWithIndex { point, i ->
            vrp.addCustomer().setExternID((i + 1).toString()).setXlong(point[0]).setYlat(point[1])
                    .setDemand(demands[i] as float[]).setLoadType(types[i])
        }
        vrp.parameters.setPredefinedSolutionString(preset)
        return vrp
    }
}
