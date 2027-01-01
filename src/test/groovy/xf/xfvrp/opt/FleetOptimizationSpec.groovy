package xf.xfvrp.opt

import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.*
import xf.xfvrp.base.exception.XFVRPException
import xf.xfvrp.base.exception.XFVRPExceptionType
import xf.xfvrp.base.fleximport.FlexiImporter
import xf.xfvrp.base.metric.EucledianMetric
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.fleetmix.DefaultMixedFleetHeuristic
import xf.xfvrp.opt.fleetmix.FleetOptimizationSelector
import xf.xfvrp.opt.fleetmix.HeterogeneousFleetHeuristic
import xf.xfvrp.opt.fleetmix.NoFleetHeuristic
import xf.xfvrp.opt.init.precheck.PreCheckService

class FleetOptimizationSpec extends Specification {

    def "Selects correct fleet heuristic - #expected - from input"() {
        given:
        def importer = new FlexiImporter()
        importer.getDepotData().setExternID('D')
        (0..<types).each { importer.getVehicleData().setName('V' + it).setCapacity([6] as float[]) }
        if (hub != null) {
            def data = importer.getHubData().setExternID('H').setHubType(hub)
            if (hub == HubType.TRANSSHIPMENT) {
                data.setStorageCapacity([6] as float[])
            }
        }
        def pickup = importer.getCustomerData().setExternID('P').setDemand(1).setLoadType(LoadType.PICKUP)
        def delivery = importer.getCustomerData().setExternID('Z').setDemand(demand).setLoadType(LoadType.DELIVERY)
        if (pdp) {
            pickup.setShipID('S')
            delivery.setShipID('S')
        }
        def parameters = new XFVRPParameter()
        parameters.setForceHeterogeneousFleet(force)
        if (headed) {
            parameters.setPredefinedSolutionString('{[D|V0](P,Z)}')
        }
        def input = new PreCheckService().readAndCheck(importer, parameters, new EucledianMetric(), [], new StatusManager())

        expect:
        new FleetOptimizationSelector().select(input, parameters).class == expected
        input.pdp() == pdp
        input.nbrOfVehicles() == types

        where:
        types | pdp   | demand | hub                   | force | headed | expected
        1     | false | 1      | null                  | false | false  | NoFleetHeuristic
        1     | true  | -1     | HubType.TRANSSHIPMENT  | false | false  | NoFleetHeuristic
        2     | false | 1      | null                  | false | true   | DefaultMixedFleetHeuristic
        2     | true  | -1     | null                  | false | false  | DefaultMixedFleetHeuristic
        2     | true  | -1     | HubType.REPLENISH      | false | false  | DefaultMixedFleetHeuristic
        2     | false | 1      | HubType.TRANSSHIPMENT  | false | false  | HeterogeneousFleetHeuristic
        1     | false | 1      | null                  | true  | false  | HeterogeneousFleetHeuristic
    }

    def "Plans PDP without a mode switch and retains a valid shipment for the next vehicle type"() {
        given:
        def vrp = ordinary()
        vrp.addVehicle().setName('Small').setPriority(1).setCapacity([1] as float[]).setCount(1)
        vrp.addVehicle().setName('Big').setPriority(2).setCapacity([6] as float[]).setCount(1)
        shipment(vrp, 'S', 2)

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes*.vehicle*.name == ['Big']
        vrp.report.routes[0].events*.ID == ['D', '+S', '-S', 'D']
        vrp.report.errors.statistics.isEmpty()
    }

    def "Greedy fleet order does not reserve a later headed tour ahead of free orders"() {
        given:
        def vrp = ordinary()
        vrp.addVehicle().setName('First').setPriority(1).setCapacity([6] as float[]).setCount(1)
        vrp.addVehicle().setName('Second').setPriority(2).setCapacity([6] as float[]).setCount(1)
        vrp.addCustomer().setExternID('A').setDemand(1)
        vrp.addCustomer().setExternID('B').setDemand(1)
        vrp.parameters.setPredefinedSolutionString('{(A),[D|First](B)}')

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes.size() == 1
        vrp.report.routes[0].vehicle.name == 'First'
        vrp.report.routes[0].events*.ID == ['D', 'A', 'D']
        vrp.report.errors.statistics[InvalidReason.UNPLANNED.toString()] == 1
        vrp.report.errors.errorDescriptions.any { it.contains('B') && it.contains('UNPLANNED') }
    }

    def "A legacy PDP switch does not reinterpret independent VRPPD orders"() {
        given:
        def vrp = ordinary()
        vrp.parameters.setWithPDP(true)
        vrp.addVehicle().setName('V').setCapacity([6] as float[])
        vrp.addCustomer().setExternID('A').setDemand(1).setLoadType(LoadType.PICKUP)
        vrp.addCustomer().setExternID('B').setDemand(1).setLoadType(LoadType.DELIVERY)

        when:
        vrp.executeRoutePlanning()

        then:
        !vrp.parameters.isWithPDP()
        vrp.report.routes.collectMany { it.events }.findAll { it.siteType == SiteType.CUSTOMER }*.ID as Set == ['A', 'B'] as Set
    }

    def "Joint fleet planning accepts inferred transfers without preset heads"() {
        given:
        def vrp = ordinary()
        vrp.addVehicle().setName('V').setPriority(1).setCapacity([6] as float[]).setCount(1)
        vrp.addVehicle().setName('W').setPriority(2).setCapacity([6] as float[]).setCount(1)
        vrp.addHub().setExternID('H').setXlong(1).setHubType(HubType.TRANSSHIPMENT).setStorageCapacity([6] as float[])
        shipment(vrp, 'S', 2)
        vrp.parameters.setPredefinedSolutionString('{(+S,H),(H,-S)}')

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.model.hasFleet()
        vrp.report.routes*.vehicle*.name == ['V', 'W']
        def operations = vrp.report.routes.collectMany { it.events }.findAll { it.transferId != null }
        operations.size() == 2
        operations[0].transferId == operations[1].transferId
    }

    def "One type with one available unit reports leftover customers without INVALID tours"() {
        given:
        def vrp = ordinary()
        vrp.addVehicle().setName('V').setCapacity([6] as float[]).setCount(1)
        vrp.addCustomer().setExternID('A').setDemand(1)
        vrp.addCustomer().setExternID('B').setDemand(1)

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes.size() == 1
        vrp.report.routes[0].vehicle.name == 'V'
        vrp.report.errors.statistics[InvalidReason.UNPLANNED.toString()] == 1
    }

    def "Forced fleet planning binds route types and rejects unsupported optimizers before metric access"() {
        given:
        def vrp = ordinary()
        vrp.parameters.setForceHeterogeneousFleet(true)
        vrp.addVehicle().setName('V').setCapacity([6] as float[])
        vrp.addCustomer().setExternID('A').setDemand(1)
        vrp.addOptType(XFVRPOptTypes.RELOCATE)
        vrp.setMetric(new EucledianMetric() {
            @Override
            float[] getDistanceAndTime(Node from, Node to, Vehicle type) {
                throw new AssertionError('Metric read before compatibility check')
            }
        })

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains('heterogeneous fleet')
        vrp.report == null
    }

    def "Joint ordinary PDP initializes each shipment on an available suitable type"() {
        given:
        def vrp = ordinary()
        vrp.parameters.setForceHeterogeneousFleet(true)
        vrp.parameters.setRouteSplitting(true)
        vrp.addVehicle().setName('Small').setPriority(1).setCapacity([1] as float[]).setCount(1)
        vrp.addVehicle().setName('Big').setPriority(2).setCapacity([6] as float[]).setCount(1)
        vrp.addOptType(XFVRPOptTypes.NONE)
        shipment(vrp, 'A', 1)
        shipment(vrp, 'B', 2)

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.model.hasFleet()
        vrp.report.routes*.vehicle*.name == ['Small', 'Big']
        vrp.report.routes.collect { it.events*.ID } == [['D', '+A', '-A', 'D'], ['D', '+B', '-B', 'D']]
        vrp.report.errors.statistics.isEmpty()
    }

    def "Disables splitting for #reason even when the optimizer is splittable"() {
        given:
        def importer = new FlexiImporter()
        importer.getDepotData().setExternID('D')
        importer.getVehicleData().setName('V').setCapacity([6] as float[])
        importer.getCustomerData().setExternID('A').setDemand(1)
        if (hub) {
            importer.getHubData().setExternID('H').setHubType(HubType.TRANSSHIPMENT).setStorageCapacity([6] as float[])
        }
        def parameters = new XFVRPParameter()
        parameters.setRouteSplitting(true)
        parameters.setForceHeterogeneousFleet(force)
        def calls = []
        def optimizer = new XFVRPOptBase() {
            @Override
            protected Solution execute(Solution solution) {
                calls.add(solution)
                return solution
            }
        }
        optimizer.isSplittable = true
        optimizer.supportsHeterogeneousFleet = true
        def status = new StatusManager()
        def metric = new EucledianMetric()
        def input = new PreCheckService().readAndCheck(importer, parameters, metric, [optimizer], status)

        when:
        def result = new FleetOptimizationSelector().select(input, parameters).execute(input, metric, parameters, [optimizer], status)

        then:
        calls.size() == 1
        result[0].isValid()

        where:
        reason                     | hub   | force
        'transshipment input'      | true  | false
        'forced joint planning'    | false | true
    }

    def "Forced fleet planning records unsuitable ordinary shipments as unplanned"() {
        given:
        def vrp = ordinary()
        vrp.parameters.setForceHeterogeneousFleet(true)
        vrp.addVehicle().setName('V').setCapacity([1] as float[]).setCount(1)
        shipment(vrp, 'S', 2)

        when:
        vrp.executeRoutePlanning()

        then:
        vrp.report.routes.isEmpty()
        vrp.report.errors.statistics[InvalidReason.UNPLANNED.toString()] == 2
    }

    def "Rejects malformed shipments before metric access without requiring a PDP flag"() {
        given:
        def vrp = ordinary()
        vrp.addVehicle().setName('V').setCapacity([6, 6] as float[])
        vrp.addCustomer().setExternID('P').setShipID('S').setLoadType(LoadType.PICKUP).setDemand([1, 2] as float[])
        if (delivery != null) {
            vrp.addCustomer().setExternID('Z').setShipID('S').setLoadType(LoadType.DELIVERY).setDemand(delivery as float[])
        }

        when:
        vrp.executeRoutePlanning()

        then:
        def error = thrown(XFVRPException)
        error.type == XFVRPExceptionType.ILLEGAL_INPUT
        error.message.contains(reason)
        vrp.report == null

        where:
        delivery | reason
        null     | 'Incomplete shipment'
        [-1, -1] | 'Invalid quantities'
    }

    private static XFVRP ordinary() {
        def vrp = new XFVRP()
        vrp.setMetric(new EucledianMetric())
        vrp.addDepot().setExternID('D')
        return vrp
    }

    private static void shipment(XFVRP vrp, String id, int amount) {
        vrp.addCustomer().setExternID('+' + id).setShipID(id).setLoadType(LoadType.PICKUP).setDemand(amount).setXlong(1)
        vrp.addCustomer().setExternID('-' + id).setShipID(id).setLoadType(LoadType.DELIVERY).setDemand(-amount).setXlong(2)
    }
}
