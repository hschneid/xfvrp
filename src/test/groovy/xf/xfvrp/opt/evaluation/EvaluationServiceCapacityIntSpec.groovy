package xf.xfvrp.opt.evaluation

import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.LoadType
import xf.xfvrp.base.compartment.CompartmentType
import xf.xfvrp.base.metric.Metrics
import xf.xfvrp.opt.XFVRPOptTypes

class EvaluationServiceCapacityIntSpec extends Specification {

	def "Check capacities with different compartment types - all fit on 1 truck"() {
		XFVRP vrp = build()
		vrp.addVehicle().setName('V').setCapacity([3, 2, 3] as float[])
		vrp.addCompartment(CompartmentType.DELIVERY)
		vrp.addCompartment(CompartmentType.PICKUP)
		vrp.addCompartment(CompartmentType.MIXED)

		vrp.addDepot().setExternID('nD')
		vrp.addCustomer().setExternID('n1').setXlong(100).setYlat(100).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)
		// Pickup of 1. compartment will be ignored
		vrp.addCustomer().setExternID('n2').setXlong(101).setYlat(101).setDemand([1,1,1] as float[]).setLoadType(LoadType.PICKUP)
		vrp.addCustomer().setExternID('n3').setXlong(102).setYlat(102).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)
		// Pickup of 1. compartment will be ignored
		vrp.addCustomer().setExternID('n4').setXlong(103).setYlat(103).setDemand([1,1,1] as float[]).setLoadType(LoadType.PICKUP)
		vrp.addCustomer().setExternID('n5').setXlong(104).setYlat(104).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)

		when:
		vrp.executeRoutePlanning()
		def result = vrp.getReport()

		then:
		result.routes.size() == 1
		result.routes[0].vehicle.name == 'V'
	}

	def "Check capacities - more routes because of overloads"() {
		XFVRP vrp = build()
		vrp.addVehicle().setName('V').setCapacity([2, 1, 2] as float[])
		vrp.addCompartment(CompartmentType.DELIVERY)
		vrp.addCompartment(CompartmentType.PICKUP)
		vrp.addCompartment(CompartmentType.MIXED)

		vrp.addDepot().setExternID('nD')
		vrp.addCustomer().setExternID('n1').setXlong(100).setYlat(100).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)
		vrp.addCustomer().setExternID('n2').setXlong(101).setYlat(101).setDemand([0,1,1] as float[]).setLoadType(LoadType.PICKUP)
		vrp.addCustomer().setExternID('n3').setXlong(102).setYlat(102).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)
		vrp.addCustomer().setExternID('n4').setXlong(103).setYlat(103).setDemand([0,1,1] as float[]).setLoadType(LoadType.PICKUP)
		vrp.addCustomer().setExternID('n5').setXlong(104).setYlat(104).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)

		when:
		vrp.executeRoutePlanning()
		def result = vrp.getReport()

		then:
		result.routes.size() == 2
		result.routes[0].vehicle.name == 'V'
		result.routes[1].vehicle.name == 'V'
		result.routes.count {r -> r.events.size() == 5} == 1
		result.routes.count {r -> r.events.size() == 4} == 1
	}

	def "No given compartments, detect compartments automatically"() {
		XFVRP vrp = build()
		vrp.addVehicle().setName('V').setCapacity([3, 2, 3] as float[])

		vrp.addDepot().setExternID('nD')
		vrp.addCustomer().setExternID('n1').setXlong(100).setYlat(100).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)
		vrp.addCustomer().setExternID('n2').setXlong(101).setYlat(101).setDemand([0,1,1] as float[]).setLoadType(LoadType.PICKUP)
		vrp.addCustomer().setExternID('n3').setXlong(102).setYlat(102).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)
		vrp.addCustomer().setExternID('n4').setXlong(103).setYlat(103).setDemand([0,1,1] as float[]).setLoadType(LoadType.PICKUP)
		vrp.addCustomer().setExternID('n5').setXlong(104).setYlat(104).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)

		when:
		vrp.executeRoutePlanning()
		def result = vrp.getReport()

		then:
		result.routes.size() == 1
		result.routes[0].vehicle.name == 'V'
	}

	def "Not all compartments are given, detect missing compartments automatically"() {
		XFVRP vrp = build()
		vrp.addCompartment(CompartmentType.DELIVERY)
		vrp.addVehicle().setName('V').setCapacity([3, 2, 3] as float[])

		vrp.addDepot().setExternID('nD')
		vrp.addCustomer().setExternID('n1').setXlong(100).setYlat(100).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)
		vrp.addCustomer().setExternID('n2').setXlong(101).setYlat(101).setDemand([0,1,1] as float[]).setLoadType(LoadType.PICKUP)
		vrp.addCustomer().setExternID('n3').setXlong(102).setYlat(102).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)
		vrp.addCustomer().setExternID('n4').setXlong(103).setYlat(103).setDemand([0,1,1] as float[]).setLoadType(LoadType.PICKUP)
		vrp.addCustomer().setExternID('n5').setXlong(104).setYlat(104).setDemand([1,0,1] as float[]).setLoadType(LoadType.DELIVERY)

		when:
		vrp.executeRoutePlanning()
		def result = vrp.getReport()

		then:
		result.routes.size() == 1
		result.routes[0].vehicle.name == 'V'
	}

	XFVRP build() {
		XFVRP vrp = new XFVRP()
		vrp.setMetric(Metrics.EUCLEDIAN.get())
		vrp.addOptType(XFVRPOptTypes.RELOCATE)
		return vrp
	}
}
