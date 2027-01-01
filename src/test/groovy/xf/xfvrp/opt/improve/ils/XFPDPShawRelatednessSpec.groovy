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

class XFPDPShawRelatednessSpec extends Specification {

    def "distance, time-window midpoint and demand are normalized independently of units"() {
        given:
        def fixture = fixtureInUnits(distanceUnit, timeUnit, massUnit, volumeUnit)
        def (p1, d1, p2, d2, p3, d3) = fixture.stops
        def relatedness = new XFPDPShawRelatedness(fixture.model)

        expect:
        Math.abs(relatedness.distance(p1, d1, p2, d2) - 0.3d) < 1e-6
        Math.abs(relatedness.time(p1, d1, p2, d2) - 50d / 90d) < 1e-6
        Math.abs(relatedness.demand(p1, p2) - 0.375d) < 1e-6
        relatedness.distance(p1, d1, p3, d3) == 1d
        relatedness.time(p1, d1, p3, d3) == 1d
        relatedness.demand(p1, p3) == 1d
        def score = relatedness.score(p1, d1, p2, d2)
        Math.abs(score - (0.3d + 50d / 90d + 0.375d)) < 1e-6
        score == relatedness.score(p2, d2, p1, d1)

        where:
        distanceUnit | timeUnit | massUnit | volumeUnit
        1f           | 1f       | 1f       | 1f
        1000f        | 60f      | 100f     | 0.25f
    }

    def "an open-ended pickup window contributes no midpoint difference"() {
        given:
        def fixture = fixtureInUnits(1f, 1f, 1f, 1f, true)
        def (p1, d1, p2, d2) = fixture.stops
        def relatedness = new XFPDPShawRelatedness(fixture.model)

        expect:
        Math.abs(relatedness.time(p1, d1, p2, d2) - 20d / 90d) < 1e-6
    }

    private static Map fixtureInUnits(float distanceUnit, float timeUnit, float massUnit,
                                      float volumeUnit, boolean openPickup = false) {
        Node depot = new TestNode(externID: 'D', siteType: SiteType.DEPOT, demand: [0, 0, 0]).node
        List<Node> stops = []
        for (int i = 0; i < 3; i++) {
            int pickupId = 2 * i + 1
            int deliveryId = pickupId + 1
            float mass = [10, 15, 30][i] * massUnit
            float volume = [1, 5, 9][i] * volumeUnit
            float pickupEnd = openPickup && i == 1 ? Integer.MAX_VALUE : [20, 80, 120][i] * timeUnit
            stops.add(new TestNode(externID: "P${i + 1}", globalIdx: pickupId,
                    xlong: [0, 10, 40][i], demand: [mass, volume, 2], timeWindow: [[0, pickupEnd]],
                    loadType: LoadType.PICKUP, shipmentIdx: i).node)
            stops.add(new TestNode(externID: "D${i + 1}", globalIdx: deliveryId,
                    xlong: [0, 20, 60][i], demand: [-mass, -volume, -2],
                    timeWindow: [[100 * timeUnit, [120, 160, 200][i] * timeUnit]],
                    loadType: LoadType.DELIVERY, shipmentIdx: i).node)
        }
        List<Node> nodes = [depot] + stops
        def metric = new MapMetric()
        for (Node a : nodes) {
            a.setGeoId(a.globalIdx)
            for (Node b : nodes) {
                float distance = distanceUnit * Math.abs(a.xlong - b.xlong) * (a.globalIdx < b.globalIdx ? 1 : 3)
                metric.add(a.globalIdx, b.globalIdx, distance, 1f)
            }
        }
        def parameter = new XFVRPParameter()
        parameter.setWithPDP(true)
        def vehicle = new TestVehicle(name: 'Vehicle', capacity: [30 * massUnit, 9 * volumeUnit, 2]).vehicle
        [model: TestXFVRPModel.get(nodes as Node[], metric, vehicle, parameter), stops: stops]
    }
}
