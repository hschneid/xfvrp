package xf.xfvrp.base

import spock.lang.Specification
import util.instances.Helper
import util.instances.TestNode
import util.instances.TestVehicle
import util.instances.TestXFVRPModel
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.Solution
import xf.xfvrp.opt.XFVRPOptTypes
import xf.xfvrp.opt.evaluation.EvaluationService

class NormalizeSpec extends Specification {

	def service = new NormalizeSolutionService()
	
	def "Regular normalize - no empty routes"() {
		def model = createModel()
		def n = model.getNodes()

		def sol = Helper.set(model, [n[0], n[3], n[4], n[1], n[5], n[6], n[7], n[1]] as Node[])
				
		when:
		sol = service.normalizeRoute(sol)
		def result = Helper.get(sol)
		
		then:
		result.length == 15
		result[0].externID == "1"
		result[1].externID == "2"
		result[2].externID == "3"
		result[3].externID == "1"
		result[4].externID == "4"
		result[5].externID == "5"
		result[6].externID == "6"
		result[7].externID == "7"
		result[8].externID == "4"
		result[9].externID == "1"
		result[10].externID == "1"
		result[11].externID == "4"
		result[12].externID == "4"
		result[13].externID == "8"
		result[14].externID == "8"
	}
	
	def "Regular normalize - one empty route"() {
		def model = createModel()

		def n = model.getNodes()
		def sol = Helper.set(model, [n[0], n[3], n[4], n[2], n[1], n[5], n[6], n[7], n[1]] as Node[])

		when:
		sol = service.normalizeRoute(sol)
		def result = Helper.get(sol)

		then:
		result.length == 15
		result[0].externID == "1"
		result[1].externID == "2"
		result[2].externID == "3"
		result[3].externID == "1"
		result[4].externID == "1"
		result[5].externID == "1"
		result[6].externID == "4"
		result[7].externID == "5"
		result[8].externID == "6"
		result[9].externID == "7"
		result[10].externID == "4"
		result[11].externID == "4"
		result[12].externID == "4"
		result[13].externID == "8"
		result[14].externID == "8"
	}
	
	def "Regular normalize - two empty routes (1)"() {
		def model = createModel()

		def n = model.getNodes()
		def sol = Helper.set(model, [n[1], n[0], n[3], n[4], n[2], n[1], n[5], n[6], n[7], n[1]] as Node[])

		when:
		sol = service.normalizeRoute(sol)
		def result = Helper.get(sol)
		
		then:
		result.length == 15
		result[0].externID == "1"
		result[1].externID == "1"
		result[2].externID == "1"
		result[3].externID == "2"
		result[4].externID == "3"
		result[5].externID == "1"
		result[6].externID == "4"
		result[7].externID == "4"
		result[8].externID == "4"
		result[9].externID == "5"
		result[10].externID == "6"
		result[11].externID == "7"
		result[12].externID == "4"
		result[13].externID == "8"
		result[14].externID == "8"
	}
	
	def "Regular normalize - two empty routes (2)"() {
		def model = createModel()

		def n = model.getNodes()
		def sol = Helper.set(model, [n[1], n[1], n[0], n[3], n[4], n[2], n[2], n[1], n[5], n[6], n[7], n[1]] as Node[])

		when:
		sol = service.normalizeRoute(sol)
		def result = Helper.get(sol)
		
		then:
		result[0].externID == "1"
		result[1].externID == "1"
		result[2].externID == "4"
		result[3].externID == "4"
		result[4].externID == "1"
		result[5].externID == "2"
		result[6].externID == "3"
		result[7].externID == "1"
		result[8].externID == "8"
		result[9].externID == "8"
		result[10].externID == "4"
		result[11].externID == "5"
		result[12].externID == "6"
		result[13].externID == "7"
		result[14].externID == "4"
	}
	
	def "Regular normalize - With replenishs"() {
		def model = createModelWithReplenishs()

		def n = model.getNodes()
		def sol = Helper.set(model, [n[0], n[5], n[3], n[6], n[1], n[7], n[4], n[8], n[9], n[1]] as Node[])

		when:
		sol = service.normalizeRoute(sol)
		def result = Helper.get(sol)
		
		then:
		result.length == 21
		result[0].externID == "1"
		result[1].externID == "2"
		result[2].externID == "R1"
		result[3].externID == "3"
		result[4].externID == "1"
		result[5].externID == "4"
		result[6].externID == "5"
		result[7].externID == "R2"
		result[8].externID == "6"
		result[9].externID == "7"
		result[10].externID == "4"
		result[11].externID == "1"
		result[12].externID == "1"
		result[13].externID == "4"
		result[14].externID == "4"
		result[15].externID == "8"
		result[16].externID == "8"
		result[17].externID == "1"
		result[18].externID == "R1"
		result[19].externID == "R2"
		result[20].externID == "1"
	}
	
	def "Regular normalize - With empty replenishs"() {
		def model = createModelWithReplenishs()

		def n = model.getNodes()
		def sol = Helper.set(model, [n[1], n[0], n[5], n[6], n[3], n[2], n[1], n[4], n[7], n[8], n[9], n[1]] as Node[])
				
		when:
		sol = service.normalizeRoute(sol)
		def result = Helper.get(sol)
		
		then:
		result.length == 21
		result[0].externID == "1"
		result[1].externID == "1"
		result[2].externID == "1"
		result[3].externID == "2"
		result[4].externID == "3"
		result[5].externID == "R1"
		result[6].externID == "1"
		result[7].externID == "4"
		result[8].externID == "4"
		result[9].externID == "4"
		result[10].externID == "R2"
		result[11].externID == "5"
		result[12].externID == "6"
		result[13].externID == "7"
		result[14].externID == "4"
		result[15].externID == "8"
		result[16].externID == "8"
		result[17].externID == "1"
		result[18].externID == "R1"
		result[19].externID == "R2"
		result[20].externID == "1"
	}
	
	def "Regular normalize - With more empty replenishs"() {
		def model = createModelWithReplenishs()

		def n = model.getNodes()
		def sol = Helper.set(model, [n[1], n[0], n[5], n[3], n[3], n[6], n[2], n[1], n[4], n[7], n[8], n[9], n[1]] as Node[])

		when:
		sol = service.normalizeRoute(sol)
		def result = Helper.get(sol)
		
		then:
		result.length == 21
		result[0].externID == "1"
		result[1].externID == "1"
		result[2].externID == "1"
		result[3].externID == "2"
		result[4].externID == "R1"
		result[5].externID == "3"
		result[6].externID == "1"
		result[7].externID == "4"
		result[8].externID == "4"
		result[9].externID == "4"
		result[10].externID == "R2"
		result[11].externID == "5"
		result[12].externID == "6"
		result[13].externID == "7"
		result[14].externID == "4"
		result[15].externID == "8"
		result[16].externID == "8"
		result[17].externID == "1"
		result[18].externID == "R1"
		result[19].externID == "R2"
		result[20].externID == "1"
	}
	
	def "Irregular normalize - solution = null"() {
		def model = createModel()
		def n = model.getNodes()
		def sol = Helper.set(model, [n[0], n[1]] as Node[])

		when:
		sol = service.normalizeRoute(null)

		then:
		thrown NullPointerException
	}

	def "Irregular normalize - empty solution"() {
		def model = createModel()
		def sol = Helper.set(model, [] as Node[])
				
		when:
		sol = service.normalizeRoute(sol)
		def result = Helper.get(sol)
		
		then:
		result.length == 6
		result[0].externID == "1"
		result[1].externID == "1"
		result[2].externID == "4"
		result[3].externID == "4"
		result[4].externID == "8"
		result[5].externID == "8"
	}

	def "Normalization preserves slots until the optimizer returns a compact result"() {
		given:
		def depot = new TestNode(externID: 'D', siteType: SiteType.DEPOT).getNode()
		def customer = new TestNode(externID: 'C', xlong: 1).getNode()
		def model = TestXFVRPModel.get([depot, customer], new TestVehicle().getVehicle())
		def route = [depot, customer, depot] as Node[]
		def sol = new Solution(model)
		2.times { sol.addRoute([depot, depot] as Node[]) }
		sol.addRoute(route)
		sol.deleteRoute(0)
		assert sol.valid
		def id = sol.routeIds[2]
		model.parameter.setMaxRunningTimeInSec(0)

		when:
		service.normalizeRoute(sol)

		then:
		sol.routes[2].is(route)
		sol.routeIds[2] == id
		sol.routes[1].length == 0

		when:
		def cost = new EvaluationService().check(sol).cost
		def result = XFVRPOptTypes.RELOCATE.create().execute(sol, model, new StatusManager())

		then:
		result.routes.length == 2
		result.routes[0].is(route)
		result.routes[1]*.externID == ['D', 'D']
		result.routeIds[0] == id
		result.routeQualities[0].routeIdx == 0
		result.quality.cost == cost
		result.nbrRoutesOfDepot[0] == 2
	}

	def "Normalization provides only replenish templates and removes routes without an order"() {
		given:
		def depot = new Node(externID: "D", siteType: SiteType.DEPOT)
		def customer = new Node(externID: "C", siteType: SiteType.CUSTOMER)
		def replenish = new TestNode(externID: "R", siteType: SiteType.HUB, hubType: HubType.REPLENISH).getNode()
		def transfer = new TestNode(externID: "T", siteType: SiteType.HUB, hubType: HubType.TRANSSHIPMENT).getNode()
		def model = TestXFVRPModel.get([depot, transfer, replenish, customer], new TestVehicle().getVehicle())
		def sol = new Solution(model)
		sol.addRoute([depot, transfer, depot] as Node[])
		sol.addRoute([depot, replenish, depot] as Node[])
		def route = [depot, customer, replenish, transfer, depot] as Node[]
		sol.addRoute(route)

		when:
		def result = service.normalizeRoute(sol)

		then:
		result.routes[0].length == 2
		result.routes[1]*.externID == ["D", "R", "D"]
		result.routes[2].is(route)
		model.customerNodes.toList() == [customer]
		model.nbrOfHubs == 2
	}
	
	private XFVRPModel createModel() {
		def n1 = new Node(externID: "1", siteType: SiteType.DEPOT)
		def n2 = new Node(externID: "2", siteType: SiteType.CUSTOMER)
		def n3 = new Node(externID: "3", siteType: SiteType.CUSTOMER)
		def n4 = new Node(externID: "4", siteType: SiteType.DEPOT)
		def n5 = new Node(externID: "5", siteType: SiteType.CUSTOMER)
		def n6 = new Node(externID: "6", siteType: SiteType.CUSTOMER)
		def n7 = new Node(externID: "7", siteType: SiteType.CUSTOMER)
		def n8 = new Node(externID: "8", siteType: SiteType.DEPOT)

		return TestXFVRPModel.get([n1, n4, n8, n2, n3, n5, n6, n7], new TestVehicle(capacity: [3,3]).getVehicle())
	}
	
	private XFVRPModel createModelWithReplenishs() {
		def n1 = new Node(externID: "1", siteType: SiteType.DEPOT)
		def n2 = new Node(externID: "2", siteType: SiteType.CUSTOMER)
		def n3 = new Node(externID: "3", siteType: SiteType.CUSTOMER)
		def n4 = new Node(externID: "4", siteType: SiteType.DEPOT)
		def n5 = new Node(externID: "5", siteType: SiteType.CUSTOMER)
		def n6 = new Node(externID: "6", siteType: SiteType.CUSTOMER)
		def n7 = new Node(externID: "7", siteType: SiteType.CUSTOMER)
		def n8 = new Node(externID: "8", siteType: SiteType.DEPOT)
		def n9 = new TestNode(externID: "R1", siteType: SiteType.HUB, hubType: HubType.REPLENISH).getNode()
		def n10 = new TestNode(externID: "R2", siteType: SiteType.HUB, hubType: HubType.REPLENISH).getNode()
		
		def model = TestXFVRPModel.get([n1, n4, n8, n9, n10, n2, n3, n5, n6, n7], new TestVehicle(capacity: [3,3]).getVehicle())

		return model
	}
}
