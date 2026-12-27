package xf.xfvrp.opt.improve

import spock.lang.Specification
import xf.xfvrp.base.HubType
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.Node
import xf.xfvrp.base.NormalizeSolutionService
import xf.xfvrp.base.Util
import xf.xfvrp.base.XFVRPModel
import xf.xfvrp.base.XFVRPParameter
import xf.xfvrp.base.fleximport.FlexiImporter
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.Solution
import xf.xfvrp.opt.evaluation.EvaluationService
import xf.xfvrp.opt.improve.routebased.move.XFPDPMoveUtil
import xf.xfvrp.opt.init.ModelBuilder

class XFPDPTransshipmentMoveSpec extends Specification {

    def work = new XFPDPMoveUtil.FullShipmentMoveWorkspace()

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
        Node[][] oldRoutes = XFPDPMoveUtil.fullShipmentMove(solution,
                [0, 3, 3, 1, 1, 3, -99, Float.NaN, Float.POSITIVE_INFINITY] as float[], work)

        then:
        changedSlots(oldRoutes) == [0, 1, 2, 3]
        oldRoutes.toList().withIndex().every { route, i -> route.is(old[i]) }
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
        oldRoutes.toList().withIndex().each { route, i -> solution.setRoute(work.getChangedRouteIndex(i), route) }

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
        def oldRoutes = XFPDPMoveUtil.fullShipmentMove(solution, [0, 0, 6, 1, 1, 1, 2, 1, hub.idx] as float[], work)
        def unload = solution.routes[0][2]
        def load = solution.routes[6][1]

        then:
        changedSlots(oldRoutes) == [0, 1, 2, 6]
        oldRoutes.toList().withIndex().every { route, i -> route.is(old[work.getChangedRouteIndex(i)]) }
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
        def oldRoutes = XFPDPMoveUtil.fullShipmentMove(solution, [0, 1, 2, 1, 2, 1, 3, 1, nodes.HB.idx] as float[], work)

        then:
        changedSlots(oldRoutes) == [0, 1, 2]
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
        def oldRoutes = XFPDPMoveUtil.fullShipmentMove(solution, [0, 0, 0, 3, 1, 5, 0, 0, 0] as float[], work)

        then:
        changedSlots(oldRoutes) == [0]
        oldRoutes[0].is(old)
        solution.routes[0]*.externID == ['D', '+A', '+B', '-B', '-A', 'D']

        when:
        def reordered = solution.routes[0]
        def routeId = solution.routeIds[0]
        def noop = XFPDPMoveUtil.fullShipmentMove(solution, [0, 0, 0, 1, 1, 4, 0, 0, 0] as float[], work)

        then:
        noop.length == 0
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
        def oldRoutes = XFPDPMoveUtil.fullShipmentMove(solution, [0, 6, 6, 1, 1, 3, 0, 0, 0] as float[], work)

        then:
        changedSlots(oldRoutes) == (0..6).toList()
        oldRoutes.toList().withIndex().every { route, i -> route.is(old[i]) }
        solution.routes[0..5].every { it*.externID == ['D', 'D'] }
        solution.routes[6]*.externID == ['D', '+A', '+B', '-B', '-A', 'D']

        when:
        def before = solution.routes[6]
        XFPDPMoveUtil.fullShipmentMove(solution, [6, 6, 8, 1, 1, 1, 1, 1, nodes.HA.idx] as float[], work)

        then:
        thrown(IllegalArgumentException)
        solution.routes[6].is(before)

        when:
        work.getChangedRouteIndex(0)

        then:
        thrown(IndexOutOfBoundsException)

        when:
        def next = XFPDPMoveUtil.fullShipmentMove(solution, [6, 6, 6, 1, 2, 2, 0, 0, 0] as float[], work)

        then:
        changedSlots(next) == [6]
        next[0].is(before)
        solution.routes[6]*.externID == ['D', '+A', '-A', '+B', '-B', 'D']
        oldRoutes.length == 7
        oldRoutes.toList().withIndex().every { route, i -> route.is(old[i]) }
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

    private List<Integer> changedSlots(Node[][] oldRoutes) {
        oldRoutes.toList().withIndex().collect { route, i -> work.getChangedRouteIndex(i) }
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
        def metric = new EucledianMetric()
        if (options.fleet) {
            return builder.buildFleet(nodes, importer.compartmentTypes, vehicles, metric, parameters, status)
        }
        return builder.build(nodes, importer.compartmentTypes, vehicles[0], metric, parameters, status)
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

    private static List<List<Node>> mainline(Map<String, Node> nodes) {
        [
                [nodes['+A'], nodes.HA.createTransferOperation('a-west', nodes['-A'])],
                [nodes.HA.createTransferOperation('a-west', nodes['+A']), nodes.HB.createTransferOperation('a-east', nodes['-A'])],
                [nodes.HB.createTransferOperation('a-east', nodes['+A']), nodes['-A']]
        ]
    }
}
