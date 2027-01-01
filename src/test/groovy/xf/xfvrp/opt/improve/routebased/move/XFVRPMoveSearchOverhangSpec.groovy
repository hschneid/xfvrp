package xf.xfvrp.opt.improve.routebased.move

import spock.lang.Specification
import util.instances.TestNode
import xf.xfvrp.base.Node
import xf.xfvrp.base.SiteType
import xf.xfvrp.base.XFVRPModel
import xf.xfvrp.base.XFVRPParameter
import xf.xfvrp.base.compartment.CompartmentType
import xf.xfvrp.base.metric.internal.AcceleratedMetric
import xf.xfvrp.opt.Solution

class XFVRPMoveSearchOverhangSpec extends Specification {

    def "moves keep the overhang bonus and penalty when filtering candidates"() {
        given:
        Node[] nodes = (0..<3).collect { idx ->
            Node node = new TestNode(globalIdx: idx, siteType: idx < 2 ? SiteType.DEPOT : SiteType.CUSTOMER).getNode()
            node.setIdx(idx)
            return node
        } as Node[]

        // Moving the customer from depot 0 to the empty route at depot 1 changes 2 to 2 * newEdge.
        def metric = new AcceleratedMetric(3)
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                float dist = i == j ? 0f : ((i == 1 || j == 1) ? newEdge : 1f)
                metric.add(i, j, dist, dist)
            }
        }
        def solution = new Solution(new XFVRPModel(nodes, [] as CompartmentType[], metric, metric, null, new XFVRPParameter(), null))
        solution.addRoute([nodes[0], nodes[2], nodes[0]] as Node[])
        solution.addRoute([nodes[1], nodes[1]] as Node[])
        solution.getOverhangRoutes()[0] = srcOverhang
        solution.getOverhangRoutes()[1] = dstOverhang
        def moves = new ArrayDeque<float[]>()
        def borderMoves = new ArrayDeque<float[]>()

        when:
        XFVRPMoveSearchUtil.search(solution, moves, 1, false)
        XFVRPBorderMoveSearchUtil.search(solution, borderMoves, true)

        then:
        [moves, borderMoves].every { steps ->
            if (expectedGain == null) return steps.isEmpty()
            return !steps.isEmpty() && steps.every { step ->
                step.toList() == [expectedGain, 0, 1, 1, 1, 0, XFVRPMoveUtil.NO_INVERT, expectedOverhang]
            }
        }

        where:
        newEdge | srcOverhang | dstOverhang || expectedGain                                 | expectedOverhang
        4f      | false       | false       || null                                         | XFVRPMoveUtil.NO_OVERHANG
        4f      | true        | false       || (0.002f + ((6f / 10000f) as float)) as float | XFVRPMoveUtil.IS_OVERHANG
        0f      | false       | true        || null                                         | XFVRPMoveUtil.NO_OVERHANG
        0f      | true        | false       || 2f                                           | XFVRPMoveUtil.NO_OVERHANG
    }
}
