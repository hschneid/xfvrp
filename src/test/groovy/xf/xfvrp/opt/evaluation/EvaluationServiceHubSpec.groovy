package xf.xfvrp.opt.evaluation

import spock.lang.Specification
import util.instances.TestNode
import util.instances.TestVehicle
import util.instances.TestXFVRPModel
import xf.xfvrp.base.HubType
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.Node
import xf.xfvrp.base.SiteType
import xf.xfvrp.opt.Solution
import xf.xfvrp.report.StringWriter
import xf.xfvrp.report.build.ReportBuilder

class EvaluationServiceHubSpec extends Specification {

    def "Only replenish hubs let a vehicle reset its load"() {
        given:
        def depot = new TestNode(externID: 'D', siteType: SiteType.DEPOT).getNode()
        def first = new TestNode(externID: 'C1', xlong: 1, loadType: LoadType.PICKUP, demand: [2]).getNode()
        def hub = new TestNode(externID: 'H', xlong: 2, siteType: SiteType.HUB, hubType: type,
                loadType: loadType, demand: [0]).getNode()
        def last = new TestNode(externID: 'C2', xlong: 3, loadType: LoadType.PICKUP, demand: [2]).getNode()
        def model = TestXFVRPModel.get([depot, first, hub, last], new TestVehicle(capacity: [2]).getVehicle())
        def sol = new Solution(model)
        sol.addRoute([depot, first, hub, last, depot] as Node[])

        when:
        def quality = new EvaluationService().check(sol)
        def report = new ReportBuilder().getReport(sol)
        def route = report.routes[0]
        def event = route.events.find { it.ID == 'H' }

        then:
        quality.penalty == overload
        route.summary.overloads[0] == overload
        event.siteType == SiteType.HUB
        event.hubType == type
        route.events.find { it.ID == 'C1' }.hubType == null
        StringWriter.write(report).readLines().find { it.startsWith('+; 3; H;') }.endsWith("; ${type.name()}")

        where:
        type                  | loadType           | overload
        HubType.REPLENISH     | LoadType.REPLENISH | 0
        HubType.TRANSSHIPMENT | LoadType.UNDEF     | 2
    }
}
