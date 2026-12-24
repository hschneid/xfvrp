package xf.xfvrp.opt.improve.ils

import spock.lang.Specification
import util.instances.TestNode
import util.instances.TestVehicle
import util.instances.TestXFVRPModel
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.Node
import xf.xfvrp.base.NormalizeSolutionService
import xf.xfvrp.base.SiteType
import xf.xfvrp.base.XFVRPParameter
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.Solution
import xf.xfvrp.opt.evaluation.EvaluationService

class XFPDPShawRemovalServiceSpec extends Specification {

    def "Shaw sampling can select the cluster around the seed shipment"() {
        given:
        def seed = seedWithRoutes([[1, 6, 2], [3, 4, 5]])
        def service = new XFPDPShawRemovalService()
        service.rand = Stub(Random) {
            nextInt(_) >> 0
            nextDouble() >> 0d
        }

        when:
        def removed = service.chooseRelatedShipments(service.findShipments(seed), seed.model)

        then:
        removed.collect { it.pickup().shipmentIdx } == [1, 2, 3, 4, 5]
    }

    def "Shaw repair can consolidate routes without losing visits or breaking precedence or capacity"() {
        given:
        def seed = seedWithRoutes([[1], [2]])
        def evaluation = new EvaluationService()
        assert evaluation.check(seed).cost > 0
        def before = seed.toPrettyString()

        when:
        def result = new XFPDPShawRemovalService().change(seed)
        def activeRoutes = result.routes.findAll { it.length > 2 }
        def uncached = new Solution(seed.model)
        activeRoutes.each { uncached.addRoute(it) }

        then:
        seed.toPrettyString() == before
        def quality = evaluation.check(result)
        quality.penalty == 0
        quality.cost == evaluation.check(uncached).cost
        activeRoutes.size() == 1
        def visits = activeRoutes.first()*.externID
        visits.first() == 'D' && visits.last() == 'D'
        visits[1..-2].sort() == ['D1', 'D2', 'P1', 'P2']
        visits.indexOf('P1') < visits.indexOf('D1')
        visits.indexOf('P2') < visits.indexOf('D2')
    }

    def "an infeasible regret repair leaves the original plan intact"() {
        given: 'a block that can only be moved as a whole, not reinserted pair by pair'
        def seed = seedWithRoutes([[1, 2]], 1)
        def evaluation = new EvaluationService()
        assert evaluation.check(seed).penalty == 0
        def before = seed.toPrettyString()

        expect:
        new XFPDPShawRemovalService().change(seed).is(seed)
        seed.toPrettyString() == before
        evaluation.check(seed).penalty == 0
    }

    def "PDP ILS selects #operator.simpleName with Shaw removal enabled: #enabled"() {
        given:
        def seed = seedWithRoutes([[1], [2]])
        if (enabled) seed.model.parameter.setPDPShawRemovalEnabled(true)
        seed.model.parameter.setNbrOfILSLoops(1)
        def status = new StatusManager()
        status.setStartTime()
        def ils = new XFPDPILS()

        when:
        def result = ils.execute(seed, seed.model, status)

        then:
        ils.randomChangeService.class == operator
        new EvaluationService().check(result).penalty == 0

        where:
        enabled | operator
        false   | XFPDPRandomChangeService
        true    | XFPDPShawRemovalService
    }

    private static Solution seedWithRoutes(List<List<Integer>> routeShipments, int block = 0) {
        Node depot = new TestNode(externID: 'D', siteType: SiteType.DEPOT, demand: [0]).node
        def pairs = routeShipments.flatten().collectEntries { int id ->
            float x = id == 6 ? 100f : id
            def pickup = new TestNode(externID: "P${id}", globalIdx: 2 * id - 1, shipID: id.toString(),
                    shipmentIdx: id, presetBlockIdx: block, loadType: LoadType.PICKUP, xlong: x, demand: [1]).node
            def delivery = new TestNode(externID: "D${id}", globalIdx: 2 * id, shipID: id.toString(),
                    shipmentIdx: id, presetBlockIdx: block, loadType: LoadType.DELIVERY, xlong: x + 0.1f, demand: [-1]).node
            [(id): [pickup, delivery]]
        }
        def parameter = new XFVRPParameter()
        parameter.setWithPDP(true)
        def vehicle = new TestVehicle(name: 'Vehicle', capacity: [1]).vehicle
        def model = TestXFVRPModel.get([depot] + pairs.values().flatten(), vehicle, parameter)
        def seed = new Solution(model)
        for (def route : routeShipments) {
            seed.addRoute(([depot] + route.collectMany { pairs[it] } + [depot]) as Node[])
        }
        return NormalizeSolutionService.normalizeRoute(seed)
    }
}
