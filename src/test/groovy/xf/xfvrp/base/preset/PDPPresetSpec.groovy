package xf.xfvrp.base.preset

import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType
import xf.xfvrp.base.metric.EucledianMetric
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

    private static XFVRP presetVrp(String preset, List<String> shipments, int capacity = 3) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('D')
        vrp.addVehicle().setName('V').setCapacity([capacity] as float[]).setCount(10)
        vrp.parameters.setWithPDP(true)
        vrp.parameters.setPredefinedSolutionString(preset)
        vrp.addOptType(XFVRPOptTypes.NONE)
        shipments.each { id ->
            vrp.addCustomer().setExternID('+' + id).setXlong(1).setShipID(id)
                    .setLoadType(LoadType.PICKUP).setServiceTime(5).setDemand(1)
            vrp.addCustomer().setExternID('-' + id).setXlong(9).setShipID(id)
                    .setLoadType(LoadType.DELIVERY).setServiceTime(2).setDemand(-1)
        }
        return vrp
    }
}
