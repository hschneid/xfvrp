package xf.xfvrp.opt.improve

import spock.lang.Specification
import util.instances.Helper
import util.instances.TestNode
import util.instances.TestVehicle
import util.instances.TestXFVRPModel
import xf.xfvrp.base.*
import xf.xfvrp.base.fleximport.CustomerData
import xf.xfvrp.opt.Solution
import xf.xfvrp.opt.improve.routebased.RouteEdgeDistances
import xf.xfvrp.opt.improve.routebased.RouteSearchContext
import xf.xfvrp.opt.improve.routebased.move.XFPDPMoveSearchUtil
import xf.xfvrp.opt.improve.routebased.move.XFPDPSingleMove

class XFPDPRelocateExtSpec extends Specification {

	def service = new XFPDPSingleMove()

	def nd = new TestNode(
			externID: "DEP",
			globalIdx: 0,
			siteType: SiteType.DEPOT,
			demand: [0, 0],
			timeWindow: [[0,99],[2,99]]
	).getNode()

	def "Search"() {
		def model = initScen()
		def n = model.getNodes()
		service.setModel(model)

		def sol = Helper.set(model, [nd, n[1], n[2], nd, n[3], n[4], nd] as Node[])

		when:
		def impList = service.search(new RouteSearchContext(sol))

		then:
		impList.count({f -> match(f, [7.0, 0.0, 1.0, 1.0, 2.0, 1.0, 1.0, 0.0])}) == 1
		impList.count({f -> match(f, [6.0, 0.0, 1.0, 1.0, 2.0, 3.0, 3.0, 0.0])}) == 1
		impList.count({f -> match(f, [5.0, 1.0, 0.0, 1.0, 2.0, 2.0, 2.0, 0.0])}) == 1
		impList.count({f -> match(f, [6.0, 1.0, 0.0, 1.0, 2.0, 3.0, 3.0, 0.0])}) == 1
		impList.count({f -> match(f, [2.0, 0.0, 1.0, 1.0, 2.0, 1.0, 2.0, 0.0])}) == 1
		impList.count({f -> match(f, [3.0, 1.0, 0.0, 1.0, 2.0, 1.0, 1.0, 0.0])}) == 1
		impList.count({f -> match(f, [4.0, 0.0, 1.0, 1.0, 2.0, 1.0, 3.0, 0.0])}) == 1
		impList.count({f -> match(f, [1.0, 0.0, 1.0, 1.0, 2.0, 2.0, 2.0, 0.0])}) == 1
		impList.count({f -> match(f, [2.0, 1.0, 0.0, 1.0, 2.0, 2.0, 3.0, 0.0])}) == 1
	}

	def "Potential 1"() {
		def model = initScen()
		def n = model.getNodes()

		def sol = Helper.set(model, [nd, n[3], n[4], n[1], n[2], nd] as Node[])
		def queue = new PriorityQueue<float[]>({(o1, o2) -> Float.compare(o2[0], o1[0])})

		when:
		searchCandidate(sol, 3, 4, 1, 1, queue)

		then:
		queue.poll()[0] == 2
	}

	def "Potential 2"() {
		def model = initScen()
		def n = model.getNodes()

		def sol = Helper.set(model, [nd, n[3], n[1], n[4], n[2], nd] as Node[])
		def queue = new PriorityQueue<float[]>({(o1, o2) -> Float.compare(o2[0], o1[0])})

		when:
		searchCandidate(sol, 2, 4, 1, 3, queue)

		then:
		queue.poll()[0] == 2
	}

	def "Potential 3"() {
		def model = initScen()
		def n = model.getNodes()

		def sol = Helper.set(model, [nd, n[3], n[1], n[4], n[2], nd] as Node[])
		def queue = new PriorityQueue<float[]>({(o1, o2) -> Float.compare(o2[0], o1[0])})

		when:
		searchCandidate(sol, 1, 3, 4, 5, queue)

		then:
		queue.poll()[0] == 2
	}

	def "Potential 4 - negative potential => no potential"() {
		def model = initScen()
		def n = model.getNodes()

		def sol = Helper.set(model, [nd, n[1], n[2], n[3], n[4], nd] as Node[])
		def queue = new PriorityQueue<float[]>()

		when:
		searchCandidate(sol, 3, 4, 1, 2, queue)

		then:
		queue.isEmpty()
	}

	def "Potential no move"() {
		def model = initScen()
		def n = model.getNodes()

		def sol = Helper.set(model, [nd, n[1], n[2], n[3], n[4], nd] as Node[])
		def queue = new PriorityQueue<float[]>({(o1, o2) -> Float.compare(o2[0], o1[0])})

		when:
		searchCandidate(sol, 1, 2, 3, 3, queue)

		then:
		queue.size() == 0
	}

	def "Potential partial move"() {
		def model = initScen()
		def n = model.getNodes()

		def sol = Helper.set(model, [nd, n[2], n[3], n[4], n[1], nd] as Node[])
		def queue = new PriorityQueue<float[]>({(o1, o2) -> Float.compare(o2[0], o1[0])})

		when:
		searchCandidate(sol, 4, 1, 2, 2, queue)

		then:
		queue.size() == 0
	}

	private static void searchCandidate(Solution solution, int srcPickup, int srcDelivery, int dstPickup, int dstDelivery, Queue<float[]> queue) {
		Node[] route = solution.getRoutes()[0]
		float[] edges = RouteEdgeDistances.optimizationDistances(solution)[0]
		XFPDPMoveSearchUtil.search(solution, route, route, edges, edges, 0, 0, srcPickup, srcDelivery, dstPickup, dstDelivery, queue)
	}
	XFVRPModel initScen() {
		def v = new TestVehicle(name: "V1", capacity: [3, 3]).getVehicle()

		def n1 = new TestNode(
				globalIdx: 1,
				externID: "1",
				xlong: 1,
				ylat: 0,
				geoId: 1,
				demand: [2, 2],
				timeWindow: [[0,99]],
				shipID: "A",
				loadType: LoadType.PICKUP)
				.getNode()
		def n2 = new TestNode(
				globalIdx: 2,
				externID: "2",
				xlong: 2,
				ylat: 0,
				geoId: 2,
				demand: [-2, -2],
				timeWindow: [[0,99]],
				shipID: "A",
				loadType: LoadType.DELIVERY)
				.getNode()
		def n3 = new TestNode(
				globalIdx: 3,
				externID: "3",
				xlong: 3,
				ylat: 0,
				geoId: 3,
				demand: [1, 1],
				timeWindow: [[0,99]],
				shipID: "B",
				loadType: LoadType.PICKUP)
				.getNode()
		def n4 = new TestNode(
				globalIdx: 4,
				externID: "4",
				xlong: 4,
				ylat: 0,
				geoId: 1,
				demand: [-1, -1],
				timeWindow: [[0,99]],
				shipID: "B",
				loadType: LoadType.DELIVERY)
				.getNode()
		def n5 = new TestNode(
				globalIdx: 5,
				externID: "5",
				xlong: 5,
				ylat: 0,
				geoId: 2,
				demand: [3, 3],
				timeWindow: [[0,99]],
				shipID: "C",
				loadType: LoadType.PICKUP)
				.getNode()
		def n6 = new TestNode(
				globalIdx: 6,
				externID: "6",
				xlong: 6,
				ylat: 0,
				geoId: 3,
				demand: [-3, -3],
				timeWindow: [[0,99]],
				shipID: "C",
				loadType: LoadType.DELIVERY)
				.getNode()

		def customers =	[
				new CustomerData(externID: "1", shipID: "A"),
				new CustomerData(externID: "2", shipID: "A"),
				new CustomerData(externID: "3", shipID: "B"),
				new CustomerData(externID: "4", shipID: "B"),
				new CustomerData(externID: "5", shipID: "C"),
				new CustomerData(externID: "6", shipID: "C")
		] as List<CustomerData>

		nd.setIdx(0)
		n1.setIdx(1)
		n2.setIdx(2)
		n3.setIdx(3)
		n4.setIdx(4)
		n5.setIdx(5)
		n6.setIdx(6)

		def nodes = [nd, n1, n2, n3, n4, n5, n6] as Node[]
		new ShipmentConverter().convert(nodes, customers)

		return TestXFVRPModel.get(Arrays.asList(nodes), v)
	}

	boolean match(float[] i , List<BigDecimal> val) {
		boolean found = true;
		for (j in 0..<i.length) {
			if(val[j].floatValue() != i[j]) {
				found = false;
				break;
			}
		}

		if(found)
			return true;


		return false;
	}

}
