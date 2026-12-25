package xf.xfvrp.opt.improve.ils;

import xf.xfvrp.base.LoadType;
import xf.xfvrp.base.Node;
import xf.xfvrp.base.XFVRPModel;

import java.util.Arrays;
import java.util.DoubleSummaryStatistics;
import java.util.List;
import java.util.stream.DoubleStream;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 * <p>
 * PDP shipment relatedness with instance-normalized components and no route-membership term.
 */
final class XFPDPShawRelatedness {

    private static final double DISTANCE_WEIGHT = 1;
    private static final double TIME_WINDOW_WEIGHT = 1;
    private static final double DEMAND_WEIGHT = 1;

    private final XFVRPModel model;
    private final double distanceScale;
    private final double timeScale;
    private final double[] demandScales;
    private final long varyingCompartments;

    XFPDPShawRelatedness(XFVRPModel model) {
        this.model = model;
        Node[] customers = model.getCustomerNodes();
        List<Node> pickups = Arrays.stream(customers).filter(n -> n.getLoadType() == LoadType.PICKUP).toList();
        List<Node> deliveries = Arrays.stream(customers).filter(n -> n.getLoadType() == LoadType.DELIVERY).toList();

        // The sum of the two maxima bounds the sum of the endpoint differences.
        distanceScale = maxDistance(pickups) + maxDistance(deliveries);
        timeScale = range(pickups.stream().mapToDouble(XFPDPShawRelatedness::windowMidpoint))
                + range(deliveries.stream().mapToDouble(XFPDPShawRelatedness::windowMidpoint));
        demandScales = new double[model.getVehicle().getCapacity().length];
        for (int i = 0; i < demandScales.length; i++) {
            int compartment = i;
            demandScales[i] = range(pickups.stream().mapToDouble(n -> n.getDemand()[compartment]));
        }
        varyingCompartments = Arrays.stream(demandScales).filter(scale -> scale > 0).count();
    }

    XFVRPModel getModel() {
        return model;
    }

    double score(Node pickupA, Node deliveryA, Node pickupB, Node deliveryB) {
        return DISTANCE_WEIGHT * distance(pickupA, deliveryA, pickupB, deliveryB)
                + TIME_WINDOW_WEIGHT * time(pickupA, deliveryA, pickupB, deliveryB)
                + DEMAND_WEIGHT * demand(pickupA, pickupB);
    }

    double distance(Node pickupA, Node deliveryA, Node pickupB, Node deliveryB) {
        return normalize(symmetricDistance(pickupA, pickupB) + symmetricDistance(deliveryA, deliveryB), distanceScale);
    }

    double time(Node pickupA, Node deliveryA, Node pickupB, Node deliveryB) {
        return normalize(windowDifference(pickupA, pickupB) + windowDifference(deliveryA, deliveryB), timeScale);
    }

    double demand(Node pickupA, Node pickupB) {
        if (varyingCompartments == 0) return 0;
        float[] a = pickupA.getDemand();
        float[] b = pickupB.getDemand();
        double sum = 0;
        for (int i = 0; i < demandScales.length; i++) {
            if (demandScales[i] > 0) sum += normalize(Math.abs((double) a[i] - b[i]), demandScales[i]);
        }
        return sum / varyingCompartments;
    }

    private double maxDistance(List<Node> nodes) {
        double max = 0;
        for (int i = 0; i < nodes.size(); i++) {
            for (int j = i + 1; j < nodes.size(); j++) {
                double distance = symmetricDistance(nodes.get(i), nodes.get(j));
                if (Double.isFinite(distance)) max = Math.max(max, distance);
            }
        }
        return max;
    }

    private double symmetricDistance(Node a, Node b) {
        return 0.5 * ((double) model.getDistance(a, b) + model.getDistance(b, a));
    }

    private static double windowMidpoint(Node node) {
        float[] window = node.getTimeWindow(0);
        // The importer uses Integer.MAX_VALUE for an open-ended time window.
        return window[1] < Integer.MAX_VALUE ? 0.5 * ((double) window[0] + window[1]) : Double.NaN;
    }

    private static double windowDifference(Node a, Node b) {
        double difference = Math.abs(windowMidpoint(a) - windowMidpoint(b));
        return Double.isFinite(difference) ? difference : 0;
    }

    private static double range(DoubleStream values) {
        DoubleSummaryStatistics stats = values.filter(Double::isFinite).summaryStatistics();
        return stats.getCount() == 0 ? 0 : stats.getMax() - stats.getMin();
    }

    private static double normalize(double difference, double scale) {
        if (!Double.isFinite(difference)) return 1;
        return scale > 0 ? Math.clamp(difference / scale, 0, 1) : 0;
    }
}
