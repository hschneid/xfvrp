package xf.xfvrp

import spock.lang.Specification
import xf.xfvrp.base.HubType
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.SiteType
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.opt.XFVRPOptTypes
import xf.xfvrp.report.StringWriter

import static xf.xfvrp.base.compartment.CompartmentType.DELIVERY
import static xf.xfvrp.base.compartment.CompartmentType.DELIVERY_NO_REPLENISH
import static xf.xfvrp.base.compartment.CompartmentType.MIXED
import static xf.xfvrp.base.compartment.CompartmentType.MIXED_NO_REPLENISH
import static xf.xfvrp.base.compartment.CompartmentType.PICKUP
import static xf.xfvrp.base.compartment.CompartmentType.PICKUP_NO_REPLENISH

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

    private static XFVRP createVrp(List<Integer> capacity) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('D')
        vrp.addVehicle().setName('V').setCapacity(capacity as float[]).setFixCost(10)
        return vrp
    }
}
