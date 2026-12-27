package xf.xfvrp.base.preset

import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.base.metric.Metric
import xf.xfvrp.opt.XFVRPOptTypes

class PDPPresetSpec extends Specification {

    def "Completes a partial PDP preset with direct shipments without changing the preset order"() {
        given:
        def vrp = presetVrp('{(+1,-2),(+4,-4)}', ['1', '2', '3', '4'])

        when:
        vrp.executeRoutePlanning()
        def routes = vrp.report.routes

        then:
        routes.collect { it.events*.ID } == [
                ['D', '+2', '+1', '-2', '-1', 'D'], ['D', '+4', '-4', 'D'], ['D', '+3', '-3', 'D']
        ]
        routes.collectMany { it.events }.every { it.transferId == null }
    }

    def "Rejects an infeasible or invalid direct PDP preset: #reason"() {
        given:
        def vrp = presetVrp(preset, ['1', '2'], capacity)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains(reason)
        vrp.report == null

        where:
        preset                | capacity | reason
        '{(+1,-2)}'           | 1        | 'completed direct routes violate'
        '{(-1,+1)}'           | 3        | 'Delivery precedes pickup'
        '{(+1,INVALID,-1)}'   | 3        | "Unknown node 'INVALID'"
        '{(+1,-1),(+1,+2,-2)}' | 3       | "Duplicate customer '+1'"
    }

    def "Completes a headed PDP preset before assigning the leftover shipment to the remaining fleet"() {
        given:
        def vrp = presetVrp('{[D|V](+1),[|W](+2,-2,D2)}', ['1', '2', '3'], 3, 1)
        vrp.addVehicle().setName('W').setCapacity([3] as float[]).setCount(2)
        vrp.addDepot().setExternID('D2').setXlong(8)

        when:
        vrp.executeRoutePlanning()
        def routes = vrp.report.routes

        then:
        routes*.vehicle*.name == ['V', 'W', 'W']
        routes.collect { it.events*.ID } == [['D', '+1', '-1', 'D'], ['D2', '+2', '-2', 'D2'], ['D', '+3', '-3', 'D']]
    }

    def "Rejects structural PDP preset errors before querying the metric: #reason"() {
        given:
        def vrp = presetVrp(preset, ['1'])
        def metric = Mock(Metric)
        vrp.setMetric(metric)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains(reason)
        0 * metric._

        where:
        preset             | reason
        '{(+1,UNKNOWN,-1)}' | "Unknown node 'UNKNOWN'"
        '{(-1,+1)}'         | 'Delivery precedes pickup'
        '{(+1),(-1)}'       | 'No transshipment hub'
    }

    def "Measures the PDP peak load without preloading the depot: #order"() {
        given:
        def vrp = presetVrp('{(' + order.join(',') + ')}', ['1', '2'], capacity, 1, 7)

        when:
        vrp.executeRoutePlanning()
        def routes = vrp.report.routes

        then:
        routes.size() == 1
        routes[0].events*.ID == ['D'] + order + ['D']
        routes[0].events.first().amounts[0] == 0
        routes[0].summary.overloads.toList() == [0]
        routes[0].summary.pickups.toList() == [14]
        routes[0].summary.deliveries.toList() == [14]

        where:
        order                  | capacity
        ['+1', '-1', '+2', '-2'] | 7
        ['+1', '+2', '-1', '-2'] | 14
    }

    def "Rejects the PDP preset when both pickups overlap and capacity is below the peak"() {
        given:
        def vrp = presetVrp('{(+1,+2,-1,-2)}', ['1', '2'], capacity, 1, 7)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains('completed direct routes violate')
        vrp.report == null

        where:
        capacity << [10, 13]
    }

    private static XFVRP presetVrp(String preset, List<String> shipments, int capacity = 3, int count = 10, int demand = 1) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('D')
        vrp.addVehicle().setName('V').setCapacity([capacity] as float[]).setCount(count)
        vrp.parameters.setWithPDP(true)
        vrp.parameters.setPredefinedSolutionString(preset)
        vrp.addOptType(XFVRPOptTypes.NONE)
        shipments.each { id ->
            vrp.addCustomer().setExternID('+' + id).setXlong(1).setShipID(id)
                    .setLoadType(LoadType.PICKUP).setServiceTime(5).setDemand(demand)
            vrp.addCustomer().setExternID('-' + id).setXlong(9).setShipID(id)
                    .setLoadType(LoadType.DELIVERY).setServiceTime(2).setDemand(-demand)
        }
        return vrp
    }
}
