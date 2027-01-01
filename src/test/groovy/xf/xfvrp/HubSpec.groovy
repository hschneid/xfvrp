package xf.xfvrp

import spock.lang.Specification
import xf.xfvrp.base.*
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.base.metric.Metric
import xf.xfvrp.opt.Solution
import xf.xfvrp.opt.XFVRPOptTypes
import xf.xfvrp.opt.fleetmix.InTurnMixedFleetHeuristic
import xf.xfvrp.report.Event
import xf.xfvrp.report.StringWriter

import static xf.xfvrp.base.compartment.CompartmentType.*

class HubSpec extends Specification {

    def "Reports the imported profile of a transshipment hub without changing the direct PDP route"() {
        given:
        def vrp = createVrp([5, 7])
        vrp.parameters.setWithPDP(true)
        vrp.parameters.setPredefinedSolutionString(preset)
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
        preset        | delay | expectedDelay
        null          | null  | 0
        '{(P,T,Z)}'   | 3.5f  | 3.5f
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

    def "Selects #hub for a forced transfer when #rule"() {
        given:
        def vrp = presetVrp(preset, ['1'], [capacityAtHA: capacityAtHA])

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report
        def (unload, load) = report.routes.collectMany { it.events }.findAll { it.transferId != null }

        then:
        report.routes.collect { it.events*.ID } == [['D', '+1', hub, 'D'], ['D', hub, '-1', 'D']]
        unload.hubType == HubType.TRANSSHIPMENT
        load.hubType == HubType.TRANSSHIPMENT
        unload.loadType == LoadType.DELIVERY
        load.loadType == LoadType.PICKUP
        unload.shipID == '1'
        load.shipID == '1'
        load.transferId == unload.transferId
        unload.service == 2
        load.service == 5
        load.serviceStart == unload.departure + 2

        where:
        rule                          | preset                       | capacityAtHA | hub
        'the hub is shared'           | '{(+1,HB,HA),(HA,-1)}'       | 2            | 'HA'
        'two hubs are shared'         | '{(+1,HA,HB),(HB,HA,-1)}'    | 2            | 'HA'
        'the first shared hub is full' | '{(+1,HA,HB),(HA,HB,-1)}'   | 0            | 'HB'
        'only HB is already in place'  | '{(HA,+1,HB),(HA,HB,-1)}'   | 2            | 'HB'
        'the shared hub is misplaced'  | '{(HA,+1),(HA,-1)}'         | 2            | 'HA'
        'the delivery hub is too late' | '{(+1,HA),(-1,HA)}'         | 2            | 'HA'
        'the routes name different hubs' | '{(+1,HA),(HB,-1)}'       | 2            | 'HA'
        'only pickup names a hub'     | '{(+1,HA),(-1)}'             | 2            | 'HA'
        'only delivery names a hub'   | '{(+1),(HA,-1)}'             | 2            | 'HA'
        'neither route names a hub'   | '{(+1),(-1)}'                | 2            | 'HB'
    }

    def "Selects a jointly feasible hub combination for multiple preset transfers"() {
        given:
        def vrp = presetVrp('{(+2,+1,HA,HB),(HA,HB,-1,-2)}', ['1', '2'], [capacityAtHA: capacityAtHA])

        when:
        vrp.executeRoutePlanning()
        def operations = vrp.report.routes.collect { route ->
            route.events.findAll { it.transferId != null }.collect { it.ID + it.shipID }
        }

        then:
        operations == expected

        where:
        capacityAtHA | expected
        2            | [['HA2', 'HA1'], ['HA1', 'HA2']]
        1            | [['HA2', 'HB1'], ['HA2', 'HB1']]
    }

    def "Rejects cyclic preset operations but allows reciprocal transfers at one hub"() {
        given:
        def blocked = presetVrp('{(HA,+1,HA,-2),(HA,+2,HA,-1)}', ['1', '2'])
        def ordered = presetVrp('{(+1,HA,-2),(+2,HA,-1)}', ['1', '2'])

        when:
        blocked.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains('Cyclic transfer dependencies')
        blocked.report == null

        when:
        ordered.executeRoutePlanning()

        then:
        ordered.report.routes.collect { route -> route.events.collect { stopId(it) } } ==
                [['D', '+1', '-HA1', '+HA2', '-2', 'D'], ['D', '+2', '-HA2', '+HA1', '-1', 'D']]
    }

    def "Keeps both transfer routes with the in-turn fleet heuristic"() {
        given:
        def vrp = presetVrp('{(+1,HA),(HA,-1)}', ['1'], [vehicleCount: 2, optimizer: null])
        vrp.mixedFleetHeuristic = new InTurnMixedFleetHeuristic()

        when:
        vrp.executeRoutePlanning()
        def routes = vrp.report.routes
        def transfers = routes.collectMany { it.events }.findAll { it.transferId != null }

        then:
        routes.collect { it.events*.ID } == [['D', '+1', 'HA', 'D'], ['D', 'HA', '-1', 'D']]
        transfers*.loadType == [LoadType.DELIVERY, LoadType.PICKUP]
        transfers[0].transferId == transfers[1].transferId
    }

    def "Finds a better transfer without a preset after rejecting the cheaper hub (#fleet)"() {
        given:
        def vrp = shipmentMoveInput()
        vrp.addOptType(XFVRPOptTypes.PDP_SHIPMENT_MOVE)
        vrp.parameters.setRouteSplitting(true)
        if (fleet == 'in-turn fallback') {
            def heuristic = new InTurnMixedFleetHeuristic()
            heuristic.fallbackVehicleName = 'V'
            vrp.mixedFleetHeuristic = heuristic
        }
        def direct = shipmentMoveInput()
        direct.addOptType(XFVRPOptTypes.PDP_SHIPMENT_MOVE)
        direct.parameters.setMaxRunningTimeInSec(0)
        direct.executeRoutePlanning()

        when:
        vrp.executeRoutePlanning()
        def routes = vrp.report.routes
        def operations = routes.collectMany { it.events }.findAll { it.transferId != null }

        then:
        direct.report.routes.collect { it.events*.ID } == [['D', '+1', '-1', 'D']]
        direct.report.routes*.summary*.distance.sum() == 32
        routes.collect { it.events*.ID } as Set == [['D', '+1', 'Good', 'D'], ['D', 'Good', '-1', 'D']] as Set
        routes*.summary*.distance.sum() == 14
        operations.size() == 2
        operations*.transferId.unique().size() == 1
        operations*.loadType as Set == [LoadType.PICKUP, LoadType.DELIVERY] as Set
        def unload = operations.find { it.loadType == LoadType.DELIVERY }
        def load = operations.find { it.loadType == LoadType.PICKUP }
        load.serviceStart >= unload.departure + 2

        where:
        fleet << ['default', 'in-turn fallback']
    }

    def "Keeps classical planning when #reason"() {
        given:
        def vrp = shipmentMoveInput(withHubs)
        vrp.addOptType(optimizer)

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes.collect { it.events*.ID } == [['D', '+1', '-1', 'D']]

        where:
        reason                      | withHubs | optimizer
        'there is no transfer hub'  | false    | XFVRPOptTypes.PDP_SHIPMENT_MOVE
        'no optimizer was selected' | true     | null
        'NONE was selected'         | true     | XFVRPOptTypes.NONE
    }

    def "Allows a classical optimizer after a shipment pass that cannot create transfers"() {
        given:
        def vrp = shipmentMoveInput(withHubs)
        vrp.parameters.setMaxRunningTimeInSec(seconds)
        vrp.addOptType(XFVRPOptTypes.PDP_SHIPMENT_MOVE)
        vrp.addOptType(XFVRPOptTypes.PDP_RELOCATE2)

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes.collect { it.events*.ID } == [['D', '+1', '-1', 'D']]

        where:
        withHubs | seconds
        false    | Long.MAX_VALUE
        true     | 0L
    }

    private static Metric unreadableMetric() {
        return new EucledianMetric() {
            @Override
            float[] getDistanceAndTime(Node from, Node to, Vehicle vehicle) {
                throw new AssertionError('Metric must not be read for unsupported optimizer input')
            }
        }
    }

    private static XFVRP shipmentMoveInput(boolean withHubs = true) {
        def vrp = new XFVRP()
        vrp.parameters.setWithPDP(true)
        vrp.addDepot().setExternID('D')
        vrp.addVehicle().setName('V').setCapacity([3] as float[]).setCount(2)
        vrp.addCustomer().setExternID('+1').setShipID('1').setLoadType(LoadType.PICKUP).setDemand(1)
        vrp.addCustomer().setExternID('-1').setShipID('1').setLoadType(LoadType.DELIVERY).setDemand(-1)
        if (withHubs) {
            vrp.addHub().setExternID('Full').setHubType(HubType.TRANSSHIPMENT).setStorageCapacity([0] as float[])
                    .setTransferDelay(1)
            vrp.addHub().setExternID('Good').setHubType(HubType.TRANSSHIPMENT).setStorageCapacity([3] as float[])
                    .setTransferDelay(2)
        }
        vrp.setMetric(new EucledianMetric() {
            @Override
            float[] getDistanceAndTime(Node from, Node to, Vehicle vehicle) {
                if (from.externID == to.externID) {
                    return [0, 0] as float[]
                }
                if (from.externID == '+1' && to.externID == '-1') {
                    return [30, 1] as float[]
                }
                if (from.externID == 'Good' || to.externID == 'Good') {
                    return [3, 1] as float[]
                }
                return [1, 1] as float[]
            }
        })
        return vrp
    }

    def "Rejects an infeasible or unsupported transfer preset: #reason"() {
        given:
        def vrp = presetVrp(preset, ['1', '2'], options)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains(reason)
        vrp.report == null

        where:
        preset                | options                              | reason
        '{(+1,HA,HB),(HA,-1)}' | [capacityAtHA: 0]                    | 'Storage capacity exceeded at hub HA'
        '{(+1,HA),(HA,-1)}'    | [maxWaiting: 9, pickupClose: 6, deliveryOpen: 30] | 'Shipment 1 cannot be transported directly'
        '{(+1,HA),(HA,-1)}'    | [vehicleCount: 1]                    | 'Not enough vehicles'
        '{(+1,HA),(HA,-1)}'    | [optimizer: XFVRPOptTypes.RELOCATE]  | 'XFVRPOptTypes.NONE'
        '{(+1,HA),(HA,-1)}'    | [secondDepot: true]                  | 'one depot and one vehicle type'
        '{(+1,HA),(HA,-1)}'    | [secondVehicle: true]                | 'one depot and one vehicle type'
    }

    private static XFVRP presetVrp(String preset, List<String> shipments, Map options = [:]) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('D')
        vrp.addVehicle().setName('V').setCapacity([3] as float[])
                .setCount(options.getOrDefault('vehicleCount', 10))
                .setMaxWaitingTime(options.getOrDefault('maxWaiting', 100))
        if (options.secondDepot) {
            vrp.addDepot().setExternID('D2')
        }
        if (options.secondVehicle) {
            vrp.addVehicle().setName('W').setCapacity([3] as float[])
        }
        vrp.parameters.setWithPDP(true)
        vrp.parameters.setPredefinedSolutionString(preset)
        vrp.addOptType(options.getOrDefault('optimizer', XFVRPOptTypes.NONE))
        vrp.addHub().setExternID('HA').setXlong(11).setHubType(HubType.TRANSSHIPMENT)
                .setStorageCapacity([options.getOrDefault('capacityAtHA', 2)] as float[]).setTransferDelay(2)
        vrp.addHub().setExternID('HB').setXlong(4).setHubType(HubType.TRANSSHIPMENT)
                .setStorageCapacity([2] as float[]).setTransferDelay(2)
        shipments.each { id ->
            vrp.addCustomer().setExternID('+' + id).setXlong(1).setShipID(id)
                    .setLoadType(LoadType.PICKUP).setServiceTime(5).setDemand(1)
                    .setTimeWindow([0, options.getOrDefault('pickupClose', 100)] as float[])
            vrp.addCustomer().setExternID('-' + id).setXlong(9).setShipID(id)
                    .setLoadType(LoadType.DELIVERY).setServiceTime(2).setDemand(-1)
                    .setTimeWindow([options.getOrDefault('deliveryOpen', 0), 100] as float[])
        }
        return vrp
    }

    def "Reports a customerless mainline and both transfers of the same shipment"() {
        given:
        def vrp = presetVrp('{(+1,HA:UNLOAD:1),(HA:LOAD:1,HB:UNLOAD:1),(HB:LOAD:1,-1)}', ['1'], [vehicleCount: 3])

        when:
        vrp.executeRoutePlanning()
        def routes = vrp.report.routes
        def (unloadA, loadA, unloadB, loadB) = routes.collectMany { it.events }.findAll { it.transferId != null }

        then:
        routes.collect { it.events.collect { event -> stopId(event) } } ==
                [['D', '+1', '-HA1', 'D'], ['D', '+HA1', '-HB1', 'D'], ['D', '+HB1', '-1', 'D']]
        unloadA.transferId == loadA.transferId
        unloadB.transferId == loadB.transferId
        unloadA.transferId != unloadB.transferId
        loadA.serviceStart == unloadA.departure + 2
        loadB.serviceStart == unloadB.departure + 2
    }

    def "Evaluates a fixed mainline with three depots and three different vehicle types"() {
        given:
        def vrp = fleetMainline(2)

        when:
        vrp.executeRoutePlanning()
        def routes = vrp.report.routes
        def (unloadA, loadA, unloadB, loadB) = routes.collectMany { it.events }.findAll { it.transferId != null }

        then:
        routes*.vehicle*.name == ['VOR', 'LKW', 'NACH']
        routes.collect { it.events.collect { event -> stopId(event) } } == [
                ['D1', '+1', '-HA1', 'D1'], ['D2', '+HA1', '-HB1', 'D2'], ['D3', '+HB1', '-1', 'D3']
        ]
        routes*.summary*.cost == [16, 36, 48]
        unloadA.transferId == loadA.transferId
        unloadB.transferId == loadB.transferId
        loadA.serviceStart == 12
        unloadB.travelTime == 8
        loadB.serviceStart == 30
        routes[2].events[2].arrival == 41
    }

    def "Rejects the entire fleet preset when the assigned mainline truck is too small"() {
        given:
        def vrp = fleetMainline(1)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains('Route 2 violates its route constraints')
        vrp.report == null
    }

    def "Chooses a suitable unreserved vehicle for an unassigned mainline"() {
        given:
        def vrp = fleetMainline(1)
        vrp.parameters.setPredefinedSolutionString(vrp.parameters.predefinedSolutionString.replace('[D2|LKW]', '[D2|]'))
        vrp.addVehicle().setName('GROSS').setCapacity([2] as float[]).setCount(1).setVehicleMetricId(2)

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes*.vehicle*.name == ['VOR', 'GROSS', 'NACH']
    }

    private static XFVRP fleetMainline(int truckCapacity) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric() {
            @Override
            float[] getDistanceAndTime(Node from, Node to, Vehicle vehicle) {
                def distance = getDistance(from, to, vehicle)
                return [distance, distance * vehicle.vehicleMetricId] as float[]
            }
        })
        vrp.parameters.setWithPDP(true)
        vrp.parameters.setPredefinedSolutionString('''{
            [D1|VOR](+1,HA:UNLOAD:1),
            [D2|LKW](HA:LOAD:1,HB:UNLOAD:1),
            [|NACH](HB:LOAD:1,-1,D3)
        }''')
        vrp.addOptType(XFVRPOptTypes.NONE)
        vrp.addDepot().setExternID('D1')
        vrp.addDepot().setExternID('D2').setXlong(4)
        vrp.addDepot().setExternID('D3').setXlong(10)
        vrp.addHub().setExternID('HA').setXlong(3).setHubType(HubType.TRANSSHIPMENT)
                .setStorageCapacity([2] as float[]).setTransferDelay(2)
        vrp.addHub().setExternID('HB').setXlong(7).setHubType(HubType.TRANSSHIPMENT)
                .setStorageCapacity([2] as float[]).setTransferDelay(3)
        vrp.addVehicle().setName('VOR').setCapacity([2] as float[]).setCount(1)
                .setVehicleMetricId(1).setFixCost(10).setVarCost(1)
        vrp.addVehicle().setName('LKW').setCapacity([truckCapacity] as float[]).setCount(1)
                .setVehicleMetricId(2).setFixCost(20).setVarCost(2)
        vrp.addVehicle().setName('NACH').setCapacity([2] as float[]).setCount(1)
                .setVehicleMetricId(3).setFixCost(30).setVarCost(3)
        vrp.addCustomer().setExternID('+1').setXlong(1).setShipID('1')
                .setLoadType(LoadType.PICKUP).setServiceTime(5).setDemand(2).setPresetBlockVehicleList(['VOR'] as Set)
        vrp.addCustomer().setExternID('-1').setXlong(9).setShipID('1')
                .setLoadType(LoadType.DELIVERY).setServiceTime(2).setDemand(-2).setPresetBlockVehicleList(['NACH'] as Set)
        return vrp
    }

    def "Pairs fixed and inferred transfers even when a shipment ID matches a hub and shipment key"() {
        given:
        def vrp = presetVrp('{(+1,HA:UNLOAD:1),(HA:LOAD:1,HB:UNLOAD:1),(HB:LOAD:1,-1),(+HA:1,HA),(HA,-HA:1)}',
                ['1', 'HA:1'])

        when:
        vrp.executeRoutePlanning()
        def transfers = vrp.report.routes.collectMany { it.events }.findAll { it.transferId != null }

        then:
        transfers.countBy { it.transferId }.values().sort() == [2, 2, 2]
        transfers.groupBy { it.shipID }.collectEntries { ship, events -> [(ship): events*.transferId.unique().size()] } ==
                ['1': 2, 'HA:1': 1]
    }

    def "Rejects an invalid explicit transfer preset: #reason"() {
        given:
        def vrp = presetVrp(preset, ['1'], [vehicleCount: count])

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains(reason)
        vrp.report == null

        where:
        preset                                                          | count | reason
        '{(+1),(HA:LOAD:1,HB:UNLOAD:1),(HB:LOAD:1,-1)}'                   | 3     | 'Unmatched transfer'
        '{(+1,HA:UNLOAD:1),(HB:LOAD:1,-1)}'                              | 3     | 'Unmatched transfer'
        '{(+1,HA:UNLOAD:1),(HA,HB),(HB:LOAD:1,-1)}'                       | 3     | 'shipment endpoint or explicit transfer operation'
        '{(+1,HA:UNLOAD:1),(HA:LOAD:1,HB:UNLOAD:1)}'                      | 3     | 'both endpoints of shipment 1 on different preset routes'
        '{(+1,D:UNLOAD:1),(HA:LOAD:1,-1)}'                               | 3     | "Unknown transshipment hub 'D'"
        '{(+1,HA:UNLOAD:X),(HA:LOAD:1,-1)}'                              | 3     | "Unknown shipment 'X'"
        '{(+1,HA:UNLOAD:1),(HA:LOAD:1,HB:UNLOAD:1),(HB:LOAD:1,-1)}'        | 2     | 'Not enough vehicles'
    }

    def "Rejects an incomplete explicit handoff before querying the metric"() {
        given:
        def metric = Mock(Metric)
        def vrp = presetVrp('{(+1,HA:UNLOAD:1),(HB:LOAD:1,-1)}', ['1'])
        vrp.setMetric(metric)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains('Unmatched transfer')
        0 * metric._
    }

    def "Six routes serve direct deliveries and transfers in both directions with exact report times"() {
        given:
        def vrp = mixedTransferVrp()

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report
        def transfers = report.routes.collectMany { it.events }.findAll { it.transferId != null }

        then:
        def nachlaufWest = [
                stopTimes('D',    0,  0,  0,  0),
                stopTimes('+HA3', 5,  5, 31, 36),
                stopTimes('+HA5', 0, 36, 74, 79),
                stopTimes('-3',   1, 80, 80, 82),
                stopTimes('-5',   1, 83, 83, 85),
                stopTimes('D',    3, 88, 88, 88)
        ]
        def hauptlaufNachWesten = [
                stopTimes('D',     0,  0,  0,  0),
                stopTimes('+HB5', 11, 11, 59, 64),
                stopTimes('-HA5',  6, 70, 70, 72),
                stopTimes('D',     5, 77, 77, 77)
        ]
        def gemischteOsttour = [
                stopTimes('D',     0,  0,  0,  0),
                stopTimes('+5',   10, 10, 10, 15),
                stopTimes('+HB4',  1, 16, 49, 54),
                stopTimes('-HB5',  0, 54, 54, 56),
                stopTimes('-4',    1, 57, 57, 59),
                stopTimes('D',    12, 71, 71, 71)
        ]
        def hauptlaufNachOsten = [
                stopTimes('D',     0,  0,  0,  0),
                stopTimes('+HA4',  5,  5, 33, 38),
                stopTimes('-HB4',  6, 44, 44, 46),
                stopTimes('D',    11, 57, 57, 57)
        ]
        def vorlaufWestMitDirektzustellung = [
                stopTimes('D',    0,  0,  0,  0),
                stopTimes('+2',   1,  1,  1,  6),
                stopTimes('+3',   1,  7,  7, 12),
                stopTimes('+4',   1, 13, 18, 23),
                stopTimes('-2',   1, 24, 24, 26),
                stopTimes('-HA3', 1, 27, 27, 29),
                stopTimes('-HA4', 0, 29, 29, 31),
                stopTimes('D',    5, 36, 36, 36)
        ]
        def direkttour = [
                stopTimes('D',  0,  0,  0,  0),
                stopTimes('+1', 1,  1,  1,  6),
                stopTimes('-1', 1,  7,  7,  9),
                stopTimes('D',  2, 11, 11, 11)
        ]
        report.routes.collect { it.events.collect { event -> reportTimes(event) } } ==
                [nachlaufWest, hauptlaufNachWesten, gemischteOsttour, hauptlaufNachOsten,
                 vorlaufWestMitDirektzustellung, direkttour]
        report.routes*.summary*.nbrOfStops == [3, 2, 3, 2, 5, 2]
        report.summary.overloads.toList() == [0, 0]
        transfers.countBy { it.transferId }.values().sort() == [2, 2, 2, 2, 2]
        transfers.every { it.hubType == HubType.TRANSSHIPMENT }
        [0, 1].collect { i -> report.routes.sum { it.summary.pickups[i] } } == [5, 2.5]
        [0, 1].collect { i -> report.routes.sum { it.summary.deliveries[i] } } == [5, 2.5]
    }

    def "Rejects the mixed transfer plan when #constraint"() {
        given:
        def vrp = mixedTransferVrp(options)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains(reason)
        vrp.report == null

        where:
        constraint                        | options                           | reason
        'storage overlaps at HA'           | [haDelay: 3]                      | 'Storage capacity exceeded at hub HA, compartment 2, time 31.0.'
        'one shipment cannot fit at HB'    | [hbCapacity: [2, 0.25]]            | 'Storage capacity exceeded at hub HB, compartment 2, time 46.0.'
        'shipment 4 misses its delivery'   | [delivery4Close: 56]              | 'No service window fits the operation at -4.'
        'there is no full window at HB'    | [hbWindows: [[0, 52]]]            | 'No service window fits the operation at HB.'
        'the return route waits too long'  | [maxWaiting: 47]                  | 'Waiting time limit exceeded at HB.'
        'the vehicle is slightly overloaded' | [vehicleCapacity: [2.9999f, 1.5]] | 'Route 5 violates its route constraints.'
    }

    def "Waits for the next opening if the remaining time in the current window is too short"() {
        given:
        def vrp = mixedTransferVrp([hbWindows: [[0, 52], [55, 200]]])

        when:
        vrp.executeRoutePlanning()
        def loading = vrp.report.routes.collectMany { it.events }.find { stopId(it) == '+HB4' }

        then:
        loading.serviceStart == 55
    }

    def "Rejects a replenish hub marker in a transfer preset"() {
        given:
        def vrp = presetVrp('{(R,+1,HA),(HA,-1)}', ['1'])
        vrp.addHub().setExternID('R').setHubType(HubType.REPLENISH)

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains('Only transshipment hubs can be used as PDP preset markers: R')
        vrp.report == null
    }

    def "Transfer presence follows route edits, copies and compaction"() {
        given:
        def vrp = transferVrp(['1': [1, 3]], [HA: [position: 2, capacity: [2, 2], delay: 3]])
        vrp.executeRoutePlanning()
        def model = vrp.report.model
        def (depot, hub, pickup, delivery) = model.nodes.toList()
        def sol = new Solution(model)
        sol.addRoute([depot, pickup, hub.createTransferOperation('1', delivery), depot] as Node[])
        sol.addRoute([depot, hub.createTransferOperation('1', pickup), delivery, depot] as Node[])
        def copy = sol.copy()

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

    private static XFVRP mixedTransferVrp(Map options = [:]) {
        def shipmentPositions = ['1': [1, 2], '2': [1, 4], '3': [2, 4], '4': [3, 12], '5': [10, 3]]
        def hubs = [
                HA: [position: 5, capacity: [2, 0.5], delay: options.getOrDefault('haDelay', 2)],
                HB: [position: 11, capacity: options.getOrDefault('hbCapacity', [2, 0.5]), delay: 3,
                     windows: options.getOrDefault('hbWindows', [[0, 200]])]
        ]
        def vrp = transferVrp(shipmentPositions, hubs, [
                windows: ['+4': [18, 200], '-4': [0, options.getOrDefault('delivery4Close', 200)]],
                vehicleCapacity: options.getOrDefault('vehicleCapacity', [3, 1.5]),
                maxWaiting: options.getOrDefault('maxWaiting', 100)
        ])
        vrp.parameters.setPredefinedSolutionString('''{
            (HA,HA:LOAD:5,-3,-5),
            (HB:LOAD:5,HA:UNLOAD:5),
            (+5,HB:LOAD:4,HB:UNLOAD:5,-4),
            (HA:LOAD:4,HB:UNLOAD:4),
            (+2,+3,+4,-2,HA,HA:UNLOAD:4),
            (+1,-1)
        }''')
        return vrp
    }

    private static Map stopTimes(String id, int drive, int arrival, int start, int departure) {
        return [stop: id, drive: drive, arrival: arrival, start: start, departure: departure,
                waiting: start - arrival, service: departure - start, duration: drive + departure - arrival, delay: 0]
    }

    private static Map reportTimes(Event event) {
        return [stop: stopId(event), drive: event.travelTime, arrival: event.arrival, start: event.serviceStart,
                departure: event.departure, waiting: event.waiting, service: event.service, duration: event.duration,
                delay: event.delay]
    }

    private static String stopId(Event event) {
        if (event.transferId == null) {
            return event.ID
        }
        if (event.loadType == LoadType.PICKUP) {
            return '+' + event.ID + event.shipID
        }
        return '-' + event.ID + event.shipID
    }

    /** Creates a PDP fixture with integer travel times and different load and unload durations. */
    private static XFVRP transferVrp(Map shipmentPositions, Map hubs, Map options = [:]) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.parameters.setWithPDP(true)
        vrp.addDepot().setExternID('D')
        hubs.each { id, settings ->
            def hub = vrp.addHub().setExternID(id).setXlong(settings.position).setHubType(HubType.TRANSSHIPMENT)
                    .setStorageCapacity(settings.capacity as float[]).setTransferDelay(settings.delay)
            settings.getOrDefault('windows', [[0, 200]]).each { open, close -> hub.setTimeWindow(open, close) }
        }
        def windows = options.getOrDefault('windows', [:])
        shipmentPositions.each { id, positions ->
            def pickup = '+' + id
            def delivery = '-' + id
            vrp.addCustomer().setExternID(pickup).setXlong(positions[0]).setShipID(id)
                    .setLoadType(LoadType.PICKUP).setServiceTime(5).setDemand([1, 0.5] as float[])
                    .setTimeWindow(windows.getOrDefault(pickup, [0, 200]) as float[])
            vrp.addCustomer().setExternID(delivery).setXlong(positions[1]).setShipID(id)
                    .setLoadType(LoadType.DELIVERY).setServiceTime(2).setDemand([-1, -0.5] as float[])
                    .setTimeWindow(windows.getOrDefault(delivery, [0, 200]) as float[])
        }
        vrp.addVehicle().setCapacity(options.getOrDefault('vehicleCapacity', [2, 2]) as float[])
                .setMaxWaitingTime(options.getOrDefault('maxWaiting', 100))
        return vrp
    }

    private static XFVRP createVrp(List<Integer> capacity) {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('D')
        vrp.addVehicle().setName('V').setCapacity(capacity as float[]).setFixCost(10)
        return vrp
    }
}
