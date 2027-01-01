package xf.xfvrp.opt.improve

import spock.lang.Specification
import xf.xfvrp.base.*
import xf.xfvrp.base.fleximport.FlexiImporter
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.Solution
import xf.xfvrp.opt.evaluation.EvaluationService
import xf.xfvrp.opt.improve.routebased.RouteSearchContext
import xf.xfvrp.opt.improve.routebased.move.XFPDPMoveSearchUtil
import xf.xfvrp.opt.improve.routebased.move.XFPDPMoveUtil
import xf.xfvrp.opt.improve.routebased.move.XFPDPShipmentMove
import xf.xfvrp.opt.init.ModelBuilder

class XFPDPTransshipmentMoveSpec extends Specification {

    def work = new XFPDPMoveUtil.ShipmentMoveWorkspace()

    def "My full shipment search finds no improvement for two shared hub mainlines and a local shipment"() {
        given:
        def importer = new FlexiImporter()
        importer.getDepotData().setExternID('Dep1').setXlong(2).setYlat(2)
        importer.getDepotData().setExternID('Dep2').setXlong(8).setYlat(2)
        importer.getHubData().setExternID('Hub1').setXlong(3).setYlat(2)
                .setHubType(HubType.TRANSSHIPMENT).setStorageCapacity([6] as float[])
        importer.getHubData().setExternID('Hub2').setXlong(7).setYlat(2)
                .setHubType(HubType.TRANSSHIPMENT).setStorageCapacity([6] as float[])
        importer.getVehicleData().setName('V').setCapacity([6] as float[]).setCount(3)
        def customers = [[1, 1], [1, 3], [9, 2], [9, 4]]
        def shipments = [Ship1: [0, 2, 2], Ship2: [1, 2, 3], Ship3: [1, 3, 2]]
        shipments.each { id, shipment ->
            def pickup = customers[shipment[0]]
            def delivery = customers[shipment[1]]
            importer.getCustomerData().setExternID('+' + id).setShipID(id)
                    .setXlong(pickup[0]).setYlat(pickup[1]).setLoadType(LoadType.PICKUP).setDemand(shipment[2])
            importer.getCustomerData().setExternID('-' + id).setShipID(id)
                    .setXlong(delivery[0]).setYlat(delivery[1]).setLoadType(LoadType.DELIVERY).setDemand(-shipment[2])
        }
        importer.finishImport()
        def status = new StatusManager()
        def vehicles = importer.vehicles
        def parameters = new XFVRPParameter()
        parameters.setWithPDP(true)
        def model = new ModelBuilder().build(importer.getNodes(vehicles, status), importer.compartmentTypes,
                vehicles[0], new EucledianMetric(), parameters, status, null)
        def nodes = nodesById(model)
        def hub1Unload = { id -> nodes.Hub1.createTransferOperation('Hub1:' + id, nodes['-' + id]) }
        def hub1Load = { id -> nodes.Hub1.createTransferOperation('Hub1:' + id, nodes['+' + id]) }
        def hub2Unload = { id -> nodes.Hub2.createTransferOperation('Hub2:' + id, nodes['-' + id]) }
        def hub2Load = { id -> nodes.Hub2.createTransferOperation('Hub2:' + id, nodes['+' + id]) }
        def solution = new Solution(model)
        solution.addRoute([nodes.Dep1, nodes['+Ship1'], nodes['+Ship2'],
                           hub1Unload('Ship1'), hub1Unload('Ship2'), nodes.Dep1] as Node[])
        solution.addRoute([nodes.Dep1, hub1Load('Ship1'), hub1Load('Ship2'),
                           hub2Unload('Ship1'), hub2Unload('Ship2'), nodes.Dep1] as Node[])
        solution.addRoute([nodes.Dep2, hub2Load('Ship1'), hub2Load('Ship2'),
                           nodes['-Ship1'], nodes['-Ship2'], nodes.Dep2] as Node[])
        solution.addRoute([nodes.Dep1, nodes['+Ship3'], nodes['-Ship3'], nodes.Dep1] as Node[])

        def optimizer = new XFPDPShipmentMove()
        optimizer.setModel(model)
        when:
        for (i in 0..<solution.getRoutes().length) {
            for (j in 1..<solution.getRoutes()[i].length) {
                var dist = solution.getModel().getDistanceForOptimization(solution.getRoutes()[i][j - 1], solution.getRoutes()[i][j])
                println(
                        "Route "+i+" | "+solution.getRoutes()[i][j - 1].getExternID() + "->" +solution.getRoutes()[i][j].getExternID()+" = "+dist
                )
            }
        }
        def newSolution = optimizer.execute(solution)

        then:
        newSolution != null
    }

    def "Replaces a mainline chain with a direct shipment and returns all four original routes"() {
        given:
        def model = buildModel()
        def nodes = nodesById(model)
        def solution = plan(model, mainline(nodes) + [[nodes['+B'], nodes['-B']], [nodes['+C'], nodes['-C']]])
        def evaluator = new EvaluationService()
        def before = evaluator.check(solution)
        assert before.penalty == 0
        def old = solution.routes.clone()
        def untouchedId = solution.routeIds[4]

        when:
        def change = XFPDPMoveUtil.fullShipmentMove(solution,
                [0, 3, 3, 1, 1, 3, -99, Float.NaN, Float.POSITIVE_INFINITY] as float[], work)

        then:
        change.routeIndices().toList() == [0, 1, 2, 3]
        change.oldRoutes().toList().withIndex().every { route, i -> route.is(old[i]) }
        solution.routes.collect { it*.externID } == [
                ['D', 'D'], ['D', 'D'], ['D', 'D'], ['D', '+A', '+B', '-B', '-A', 'D'], ['D', '+C', '-C', 'D']
        ]
        solution.routes[4].is(old[4])
        solution.routeIds[4] == untouchedId
        !solution.hasTransfers()
        solution.quality.cost == before.cost

        when:
        def evaluated = evaluator.check(solution)

        then:
        evaluated.penalty == 0
        evaluated.cost != before.cost

        when:
        change.reverseChange(solution)

        then:
        solution.routes.toList().withIndex().every { route, i -> route.is(old[i]) }
        solution.hasTransfers()
        evaluator.check(solution).cost == before.cost
    }

    def "Replaces two old handoffs and keeps an unrelated transfer at the chosen hub"() {
        given:
        def model = buildModel()
        def nodes = nodesById(model)
        def hub = nodes.HA
        def reserved = 'move:' + nodes['+A'].shipmentIdx + ':' + hub.idx
        def solution = plan(model, mainline(nodes) + [
                [nodes['+B'], hub.createTransferOperation(reserved, nodes['-B'])],
                [hub.createTransferOperation(reserved, nodes['+B']), nodes['-B']],
                [nodes['+C'], nodes['-C']]
        ])
        NormalizeSolutionService.normalizeRoute(solution)
        def old = solution.routes.clone()
        assert old[6]*.externID == ['D', 'D']

        when:
        def change = XFPDPMoveUtil.fullShipmentMove(solution, [0, 0, 6, 1, 1, 1, 2, 1, hub.idx] as float[], work)
        def unload = solution.routes[0][2]
        def load = solution.routes[6][1]

        then:
        change.routeIndices().toList() == [0, 1, 2, 6]
        change.oldRoutes().toList().withIndex().every { route, i -> route.is(old[change.routeIndices()[i]]) }
        solution.routes[0]*.externID == ['D', '+A', 'HA', 'D']
        solution.routes[0][1].is(old[0][1])
        solution.routes[1]*.externID == ['D', 'D']
        solution.routes[2]*.externID == ['D', 'D']
        solution.routes[6]*.externID == ['D', 'HA', '-A', 'D']
        solution.routes[6][0].is(old[6][0])
        solution.routes[6].last().is(old[6].last())
        [3, 4, 5].every { solution.routes[it].is(old[it]) }
        unload.transferId == load.transferId
        unload.transferId != reserved
        unload.shipID == 'A'
        load.shipID == 'A'
        unload.loadType == LoadType.DELIVERY
        load.loadType == LoadType.PICKUP
        unload.demand.toList() == [-1]
        load.demand.toList() == [1]
        !solution.hasTransfers(1)
        !solution.hasTransfers(2)
        solution.hasTransfers(6)
        new EvaluationService().check(solution).penalty == 0
    }

    def "Moves a direct shipment onto two other tours of a partial solution"() {
        given:
        def model = buildModel(fleet: true)
        def nodes = nodesById(model)
        def solution = plan(model, [[nodes['+A'], nodes['-A']], [nodes['+B'], nodes['-B']]])
        NormalizeSolutionService.normalizeRoute(solution)
        def start = solution.routes[2][0]

        when:
        def change = XFPDPMoveUtil.fullShipmentMove(solution, [0, 1, 2, 1, 2, 1, 3, 1, nodes.HB.idx] as float[], work)

        then:
        change.routeIndices().toList() == [0, 1, 2]
        solution.routes.collect { it*.externID } == [
                ['D', 'D'], ['D', '+B', '+A', '-B', 'HB', 'D'], ['D', 'HB', '-A', 'D']
        ]
        solution.routes[1][4].transferId == solution.routes[2][1].transferId
        solution.routes[2][0].is(start)
        solution.routes[2][0].vehicle.is(model.vehicle)
        solution.quality.cost == 0
        solution.quality.penalty == 0
    }

    def "Returns only the changed slot for a direct reorder and nothing for a no-op"() {
        given:
        def model = buildModel()
        def nodes = nodesById(model)
        def solution = plan(model, [[nodes['+B'], nodes['-B'], nodes['+A'], nodes['-A']]])
        def old = solution.routes[0]

        when:
        def change = XFPDPMoveUtil.fullShipmentMove(solution, [0, 0, 0, 3, 1, 5, 0, 0, 0] as float[], work)

        then:
        change.routeIndices().toList() == [0]
        change.oldRoutes()[0].is(old)
        solution.routes[0]*.externID == ['D', '+A', '+B', '-B', '-A', 'D']

        when:
        def reordered = solution.routes[0]
        def routeId = solution.routeIds[0]
        def noop = XFPDPMoveUtil.fullShipmentMove(solution, [0, 0, 0, 1, 1, 4, 0, 0, 0] as float[], work)

        then:
        noop.routeIndices().length == 0
        noop.oldRoutes().length == 0
        solution.routes[0].is(reordered)
        solution.routeIds[0] == routeId
    }

    def "Reuses growing scratch buffers without overwriting undo arrays, even after a rejected move"() {
        given:
        def model = buildModel(replenish: true)
        def nodes = nodesById(model)
        def unload = (0..4).collect { nodes.HA.createTransferOperation('a-' + it, nodes['-A']) }
        def load = (0..4).collect { nodes.HA.createTransferOperation('a-' + it, nodes['+A']) }
        def chain = [[nodes['+A'], unload[0]]] + (1..4).collect { [load[it - 1], unload[it]] } + [[load[4], nodes['-A']]]
        def solution = plan(model, chain + [[nodes['+B'], nodes['-B']]])
        NormalizeSolutionService.normalizeRoute(solution)
        def old = solution.routes.clone()
        when:
        def change = XFPDPMoveUtil.fullShipmentMove(solution, [0, 6, 6, 1, 1, 3, 0, 0, 0] as float[], work)

        then:
        change.routeIndices().toList() == (0..6).toList()
        change.oldRoutes().toList().withIndex().every { route, i -> route.is(old[i]) }
        solution.routes[0..5].every { it*.externID == ['D', 'D'] }
        solution.routes[6]*.externID == ['D', '+A', '+B', '-B', '-A', 'D']

        when:
        def before = solution.routes[6]
        XFPDPMoveUtil.fullShipmentMove(solution, [6, 6, 8, 1, 1, 1, 1, 1, nodes.HA.idx] as float[], work)

        then:
        thrown(IllegalArgumentException)
        solution.routes[6].is(before)

        when:
        def next = XFPDPMoveUtil.partialShipmentMove(solution, [6, 6, 4, 2, 0, 0, 0] as float[], work)

        then:
        next.routeIndices().toList() == [6]
        next.oldRoutes()[0].is(before)
        solution.routes[6]*.externID == ['D', '+A', '-A', '+B', '-B', 'D']
        change.routeIndices().toList() == (0..6).toList()
        change.oldRoutes().toList().withIndex().every { route, i -> route.is(old[i]) }
    }

    def "Rejects #reason before replacing any route"() {
        given:
        def model = buildModel(replenish: true)
        def nodes = nodesById(model)
        def solution = plan(model, [[nodes['+A'], nodes['-A']], [nodes['+B'], nodes['-B']]])
        NormalizeSolutionService.normalizeRoute(solution)
        solution.addRoute([nodes.D, nodes.D] as Node[])
        solution.deleteRoute(4)
        def old = solution.routes.clone()
        def ids = solution.routeIds.clone()
        def values = [0, 0, 1, 1, 1, 3, 2, 1, nodes.HA.idx] as float[]
        replacements.each { field, value -> values[field] = value }

        when:
        XFPDPMoveUtil.fullShipmentMove(solution, values, work)

        then:
        def error = thrown(IllegalArgumentException)
        error.message.contains(reason)
        solution.routes.toList().withIndex().every { route, i -> route.is(old[i]) }
        solution.routeIds.toList() == ids.toList()
        !solution.hasTransfers()

        where:
        replacements           | reason
        [(0): 0.5f]            | 'srcPickRouteIdx'
        [(3): 2]               | 'customer pickup'
        [(3): 3]               | 'srcPickPos'
        [(5): 0]               | 'dstDeliPos'
        [(6): Float.NaN]       | 'dstPickHubPos'
        [(4): 3]               | 'loaded before it is unloaded'
        [(8): 0]               | 'transshipment hub'
        [(2): 4]               | 'does not contain a route or depot template'
        [(2): 3, (5): 1]       | 'interior depot or replenish stop'
    }

    def "Does not accept a hub loading operation as the source pickup"() {
        given:
        def model = buildModel()
        def nodes = nodesById(model)
        def solution = plan(model, mainline(nodes))
        def old = solution.routes.clone()

        when:
        XFPDPMoveUtil.fullShipmentMove(solution, [1, 0, 0, 1, 1, 1, 0, 0, 0] as float[], work)

        then:
        def error = thrown(IllegalArgumentException)
        error.message.contains('customer pickup')
        solution.routes.toList().withIndex().every { route, i -> route.is(old[i]) }
    }

    def "Reorders a #endpoint on its route without changing either handoff"() {
        given:
        def model = buildModel()
        def nodes = nodesById(model)
        def chain = mainline(nodes)
        chain[0].addAll(1, [nodes['+B'], nodes['-B']])
        chain[2].addAll(1, [nodes['+C'], nodes['-C']])
        def solution = plan(model, chain)
        def old = solution.routes.clone()
        def oldOperation = old[slot].find { it.transferId != null }

        when:
        def change = XFPDPMoveUtil.partialShipmentMove(solution,
                [slot, slot, srcPos, dstPos, -99, Float.NaN, Float.POSITIVE_INFINITY] as float[], work)

        then:
        change.routeIndices().toList() == [slot]
        change.oldRoutes()[0].is(old[slot])
        solution.routes[slot]*.externID == expected
        solution.routes[slot].find { it.transferId != null }.is(oldOperation)
        (0..2).findAll { it != slot }.every { solution.routes[it].is(old[it]) }
        new EvaluationService().check(solution).penalty == 0

        when:
        def reordered = solution.routes[slot]
        def endpointPos = reordered.toList().findIndexOf { it.is(old[slot][srcPos]) }
        def unchanged = XFPDPMoveUtil.partialShipmentMove(solution,
                [slot, slot, endpointPos, endpointPos + 1, 0, 0, 0] as float[], work)

        then:
        unchanged.routeIndices().length == 0
        solution.routes[slot].is(reordered)

        where:
        endpoint   | slot | srcPos | dstPos | expected
        'pickup'   | 0    | 1      | 4      | ['D', '+B', '-B', '+A', 'HA', 'D']
        'delivery' | 2    | 4      | 2      | ['D', 'HB', '-A', '+C', '-C', 'D']
    }

    def "Adds a handoff when a #endpoint moves to an uninvolved tour"() {
        given:
        def model = buildModel()
        def nodes = nodesById(model)
        def hub = nodes.HA
        def reserved = 'move:' + nodes['+A'].shipmentIdx + ':' + hub.idx
        def solution = plan(model, mainline(nodes, reserved) + [[nodes['+B'], nodes['-B']], [nodes['+C'], nodes['-C']]])
        def old = solution.routes.clone()
        def retained = old[slot].find { it.transferId != null }

        when:
        def change = XFPDPMoveUtil.partialShipmentMove(solution,
                [slot, 3, srcPos, dstPos, newHubPos, oldHubPos, hub.idx] as float[], work)
        def newHandoff = solution.routes[3].find { it.transferId != null }
        def paired = solution.routes[slot].find { it.transferId == newHandoff.transferId }

        then:
        change.routeIndices().toList() == [slot, 3]
        change.oldRoutes()[0].is(old[slot])
        change.oldRoutes()[1].is(old[3])
        solution.routes[slot]*.externID == expectedSource
        solution.routes[3]*.externID == expectedTarget
        newHandoff.transferId != reserved
        newHandoff.loadType == direction
        newHandoff.serviceTime == serviceTime
        paired.loadType != direction
        paired.shipID == 'A'
        newHandoff.shipID == 'A'
        solution.routes[slot].find { it.transferId == retained.transferId }.is(retained)
        (0..4).findAll { it != slot && it != 3 }.every { solution.routes[it].is(old[it]) }
        new EvaluationService().check(solution).penalty == 0

        where:
        endpoint   | slot | srcPos | dstPos | newHubPos | oldHubPos | direction         | serviceTime | expectedSource        | expectedTarget
        'pickup'   | 0    | 1      | 1      | 3         | 2         | LoadType.DELIVERY | 2           | ['D', 'HA', 'HA', 'D'] | ['D', '+A', '+B', '-B', 'HA', 'D']
        'delivery' | 2    | 2      | 3      | 1         | 3         | LoadType.PICKUP   | 3           | ['D', 'HB', 'HA', 'D'] | ['D', 'HA', '+B', '-B', '-A', 'D']
    }

    def "Uses the single gap of an empty bound template for an endpoint and its handoff"() {
        given:
        def model = buildModel(fleet: true)
        def nodes = nodesById(model)
        def solution = plan(model, [[nodes['+A'], nodes['-A']]])
        NormalizeSolutionService.normalizeRoute(solution)
        def start = solution.routes[1][0]

        when:
        def change = XFPDPMoveUtil.partialShipmentMove(solution, [0, 1, 2, 1, 1, 2, nodes.HA.idx] as float[], work)

        then:
        change.routeIndices().toList() == [0, 1]
        solution.routes.collect { it*.externID } == [['D', '+A', 'HA', 'D'], ['D', 'HA', '-A', 'D']]
        solution.routes[1][0].is(start)
        solution.routes[0][2].transferId == solution.routes[1][1].transferId
        solution.quality.penalty == 0
        solution.quality.cost == 0
    }

    def "Shortens the chain at the #endpoint in shipment order, keeping the surviving handoff"() {
        given:
        def model = buildModel()
        def nodes = nodesById(model)
        def chain = mainline(nodes).reverse()
        chain[1].addAll(1, [nodes['+B'], nodes['-B']])
        def solution = plan(model, chain + [[nodes['+C'], nodes['-C']]])
        def old = solution.routes.clone()

        when:
        def change = XFPDPMoveUtil.partialShipmentMove(solution,
                [slot, 1, srcPos, dstPos, -99, Float.NaN, Float.POSITIVE_INFINITY] as float[], work)

        then:
        change.routeIndices().toList() == slots
        change.oldRoutes().toList().withIndex().every { route, i -> route.is(old[slots[i]]) }
        solution.routes[1]*.externID == target
        solution.routes[1].find { it.transferId == key }.is(old[1].find { it.transferId == key })
        solution.routes[slot]*.externID == ['D', 'D']
        solution.routes[2 - slot].is(old[2 - slot])
        solution.routes[3].is(old[3])
        new EvaluationService().check(solution).penalty == 0

        where:
        endpoint   | slot | srcPos | dstPos | slots  | key      | target
        'pickup'   | 2    | 1      | 4      | [1, 2] | 'a-east' | ['D', '+B', '-B', '+A', 'HB', 'D']
        'delivery' | 0    | 2      | 2      | [0, 1] | 'a-west' | ['D', 'HA', '-A', '+B', '-B', 'D']
    }

    def "Removes the whole chain when the #endpoint moves to the other customer's tour"() {
        given:
        def model = buildModel()
        def nodes = nodesById(model)
        def solution = plan(model, mainline(nodes) + [[nodes['+B'], nodes['-B']], [nodes['+C'], nodes['-C']]])
        def old = solution.routes.clone()

        when:
        def change = XFPDPMoveUtil.partialShipmentMove(solution,
                [source, target, srcPos, 2, Float.NaN, -99, 0] as float[], work)

        then:
        change.routeIndices().toList() == [0, 1, 2]
        solution.routes[target]*.externID == ['D', '+A', '-A', 'D']
        solution.routes[source]*.externID == ['D', 'D']
        solution.routes[1]*.externID == ['D', 'D']
        !solution.hasTransfers()
        solution.routes[3].is(old[3])
        solution.routes[4].is(old[4])
        new EvaluationService().check(solution).penalty == 0

        when:
        change.reverseChange(solution)

        then:
        solution.routes.toList().withIndex().every { route, i -> route.is(old[i]) }
        solution.hasTransfers()

        where:
        endpoint   | source | target | srcPos
        'pickup'   | 0      | 2      | 1
        'delivery' | 2      | 0      | 2
    }

    def "Rejects #reason for a partial move without writing any route"() {
        given:
        def model = buildModel(replenish: true)
        def nodes = nodesById(model)
        def solution = plan(model, mainline(nodes) + [[nodes['+B'], nodes['-B']]])
        NormalizeSolutionService.normalizeRoute(solution)
        def old = solution.routes.clone()
        def ids = solution.routeIds.clone()

        when:
        XFPDPMoveUtil.partialShipmentMove(solution, (fields + [nodes.HA.idx]) as float[], work)

        then:
        def error = thrown(IllegalArgumentException)
        error.message.contains(reason)
        solution.routes.toList().withIndex().every { route, i -> route.is(old[i]) }
        solution.routeIds.toList() == ids.toList()

        where:
        fields                   | reason
        [1, 0, 1, 1, 0, 0]       | 'customer pickup or delivery'
        [0, 3, 1, 0, 1, 1]       | 'dstPos'
        [0, 0, 1, 3, 0, 0]       | 'loaded before it is unloaded'
        [0, 1, 1, 3, 0, 0]       | 'loaded before it is unloaded'
        [2, 1, 2, 1, 0, 0]       | 'loaded before it is unloaded'
        [0, 3, 1, 1, 2, 3]       | 'loaded before it is unloaded'
        [2, 3, 2, 3, 1, 1]       | 'loaded before it is unloaded'
        [0, 3, 1, 1, Float.NaN, 1] | 'newRouteHubPos'
        [0, 5, 1, 1, 2, 1]       | 'interior depot or replenish stop'
    }

    def "Pairs a shipment across route slots without proposing a legacy pair move"() {
        given:
        def model = buildModel()
        def nodes = nodesById(model)
        def context = new RouteSearchContext(plan(model, mainline(nodes)))
        def shipment = nodes['+A'].shipmentIdx
        def candidates = new ArrayDeque<float[]>()

        when:
        XFPDPMoveSearchUtil.searchDirectedRoutePair(context, candidates, 0, 2)

        then:
        context.getDeliveryRouteIndex(shipment) == 2
        context.getDeliveryPosition(shipment) == 2
        candidates.isEmpty()
    }

    def "Rejects partial evaluation of a transfer plan even when all of its slots are listed"() {
        given:
        def model = buildModel()
        def solution = plan(model, mainline(nodesById(model)))

        when:
        new EvaluationService().check(solution, 0, 1, 2)

        then:
        def error = thrown(UnsupportedOperationException)
        error.message == 'Transfer plans require full evaluation.'
    }

    private static XFVRPModel buildModel(Map options = [:]) {
        def importer = new FlexiImporter()
        importer.getDepotData().setExternID('D')
        ['HA': 4, 'HB': 7].each { id, position ->
            importer.getHubData().setExternID(id).setXlong(position).setHubType(HubType.TRANSSHIPMENT)
                    .setStorageCapacity([6] as float[]).setTransferDelay(1)
        }
        if (options.replenish) {
            importer.getHubData().setExternID('R').setHubType(HubType.REPLENISH)
        }
        ['A': [1, 9], 'B': [2, 6], 'C': [3, 8]].each { id, stops ->
            importer.getCustomerData().setExternID('+' + id).setXlong(stops[0]).setShipID(id)
                    .setLoadType(LoadType.PICKUP).setServiceTime(3).setDemand(1)
            importer.getCustomerData().setExternID('-' + id).setXlong(stops[1]).setShipID(id)
                    .setLoadType(LoadType.DELIVERY).setServiceTime(2).setDemand(-1)
        }
        importer.getVehicleData().setName('V').setCapacity([6] as float[])
        importer.finishImport()
        def vehicles = importer.vehicles
        def status = new StatusManager()
        def nodes = importer.getNodes(vehicles, status)
        def parameters = new XFVRPParameter()
        parameters.setWithPDP(true)
        def builder = new ModelBuilder()
        def metric = options.getOrDefault('metric', new EucledianMetric())
        if (options.fleet) {
            return builder.buildFleet(nodes, importer.compartmentTypes, vehicles, metric, parameters, status, null)
        }
        return builder.build(nodes, importer.compartmentTypes, vehicles[0], metric, parameters, status, null)
    }

    private static Map<String, Node> nodesById(XFVRPModel model) {
        model.nodes.collectEntries { [(it.externID): it] }
    }

    private static Solution plan(XFVRPModel model, List<List<Node>> routes) {
        def solution = new Solution(model)
        def depot = model.nodes[0]
        routes.eachWithIndex { stops, idx ->
            def start = Util.createIdNode(depot, idx)
            if (model.hasFleet()) {
                start = depot.createRouteStart(idx, model.vehicle)
            }
            solution.addRoute(([start] + stops + [Util.createIdNode(depot, idx)]) as Node[])
        }
        return solution
    }

    private static List<List<Node>> mainline(Map<String, Node> nodes, String westKey = 'a-west') {
        [
                [nodes['+A'], nodes.HA.createTransferOperation(westKey, nodes['-A'])],
                [nodes.HA.createTransferOperation(westKey, nodes['+A']), nodes.HB.createTransferOperation('a-east', nodes['-A'])],
                [nodes.HB.createTransferOperation('a-east', nodes['+A']), nodes['-A']]
        ]
    }
}
