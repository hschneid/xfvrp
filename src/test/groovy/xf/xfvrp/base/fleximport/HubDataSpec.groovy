package xf.xfvrp.base.fleximport

import spock.lang.Specification
import xf.xfvrp.base.HubType
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.SiteType
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType

class HubDataSpec extends Specification {

	def "Check sets 1"() {
		def data = new HubData()

		when:
		data.setExternID("A")
		data.setGeoId(15)
		data.setXlong(12.2)
		data.setYlat(22.1)
		data.setTimeWindow(200, 500)

		then:
		data.getExternID() == "A"
		data.getGeoId() == 15
		Math.abs(data.getXlong() - 12.2) < 0.0001
		Math.abs(data.getYlat() - 22.1) < 0.0001
		data.getTimeWindowList().get(0)[1] == 500

	}

	def "Create a hub with the load operation appropriate for its role"() {
		given:
		def data = new HubData().setHubType(type).setExternID("A").setGeoId(15)
				.setXlong(12.2).setYlat(22.1).setTimeWindow(200, 500).setTimeWindow(400, 500)

		when:
		def node = data.createHub(155)

		then:
		node.getExternID() == "A"
		node.getGeoId() == 15
		node.getGlobalIdx() == 155
		node.getSiteType() == SiteType.HUB
		node.getHubType() == type
		node.getLoadType() == load
		node.isReplenishHub() == (type == HubType.REPLENISH)
		Math.abs(node.getXlong() - 12.2) < 0.0001
		Math.abs(node.getYlat() - 22.1) < 0.0001
		node.timeWindowArr.length == 2

		where:
		type                  | load
		HubType.REPLENISH     | LoadType.REPLENISH
		HubType.TRANSSHIPMENT | LoadType.UNDEF
	}

	def "A hub requires an explicit role"() {
		when:
		new HubData().setExternID("H1").createHub(0)

		then:
		def error = thrown(XFVRPException)
		error.type == XFVRPExceptionType.ILLEGAL_INPUT
		error.message.contains("H1")
	}

	def "Check time window 1"() {
		def data = new HubData()
		data.setOpen1(400)
		data.setClose1(405)
		data.setTimeWindow(200, 500)

		when:
		data.checkTimeWindows()
		then:
		data.timeWindowList.size() == 2
		data.timeWindowList.get(0).length == 2
		data.timeWindowList.get(1).length == 2
		data.timeWindowList.get(0)[0] == 200
		data.timeWindowList.get(0)[1] == 500
		data.timeWindowList.get(1)[0] == 400
		data.timeWindowList.get(1)[1] == 405
	}

	def "Check time window 2"() {
		def data = new HubData()
		data.setTimeWindow(200, 500)
		data.setTimeWindow(400, 405)

		when:
		data.checkTimeWindows()
		then:
		data.timeWindowList.size() == 2
		data.timeWindowList.get(0).length == 2
		data.timeWindowList.get(1).length == 2
		data.timeWindowList.get(0)[0] == 200
		data.timeWindowList.get(0)[1] == 500
		data.timeWindowList.get(1)[0] == 400
		data.timeWindowList.get(1)[1] == 405
	}

	def "Check time window 3"() {
		def data = new HubData()
		data.setOpen1(400)
		data.setClose1(405)
		data.setOpen2(200)
		data.setClose2(500)

		when:
		data.checkTimeWindows()
		then:
		data.timeWindowList.size() == 2
		data.timeWindowList.get(0).length == 2
		data.timeWindowList.get(1).length == 2
		data.timeWindowList.get(0)[0] == 200
		data.timeWindowList.get(0)[1] == 500
		data.timeWindowList.get(1)[0] == 400
		data.timeWindowList.get(1)[1] == 405
	}

	def "Check time window 4"() {
		def data = new HubData()

		when:
		data.checkTimeWindows()

		then:
		data.timeWindowList.size() == 1
		data.timeWindowList.get(0)[0] == 0
		data.timeWindowList.get(0)[1] > 9999999
	}

}
