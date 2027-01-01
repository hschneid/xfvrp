package instances

import groovy.transform.CompileStatic
import spock.lang.Ignore
import spock.lang.Specification
import xf.xfvrp.XFVRP
import xf.xfvrp.base.Node
import xf.xfvrp.base.NormalizeSolutionService
import xf.xfvrp.base.SiteType
import xf.xfvrp.base.XFVRPModel
import xf.xfvrp.base.monitor.StatusManager
import xf.xfvrp.opt.Solution
import xf.xfvrp.opt.XFVRPOptTypes
import xf.xfvrp.opt.construct.insert.XFPDPFirstBestInsert
import xf.xfvrp.opt.evaluation.EvaluationService
import xf.xfvrp.opt.improve.ils.XFILS
import xf.xfvrp.opt.improve.ils.XFPDPILS
import xf.xfvrp.opt.improve.ils.XFPDPRandomChangeService
import xf.xfvrp.opt.improve.routebased.move.XFPDPMoveSearchUtil
import xf.xfvrp.opt.improve.routebased.move.XFPDPMoveUtil
import xf.xfvrp.opt.improve.routebased.move.XFPDPSingleMove
import xf.xfvrp.opt.init.ModelBuilder
import xf.xfvrp.opt.init.precheck.PreCheckService
import xf.xfvrp.opt.init.solution.InitialSolutionBuilder

import java.nio.file.Path

class PDPTWBerILSProbe extends Specification {

    private static final Path INSTANCE = Path.of('src/test/resources/pdptw/sartori/100/ber-n100-7.txt')
    private static final int TARGET_ROUTES = 7
    private static final List<String> REFERENCE = [
            '31 18 81 68 5 28 78 55 9 59 6 56',
            '17 38 67 88 7 3 32 57 82 41 53 29 91 79 11 61',
            '16 66 4 14 64 54 33 21 83 39 89 15 71 65 43 30 93 80',
            '35 8 85 58 12 36 86 42 62 92 45 1 95 40 90 51',
            '26 22 72 47 97 76 2 10 60 52 48 37 98 87 44 94',
            '49 20 99 23 70 73 13 27 77 63',
            '46 25 24 74 96 75 50 19 100 34 84 69'
    ].asImmutable()

    def "ber-n100-7 reference seed is feasible and costs 1935 on seven routes"() {
        given:
        def vrp = PDPTW.build(INSTANCE, TARGET_ROUTES)
        vrp.clearOptTypes()
        vrp.parameters.setPredefinedSolutionString('{' + REFERENCE.collect { '(' + it.replace(' ', ',') + ')' }.join(',') + '}')

        when:
        vrp.executeRoutePlanning()
        def report = vrp.report

        then:
        report.summary.cost == 1935
        report.summary.nbrOfUsedVehicles == TARGET_ROUTES
        report.errors.statistics.isEmpty()
        report.summary.delay == 0
        report.summary.overloads.every { it == 0 }
        PDPTW.verifyRoutes(report, (1..100)*.toString())
    }

    //@IgnoreIf({ env.XFVRP_PDPTW_DIAGNOSTICS != '1' })
    def "compare PDP-ILS perturbations on ber-n100-7"() {
        given:
        // Compare perturbations on complete plans; the reference route count is not a hard availability limit.
        XFVRP vrp = PDPTW.build(INSTANCE, Integer.MAX_VALUE)
        vrp.parameters.setNbrOfILSLoops(100)
        vrp.parameters.setPDPShawRemovalEnabled(shaw)
        vrp.addOptType(XFVRPOptTypes.PDP_ILS)

        when:
        long start = System.nanoTime()
        vrp.executeRoutePlanning()
        double seconds = (System.nanoTime() - start) / 1e9
        def report = vrp.report

        then:
        report.errors.statistics.isEmpty()
        report.summary.delay == 0
        report.summary.overloads.every { it == 0 }
        PDPTW.verifyRoutes(report, (1..100)*.toString())
        println String.format(Locale.ROOT, '%s: %.0f min, %d routes, %.2f s',
                shaw ? 'Shaw removal' : 'Random relocation', report.summary.cost, report.summary.nbrOfUsedVehicles, seconds)

        where:
        shaw << [false, true]
    }

    @Ignore
    def "trace ber-n100-7 ILS from construction and from the reference seed"() {
        given:
        def status = new StatusManager()
        def model = buildModel(status)
        model.parameter.setNbrOfILSLoops(100)
        status.setStartTime()
        def cold = new InitialSolutionBuilder().build(model, status, null)
        cold = new XFPDPFirstBestInsert().execute(cold, model, status)
        cold = new XFPDPSingleMove().execute(cold, model, status)
        def reference = referenceSeed(model)
        int loops = model.parameter.ILSLoops

        when:
        println "Before ILS: ${score(cold)}"
        def standard = new XFPDPILS().execute(cold.copy(), model, status)
        def repeat = new XFPDPILS().execute(cold.copy(), model, status)
        println "Default ILS, two runs: ${score(standard)}, ${score(repeat)}"

        def defaultTrace = new TracedILS(1234, 5)
        def tracedDefault = defaultTrace.execute(cold.copy(), model, status)
        defaultTrace.printResults('Construction, seed 1234, up to 5 moves', tracedDefault, standard, reference)
        for (long seed : [1L, 2L, 3L, 4L, 5L]) {
            def trace = new TracedILS(seed, 5)
            def result = trace.execute(cold.copy(), model, status)
            trace.printResults("Construction, seed ${seed}, up to 5 moves", result, standard, reference)
            assert trace.steps.size() == loops
        }

        for (def origin : [standard, reference]) {
            def descent = new XFPDPSingleMove().execute(origin.copy(), model, status)
            println "Unperturbed local search from ${score(origin)}: ${score(descent)}; same routes=${key(origin) == key(descent)}"
            for (long seed : [1234L, 1L, 2L, 3L, 4L, 5L]) {
                def trace = new TracedILS(seed, 1)
                def result = trace.execute(origin.copy(), model, status)
                trace.printResults("From ${score(origin)}, seed ${seed}, up to 1 move", result, standard, reference)
                assert trace.steps.size() == loops
            }
            scanSingleRelocations(origin, standard, reference, status)
        }

        then:
        key(standard) == key(repeat)
        key(standard) == key(tracedDefault)
        defaultTrace.steps.size() == loops
    }

    private static XFVRPModel buildModel(StatusManager status) {
        // Reuse the instance loader without changing the existing benchmark or its filter.
        XFVRP vrp = PDPTW.build(INSTANCE, TARGET_ROUTES)
        def importer = vrp.importer
        importer.finishImport()
        def vehicles = importer.vehicles
        def nodes = new PreCheckService().selectForVehicle(importer.getNodes(vehicles, status), vehicles[0], true, false)
        return new ModelBuilder().build(nodes, importer.compartmentTypes, vehicles[0], vrp.metric, vrp.parameters, status, null)
    }

    private static Solution referenceSeed(XFVRPModel model) {
        def nodesById = model.nodes.collectEntries { [(it.externID): it] }
        def solution = new Solution(model)
        for (String visits : REFERENCE) {
            def ids = ['0'] + visits.split(' ').toList() + ['0']
            solution.addRoute(ids.collect { nodesById[it] } as Node[])
        }
        return NormalizeSolutionService.normalizeRoute(solution)
    }

    private static List<String> key(Solution solution) {
        return solution.routes.findAll { it.length > 2 }.collect { route ->
            route.findAll { it.siteType == SiteType.CUSTOMER }*.externID.join(' ')
        }.sort()
    }

    private static String score(Solution solution) {
        def q = new EvaluationService().check(solution)
        return "${q.cost}/${key(solution).size()} (penalty ${q.penalty})"
    }

    private static class TracedILS extends XFILS {
        final List<Map> steps = []

        TracedILS(long seed, int variations) {
            optArr = [new XFPDPSingleMove()] as XFPDPSingleMove[]
            optPropArr = [1d] as double[]
            def perturbation = new XFPDPRandomChangeService()
            perturbation.random.setSeed(seed)
            perturbation.NBR_OF_VARIATIONS = variations
            randomChangeService = { Solution candidate ->
                def before = key(candidate)
                def incumbent = check(candidate)
                def changed = perturbation.change(candidate)
                steps << [changed: before != key(changed), incumbent: incumbent.fitness]
                return changed
            }
        }

        @Override
        protected Solution localSearch(Solution solution) {
            def result = super.localSearch(solution)
            def quality = check(result)
            def step = steps.last()
            step.routes = key(result)
            step.cost = quality.cost
            step.accepted = quality.fitness < step.incumbent
            return result
        }

        void printResults(String label, Solution result, Solution standard, Solution reference) {
            def nontrivial = steps.findAll { it.changed }
            def costs = nontrivial*.cost
            println "${label}: ${score(result)}; changes=${nontrivial.size()}/${steps.size()}, " +
                    "accepted=${steps.count { it.accepted }}, candidate plans=${nontrivial*.routes.toSet().size()}, " +
                    "candidate costs=${costs.min()}..${costs.max()}, " +
                    "exact default/reference=${nontrivial.count { it.routes == key(standard) }}/${nontrivial.count { it.routes == key(reference) }}"
        }
    }

    private static void scanSingleRelocations(Solution origin, Solution standard, Solution reference, StatusManager status) {
        def evaluator = new EvaluationService()
        float startCost = evaluator.check(origin).cost
        def startKey = key(origin)
        def feasible = [:]
        eachSingleRelocation(origin) { Solution neighbor, int src, int dst, String move ->
            def quality = evaluator.check(neighbor)
            if (quality.penalty == 0) {
                def routeKey = key(neighbor)
                if (routeKey != startKey && !feasible.containsKey(routeKey)) {
                    feasible[routeKey] = [solution: neighbor, cost: quality.cost, move: move,
                                          overhangBlocked: src != dst && !origin.overhangRoutes[src] && origin.overhangRoutes[dst]]
                }
            }
        }

        def improving = feasible.findAll { routes, proposal -> proposal.cost < startCost }
        def proposals = new ArrayDeque<float[]>()
        XFPDPMoveSearchUtil.search(origin, proposals)
        def productionKeys = proposals.collect { move ->
            def candidate = origin.copy()
            XFPDPMoveUtil.change(candidate, move)
            key(candidate)
        }.toSet()
        def best = feasible.entrySet().min { it.value.cost }
        def destinations = feasible.collectEntries { routes, proposal ->
            def neighbor = proposal.solution.copy() as Solution
            NormalizeSolutionService.finishOptimization(neighbor)
            def result = new XFPDPSingleMove().execute(neighbor, origin.model, status)
            [(routes): [routes: key(result), cost: evaluator.check(result).cost]]
        }
        def outcomes = destinations.values()
        println "All distinct feasible one-pair relocations from ${score(origin)}: ${feasible.size()}, " +
                "improving/equal=${improving.size()}/${feasible.values().count { it.cost == startCost }}, " +
                "same fleet improving=${improving.keySet().count { it.size() == startKey.size() }}, " +
                "improving moves present in production queue=${improving.keySet().count { productionKeys.contains(it) }}, " +
                "overhang blocked=${improving.values().count { it.overhangBlocked }}"
        if (best != null) {
            println "  Best neighbor: ${best.value.cost}/${best.key.size()} (${best.value.move}, " +
                    "overhang blocked=${best.value.overhangBlocked}); after local search ${destinations[best.key].cost}/${destinations[best.key].routes.size()}"
        }
        println "  After local search: ${outcomes*.routes.toSet().size()} plans, cost=${outcomes*.cost.min()}..${outcomes*.cost.max()}, " +
                "exact default/reference=${outcomes.count { it.routes == key(standard) }}/${outcomes.count { it.routes == key(reference) }}"
    }

    // Enumerate on the shortened route, without the production search's gap or gain filters.
    @CompileStatic
    private static void eachSingleRelocation(Solution origin, Closure<?> visit) {
        Node[][] routes = origin.routes
        for (int src = 0; src < routes.length; src++) {
            List<Node> source = Arrays.asList(routes[src])
            for (Node pickup : source) {
                if (pickup.siteType != SiteType.CUSTOMER || pickup.demand[0] <= 0) continue
                Node delivery = source.find { Node node -> node.shipmentIdx == pickup.shipmentIdx && node.demand[0] < 0 }
                assert delivery != null
                List<Node> removed = source.findAll { Node node -> node != pickup && node != delivery }
                for (int dst = 0; dst < routes.length; dst++) {
                    List<Node> target = src == dst ? removed : Arrays.asList(routes[dst])
                    for (int p = 1; p < target.size(); p++) {
                        for (int d = p + 1; d <= target.size(); d++) {
                            List<Node> inserted = new ArrayList<>(target)
                            inserted.add(p, pickup)
                            inserted.add(d, delivery)
                            Solution candidate = origin.copy()
                            if (src != dst) candidate.setRoute(src, removed.toArray(new Node[0]))
                            candidate.setRoute(dst, inserted.toArray(new Node[0]))
                            visit.call(candidate, src, dst, "${pickup.externID}/${delivery.externID}: route ${src + 1}->${dst + 1}, positions ${p}/${d}".toString())
                        }
                    }
                }
            }
        }
    }
}
