package xf.xfvrp.opt.init.precheck

import spock.lang.Specification
import util.instances.TestNode
import util.instances.TestVehicle
import xf.xfvrp.XFVRP
import xf.xfvrp.base.HubType
import xf.xfvrp.base.Node
import xf.xfvrp.base.SiteType
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType
import xf.xfvrp.base.metric.EucledianMetric

class PreCheckServiceSpec extends Specification {

	def service = new PreCheckService()
	def nr = new TestNode(externID: "nr", siteType: SiteType.HUB, hubType: HubType.REPLENISH).getNode()

	def "Extern ID is not unique"() {
		given:
		def vrp = new XFVRP()
		vrp.setMetric(new EucledianMetric())
		vrp.addDepot().setExternID('nd')
		vrp.addDepot().setExternID('nd2')
		vrp.addVehicle().setName('V1').setCapacity([50, 50] as float[])
		['nd2', 'n3', 'n2', 'n3', 'n4'].each { id ->
			vrp.addCustomer().setExternID(id).setDemand([10, 10] as float[])
		}

		when:
		vrp.executeRoutePlanning()

		then:
		def ex = thrown(XFVRPException)
		ex.type == XFVRPExceptionType.ILLEGAL_INPUT
		ex.message.contains('not unique')
		ex.message.contains('n3')
		ex.message.contains('nd2')
		vrp.report == null
	}

	def "One node in block is not fitting to vehicle type - remove block"() {
		def nd = new TestNode(siteType: SiteType.DEPOT, externID: "nd").getNode()
		def n1 = new TestNode(siteType: SiteType.CUSTOMER, externID: "n1", demand: [10, 10], presetBlockIdx: 2, presetVehicleIdx: 1, presetVehicleIdx2: 3).getNode()
		def n2 = new TestNode(siteType: SiteType.CUSTOMER, externID: "n2", demand: [10, 10], presetBlockIdx: 2, presetVehicleIdx: 1, presetVehicleIdx2: 8).getNode()
		def n3 = new TestNode(siteType: SiteType.CUSTOMER, externID: "n3", demand: [10, 10], presetBlockIdx: 3, presetVehicleIdx: 1, presetVehicleIdx2: 3).getNode()
		def n4 = new TestNode(siteType: SiteType.CUSTOMER, externID: "n4", demand: [10, 10], presetBlockIdx: 3, presetVehicleIdx: 1, presetVehicleIdx2: 3).getNode()

		def nodes = [nd, nr, n1, n2, n3, n4] as Node[]
		def vehicle = new TestVehicle(name: "V1", idx: 3).getVehicle()

		when:
		def res = service.selectForVehicle(nodes, vehicle, false, false)
		then:
		res.length == 4
		res.count {r -> r.externID == "n1"} == 0
		res.count {r -> r.externID == "n2"} == 0
	}

}
