package xf.xfvrp.opt.evaluation

import spock.lang.Specification
import util.instances.Helper
import util.instances.TestNode
import util.instances.TestVehicle
import util.instances.TestXFVRPModel
import xf.xfvrp.base.*
import xf.xfvrp.report.build.ReportBuilder

class EvaluationServiceCapacitySpec extends Specification {

	def service = new EvaluationService()

	def nd = new TestNode(
	externID: "DEP",
	siteType: SiteType.DEPOT,
	demand: [0, 0],
	timeWindow: [[0,99],[2,99]]
	).getNode()

	def "Delivery - 2 capacity, all clear"() {
		def v = new TestVehicle(name: "V1", capacity: [3, 3]).getVehicle()
		def model = initScen1(v, LoadType.DELIVERY)
		def n = model.getNodes()

		
		def sol = Helper.set(model, [nd, n[1], n[2], n[3], nd] as Node[])

		when:
		def result = service.check(sol)

		then:
		result != null
		result.getPenalty() == 0
		Math.abs(result.getCost() - 4.828) < 0.01
	}

	def "Delivery - 2 capacity, first fail"() {
		def v = new TestVehicle(name: "V1", capacity: [1, 3]).getVehicle()
		def model = initScen1(v, LoadType.DELIVERY)
		def n = model.getNodes()

		
		def sol = Helper.set(model, [nd, n[1], n[2], n[3], nd] as Node[])

		when:
		def result = service.check(sol)

		then:
		result != null
		result.getPenalty() > 0
		Math.abs(result.getCost() - 4.828) < 0.01
	}

	def "Delivery - 2 capacity, second fail"() {
		def v = new TestVehicle(name: "V1", capacity: [3, 2]).getVehicle()
		def model = initScen1(v, LoadType.DELIVERY)
		def n = model.getNodes()

		
		def sol = Helper.set(model, [nd, n[1], n[2], n[3], nd] as Node[])

		when:
		def result = service.check(sol)

		then:
		result != null
		result.getPenalty() > 0
		Math.abs(result.getCost() - 4.828) < 0.01
	}

	def "Pickup - 2 capacity, all clear"() {
		def v = new TestVehicle(name: "V1", capacity: [3, 3]).getVehicle()
		def model = initScen1(v, LoadType.PICKUP)
		def n = model.getNodes()

		
		def sol = Helper.set(model, [nd, n[1], n[2], n[3], nd] as Node[])

		when:
		def result = service.check(sol)

		then:
		result != null
		result.getPenalty() == 0
		Math.abs(result.getCost() - 4.828) < 0.01
	}

	def "Pickup - 2 capacity, first fail"() {
		def v = new TestVehicle(name: "V1", capacity: [1, 3]).getVehicle()
		def model = initScen1(v, LoadType.PICKUP)
		def n = model.getNodes()

		
		def sol = Helper.set(model, [nd, n[1], n[2], n[3], nd] as Node[])

		when:
		def result = service.check(sol)

		then:
		result != null
		result.getPenalty() > 0
		Math.abs(result.getCost() - 4.828) < 0.01
	}

	def "Pickup - 2 capacity, second fail"() {
		def v = new TestVehicle(name: "V1", capacity: [3, 2]).getVehicle()
		def model = initScen1(v, LoadType.PICKUP)
		def n = model.getNodes()

		
		def sol = Helper.set(model, [nd, n[1], n[2], n[3], nd] as Node[])

		when:
		def result = service.check(sol)

		then:
		result != null
		result.getPenalty() > 0
		Math.abs(result.getCost() - 4.828) < 0.01
	}

	def "Pickup/Delivery - all clear"() {
		def v = new TestVehicle(name: "V1", capacity: [3, 3]).getVehicle()
		def model = initScen2(v)
		def n = model.getNodes()

		
		def sol = Helper.set(model, [nd, n[1], n[3], n[2], nd] as Node[])

		when:
		def result = service.check(sol)

		then:
		result != null
		result.getPenalty() == 0
		Math.abs(result.getCost() - 4.828) < 0.01
	}

	def "Pickup/Delivery - wrong route order"() {
		def v = new TestVehicle(name: "V1", capacity: [3, 3]).getVehicle()
		def model = initScen2(v)
		def n = model.getNodes()

		
		// Pickup 3 at    depot (truck 3)
		// Unload 1 at 1. node  (truck=2)
		// Pickup 3 at 2. node  (truck=5) <--- Error
		// Unload 2 at 3. node  (truck=3)
		def sol = Helper.set(model, [nd, n[1], n[2], n[3], nd] as Node[])

		when:
		def result = service.check(sol)

		then:
		result != null
		result.getPenalty() > 0
		Math.abs(result.getCost() - 4.828) < 0.01
	}

	def "PDP measures peak load without depot preload: #order"() {
		given:
		def vehicle = new TestVehicle(name: 'V', capacity: [10]).getVehicle()
		def parameter = new XFVRPParameter()
		parameter.setWithPDP(true)
		def depot = new TestNode(externID: 'DEP', siteType: SiteType.DEPOT, demand: [0]).getNode()
		def customers = [7, -7, 7, -7].withIndex().collect { demand, idx ->
			new TestNode(globalIdx: idx + 1, externID: "${idx + 1}", xlong: idx + 1,
					demand: [demand], loadType: demand > 0 ? LoadType.PICKUP : LoadType.DELIVERY,
					shipID: "${idx.intdiv(2)}", shipmentIdx: idx.intdiv(2)).getNode()
		}
		def model = TestXFVRPModel.get([depot] + customers, vehicle, parameter)
		def solution = Helper.set(model, ([depot] + order.collect { customers[it] } + [depot]) as Node[])

		when:
		def quality = service.check(solution)
		def route = new ReportBuilder().getReport(solution).routes[0]

		then:
		quality.penalty == overload
		route.events.first().amounts[0] == 0
		route.summary.overloads[0] == overload
		route.summary.pickups[0] == 14
		route.summary.deliveries[0] == 14

		where:
		order        | overload
		[0, 1, 2, 3] | 0
		[0, 2, 1, 3] | 4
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
		n1.setIdx(1)
		n2.setIdx(2)
		n3.setIdx(3)

		def nodes = [nd, n1, n2, n3]

		return TestXFVRPModel.get(nodes, v)
	}

	XFVRPModel initScen2(Vehicle v) {
		def n1 = new TestNode(
				globalIdx: 1,
				externID: "1",
				xlong: 1,
				ylat: 1,
				geoId: 1,
				demand: [1, 1],
				timeWindow: [[0,2],[2,6]],
				loadType: LoadType.DELIVERY)
				.getNode()
		def n2 = new TestNode(
				globalIdx: 2,
				externID: "2",
				xlong: 0,
				ylat: 1,
				geoId: 2,
				demand: [3, 1],
				timeWindow: [[0,2],[2,6]],
				loadType: LoadType.PICKUP)
				.getNode()
		def n3 = new TestNode(
				globalIdx: 3,
				externID: "3",
				xlong: 1,
				ylat: 0,
				geoId: 3,
				demand: [2, 1],
				timeWindow: [[0,2],[2,6]],
				loadType: LoadType.DELIVERY)
				.getNode()

		nd.setIdx(0)
		n1.setIdx(1)
		n2.setIdx(2)
		n3.setIdx(3)

		def nodes = [nd, n1, n2, n3]

		return TestXFVRPModel.get(nodes, v)
	}
}
