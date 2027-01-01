package instances


import spock.lang.Shared
import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.Node
import xf.xfvrp.base.SiteType
import xf.xfvrp.base.compartment.CompartmentType
import xf.xfvrp.base.metric.MapMetric
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.XFVRPOptTypes
import xf.xfvrp.report.Event
import xf.xfvrp.report.Report
import xf.xfvrp.report.RouteReport

import java.nio.file.Files
import java.nio.file.Path

class PDPTW extends Specification {

    private static final Path INSTANCE_DIR = Path.of('src/test/resources/pdptw/sartori/100')
    private static final String INSTANCE_NAME = 'bar-n100-1'
    private static final Path INSTANCE_FILE = INSTANCE_DIR.resolve("${INSTANCE_NAME}.txt")

    @Shared
    private Map<String, ReferenceResult> referenceResults = readResults(INSTANCE_DIR.resolve('RESULTS'))

    def "import the Barcelona instance with directed travel times"() {
        given:
        def reference = referenceResults[INSTANCE_NAME]
        XFVRP xfvrp = build(INSTANCE_FILE, reference.vehicles())
        def importer = xfvrp.importer
        importer.finishImport()
        def vehicles = importer.vehicles
        Node[] nodes = importer.getNodes(vehicles, new StatusManager())
        Node pickup = nodes[1]
        Node delivery = nodes[51]

        expect:
        reference.vehicles() == 6
        reference.cost() == 732
        nodes.length == 101
        vehicles[0].capacity[0] == 300
        vehicles[0].maxRouteDuration == 240
        pickup.ylat == 41.40052560f
        pickup.xlong == 2.11713440f
        pickup.demand[0] == 22
        delivery.demand[0] == -22
        pickup.getTimeWindow(129).toList() == [129f, 240f]
        pickup.serviceTime == 5
        pickup.loadType == LoadType.PICKUP
        delivery.loadType == LoadType.DELIVERY
        pickup.shipID == delivery.shipID
        xfvrp.metric.getDistanceAndTime(nodes[0], pickup, vehicles[0]).toList() == [2f, 2f]
        xfvrp.metric.getDistanceAndTime(pickup, nodes[0], vehicles[0]).toList() == [3f, 3f]
    }

    //@Ignore
    def "solve Sartori PDPTW instance #file.fileName"() {
        given:
        String instanceName = file.fileName.toString().replaceFirst(/\.txt$/, '')
        ReferenceResult reference = referenceResults[instanceName]
        assert reference != null : "Missing reference result for ${instanceName}"

        // Benchmark solution quality without truncating routes to the reference fleet size.
        XFVRP xfvrp = build(file, Integer.MAX_VALUE)
        xfvrp.parameters.setNbrOfILSLoops(100)
        xfvrp.addOptType(XFVRPOptTypes.PDP_ILS)

        List<String> ilsMessages = []
        xfvrp.setStatusMonitor { code, String message ->
            if (message.startsWith('XFPDPILS ')) {
                ilsMessages.add(message)
            }
        }

        when:
        long start = System.nanoTime()
        xfvrp.executeRoutePlanning()
        double seconds = (System.nanoTime() - start) / 1e9
        Report report = xfvrp.getReport()

        then:
        report != null
        report.errors.statistics.isEmpty()
        report.summary.delay == 0
        report.summary.overloads.every { it == 0 }
        verifyRoutes(report, xfvrp.importer.customerList*.externID)
        def summary = report.summary
        println String.format(Locale.ROOT, '%s: %.0f min (%+.2f%%), %d vehicles (%+.2f%%), %.2f s',
                instanceName, summary.cost, (summary.cost / reference.cost() - 1) * 100d,
                summary.nbrOfUsedVehicles, (summary.nbrOfUsedVehicles / reference.vehicles() - 1) * 100d, seconds)

        where:
        file << instanceFiles()
    }

    private static List<Path> instanceFiles() {
        Files
                .list(INSTANCE_DIR)
                .withCloseable { files ->
                    files
                            .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith('.txt') }
                            .filter {it.fileName.toString().contains("ber-n100-7")}
                            .sorted()
                            .toList()
                }
    }

    private static XFVRP build(Path file, int targetRoutes) {
        List<String> lines = Files.readAllLines(file)*.trim().findAll { !it.isEmpty() }
        int nodesMarker = lines.indexOf('NODES')
        assert nodesMarker >= 0 : "${file}: missing NODES section"
        Map<String, String> header = lines.take(nodesMarker).collectEntries { line ->
            String[] fields = line.split(':', 2)
            [(fields[0]): fields[1].trim()]
        }
        int size = header['SIZE'].toInteger()
        assert size > 1 && size % 2 == 1 : "${file}: expected a depot and pairs of customer nodes"
        int shipmentCount = (size - 1).intdiv(2)
        int horizon = header['ROUTE-TIME'].toInteger()
        int capacity = header['CAPACITY'].toInteger()
        int edgesMarker = nodesMarker + 1 + size
        int eof = edgesMarker + 1 + size
        assert lines.size() == eof + 1 && lines[edgesMarker] == 'EDGES' && lines[eof] == 'EOF' :
                "${file}: expected ${size} node rows and ${size} edge rows followed by EOF"

        XFVRP xfvrp = new XFVRP()
        xfvrp.addVehicle().setName('Vehicle')
                .setCapacity([capacity] as float[])
                .setMaxRouteDuration(horizon)
        xfvrp.addCompartment(CompartmentType.MIXED)

        for (int i = 0; i < size; i++) {
            String[] node = lines[nodesMarker + 1 + i].split(/\s+/)
            assert node.length == 9 : "${file}: expected nine fields for node ${i}"
            int id = node[0].toInteger()
            assert id == i : "${file}: expected node ${i}, got ${id}"
            float latitude = node[1].toFloat()
            float longitude = node[2].toFloat()
            int demand = node[3].toInteger()
            int earliest = node[4].toInteger()
            int latest = node[5].toInteger()
            int service = node[6].toInteger()
            int pickup = node[7].toInteger()
            int delivery = node[8].toInteger()

            if (id == 0) {
                // The reference fleet size is a search target, not a hard vehicle limit.
                xfvrp.addDepot().setExternID('0').setGeoId(id)
                        .setXlong(longitude).setYlat(latitude)
                        .setTimeWindow(earliest, Math.min(latest, horizon))
                        .setMaxNbrRoutes(targetRoutes)
            } else {
                boolean isPickup = demand > 0
                assert (isPickup ? pickup == 0 && delivery == id + shipmentCount :
                        demand < 0 && delivery == 0 && pickup == id - shipmentCount) :
                        "${file}: invalid pickup/delivery pair for node ${id}"
                xfvrp.addCustomer().setExternID(id.toString()).setGeoId(id)
                        .setXlong(longitude).setYlat(latitude)
                        .setDemand(demand)
                        .setTimeWindow([earliest, latest] as float[])
                        .setServiceTime(service)
                        .setLoadType(isPickup ? LoadType.PICKUP : LoadType.DELIVERY)
                        .setShipID((isPickup ? id : pickup).toString())
            }
        }

        // The benchmark's travel cost is measured in minutes, so use the directed matrix for both.
        MapMetric metric = new MapMetric()
        for (int source = 0; source < size; source++) {
            String[] row = lines[edgesMarker + 1 + source].split(/\s+/)
            assert row.length == size : "${file}: expected ${size} edges in row ${source}"
            for (int destination = 0; destination < size; destination++) {
                int minutes = row[destination].toInteger()
                metric.add(source, destination, minutes, minutes)
            }
        }
        xfvrp.setMetric(metric)

        xfvrp.parameters.setWithPDP(true)
        xfvrp.parameters.setNbrOfILSLoops(10)
        xfvrp.addOptType(XFVRPOptTypes.PDP_CHEAPEST_INSERT)
        xfvrp.addOptType(XFVRPOptTypes.PDP_RELOCATE2)

        return xfvrp
    }

    private static void verifyRoutes(Report report, List<String> expectedCustomers) {
        Set<String> remainingCustomers = new HashSet<>(expectedCustomers)
        for (RouteReport route : report.routes) {
            List<Event> events = route.events
            assert events.first().ID == '0' && events.last().ID == '0'
            assert events.first().amounts[0] == 0
            assert events.last().arrival <= route.vehicle.maxRouteDuration
            assert route.summary.duration <= route.vehicle.maxRouteDuration

            Set<String> openShipments = new HashSet<>()
            float load = 0
            for (Event event : events.findAll { it.siteType == SiteType.CUSTOMER }) {
                assert remainingCustomers.remove(event.ID) : "Unexpected or duplicate visit to ${event.ID}"
                if (event.loadType == LoadType.PICKUP) {
                    assert openShipments.add(event.shipID)
                } else {
                    assert event.loadType == LoadType.DELIVERY
                    assert openShipments.remove(event.shipID) : "Missing pickup for delivery ${event.ID} on this route"
                }
                load += event.amounts[0]
                assert 0 <= load && load <= route.vehicle.capacity[0]
            }
            assert openShipments.isEmpty()
            assert load == 0
        }
        assert remainingCustomers.isEmpty()
    }

    private static Map<String, ReferenceResult> readResults(Path file) {
        Files.readAllLines(file).drop(1).findAll { !it.isBlank() }.collectEntries { line ->
            String[] columns = line.split(/\|/)
            def link = columns[0].trim() =~ /^\[([^\]]+)\]\(.+\)$/
            assert link.matches() : "${file}: invalid instance link in ${line}"
            [(link.group(1)): new ReferenceResult(columns[1].trim().toInteger(), columns[2].trim().toInteger())]
        }
    }

    private record ReferenceResult(int vehicles, int cost) {}
}
