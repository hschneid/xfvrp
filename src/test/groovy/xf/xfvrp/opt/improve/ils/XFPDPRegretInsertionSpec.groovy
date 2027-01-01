package xf.xfvrp.opt.improve.ils

import spock.lang.Specification
import util.instances.TestNode
import util.instances.TestVehicle
import util.instances.TestXFVRPModel
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.Node
import xf.xfvrp.base.SiteType
import xf.xfvrp.base.XFVRPParameter
import xf.xfvrp.base.metric.MapMetric
import xf.xfvrp.opt.Solution
import xf.xfvrp.opt.evaluation.EvaluationService
import xf.xfvrp.opt.improve.ils.XFPDPRegretInsertion.Shipment

class XFPDPRegretInsertionSpec extends Specification {

    def "regret #order picks #first on the shared cheapest route (constrained Y: #constrainY)"() {
        given: 'three active routes with room for one more pair each; X and Y both prefer route A'
        def (plan, unplanned) = repairFixture(constrainY)
        def evaluation = new EvaluationService()
        def repair = new XFPDPRegretInsertion(order, evaluation)

        when:
        boolean repaired = repair.repair(plan, unplanned)

        then:
        repaired
        evaluation.check(plan).penalty == 0
        def shipmentsByRoute = plan.routes.collect { route ->
            route.findAll { it.siteType == SiteType.CUSTOMER }*.shipID.toSet()
        }
        shipmentsByRoute == [['A', first] as Set, ['B', second] as Set, ['C'] as Set]

        where:
        order | constrainY | first | second
        2     | false      | 'Y'   | 'X'    // Y has the larger gap to its second route.
        3     | false      | 'X'   | 'Y'    // X has a much worse third route.
        3     | true       | 'Y'   | 'X'    // Y must get its only feasible route before X.
    }

    private static List repairFixture(boolean constrainY) {
        Node depot = new TestNode(externID: 'D', siteType: SiteType.DEPOT, demand: [0]).node
        Map<String, Shipment> pairs = [:]
        List<Node> nodes = [depot]
        ['A', 'B', 'C', 'X', 'Y'].eachWithIndex { String id, int index ->
            int pickup = 2 * index + 1
            int delivery = pickup + 1
            def p = new TestNode(externID: "${id}P", geoId: pickup, globalIdx: pickup, shipID: id,
                    shipmentIdx: index, loadType: LoadType.PICKUP, demand: [1]).node
            def d = new TestNode(externID: "${id}D", geoId: delivery, globalIdx: delivery, shipID: id,
                    shipmentIdx: index, loadType: LoadType.DELIVERY, demand: [-1]).node
            pairs[id] = new Shipment(p, d)
            nodes.addAll([p, d])
        }
        if (constrainY) {
            pairs.Y.pickup().setPresetRoutingBlackList([pairs.B.pickup().globalIdx, pairs.C.pickup().globalIdx] as int[])
        }

        def metric = new MapMetric()
        def distances = [A: [X: 1, Y: 2], B: [X: 2, Y: 4], C: [X: 35, Y: 5]]
        for (Node a : nodes) {
            for (Node b : nodes) {
                float distance = a == b ? 0 : a.siteType == SiteType.DEPOT || b.siteType == SiteType.DEPOT ? 10 :
                        a.shipID == b.shipID ? 1 : (distances[a.shipID]?.get(b.shipID) ?: distances[b.shipID]?.get(a.shipID) ?: 30)
                metric.add(a.geoId, b.geoId, distance, distance == 0 ? 0f : 1f)
            }
        }
        def parameter = new XFVRPParameter()
        parameter.setWithPDP(true)
        def vehicle = new TestVehicle(name: 'Vehicle', capacity: [2], maxStopCount: 4).vehicle
        def plan = new Solution(TestXFVRPModel.get(nodes as Node[], metric, vehicle, parameter))
        for (Shipment pair : [pairs.A, pairs.B, pairs.C]) {
            plan.addRoute([depot, pair.pickup(), pair.delivery(), depot] as Node[])
        }
        return [plan, [pairs.X, pairs.Y]]
    }
}
