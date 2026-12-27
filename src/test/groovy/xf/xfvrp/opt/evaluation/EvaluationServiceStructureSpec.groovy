package xf.xfvrp.opt.evaluation

import spock.lang.Specification
import util.instances.Helper
import util.instances.TestNode
import util.instances.TestVehicle
import util.instances.TestXFVRPModel
import xf.xfvrp.base.*
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.opt.Solution

class EvaluationServiceStructureSpec extends Specification {

	def service = new EvaluationService()

	def nd = new TestNode(
			externID: "DEP",
			siteType: SiteType.DEPOT,
			demand: [0, 0],
			timeWindow: [[0,99],[2,99]]
	).getNode()

	def nr = new TestNode(
			externID: "REP",
			siteType: SiteType.HUB,
			hubType: HubType.REPLENISH,
			demand: [0, 0],
			timeWindow: [[0,99],[2,99]]
	).getNode()

	def "Feasibility - Starts not with DEPOT"() {
		def v = new TestVehicle(name: "V1", capacity: [3, 3]).getVehicle()
		def model = initScen1(v, LoadType.DELIVERY)
		def n = model.getNodes()

		def sol = Helper.setNoNorm(model, [n[2], nd, n[3], n[4], nd] as Node[])

		when:
		service.check(sol)

		then:
		thrown XFVRPException
	}

	def "Feasibility - Ends not with DEPOT"() {
		def v = new TestVehicle(name: "V1", capacity: [3, 3]).getVehicle()
		def model = initScen1(v, LoadType.DELIVERY)
		def n = model.getNodes()

		def sol = Helper.set(model, [nd, n[2], n[3], n[4]] as Node[])

		when:
		service.check(sol)

		then:
		thrown XFVRPException
	}

	def "Ignore empty routes"() {
		def v = new TestVehicle(name: "V1", capacity: [3, 3]).getVehicle()
		def model = initScen1(v, LoadType.DELIVERY)
		def n = model.getNodes()

		def sol = Helper.set(model, [nd, n[2], n[3], n[4], nd] as Node[])
		def sol2 = Helper.set(model, [nd, nd, nr, nr, n[2], n[3], n[4], nr, nd, nd] as Node[])

		when:
		def result = service.check(sol)
		def result2 = service.check(sol2)

		then:
		result != null
		result2 != null
		result.getPenalty() == 0
		result2.getPenalty() == 0
		Math.abs(result.getCost() - result2.getCost()) < 0.001
	}

	def "Eval with two depots at start"() {
		def v = new TestVehicle(name: "V1", capacity: [3, 3]).getVehicle()
		def model = initScen1(v, LoadType.DELIVERY)
		def n = model.getNodes()

		def sol = Helper.set(model, [Util.createIdNode(nd, 0), Util.createIdNode(nd, 1), n[2], n[3], n[4], Util.createIdNode(nd, 2)] as Node[])

		when:
		def result = service.check(sol)

		then:
		result != null
	}

	def "Reevaluates three selected routes and saves a repeated slot only once for undo"() {
		given:
		def vehicle = new TestVehicle(name: 'V1', capacity: [3, 3]).getVehicle()
		def model = initScen1(vehicle, LoadType.DELIVERY)
		def n = model.nodes
		def solution = new Solution(model)
		[n[2], n[3], n[4]].each { solution.addRoute([nd, it, nd] as Node[]) }
		solution.addRoute([nd, nd] as Node[])
		def baseline = service.check(solution)
		def original = solution.routes.clone()
		def costs = solution.routeQualities*.cost
		def unaffected = solution.routeQualities[0]
		solution.setRoute(1, [nd, n[4], nd] as Node[])
		solution.setRoute(2, [nd, nd] as Node[])
		solution.setRoute(3, [nd, n[3], nd] as Node[])
		def reference = solution.copy()
		def expected = service.check(reference)

		when:
		def partial = service.check(solution, 2, 3, 2, 1)

		then:
		partial.cost == expected.cost
		partial.penalty == expected.penalty
		solution.routeQualities*.cost == reference.routeQualities*.cost
		solution.routeQualities[0].is(unaffected)

		when:
		(1..3).each { solution.setRoute(it, original[it]) }
		solution.resetQualities()

		then:
		solution.routeQualities*.cost == costs
		solution.quality.cost == baseline.cost
		solution.quality.penalty == baseline.penalty
	}

	XFVRPModel initScen1(Vehicle v, LoadType loadType) {
		def n1 = new TestNode(
				globalIdx: 1,
				externID: "1",
				xlong: 1,
				ylat: 1,
				geoId: 1,
				demand: [1, 1],
				timeWindow: [[0,2],[2,6]],
				loadType: loadType)
				.getNode()
		def n2 = new TestNode(
				globalIdx: 2,
				externID: "2",
				xlong: 0,
				ylat: 1,
				geoId: 2,
				demand: [1, 1],
				timeWindow: [[0,2],[2,6]],
				loadType: loadType)
				.getNode()
		def n3 = new TestNode(
				globalIdx: 3,
				externID: "3",
				xlong: 1,
				ylat: 0,
				geoId: 3,
				demand: [1, 1],
				timeWindow: [[0,2],[2,6]],
				loadType: loadType)
				.getNode()

		nd.setIdx(0)
		nr.setIdx(1)
		n1.setIdx(2)
		n2.setIdx(3)
		n3.setIdx(4)

		def nodes = [nd, nr, n1, n2, n3] as Node[]

		return TestXFVRPModel.get(Arrays.asList(nodes), v)
	}
}
