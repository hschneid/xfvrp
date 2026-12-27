package xf.xfvrp.opt.improve.routebased.move;

import xf.xfvrp.base.HubType;
import xf.xfvrp.base.LoadType;
import xf.xfvrp.base.Node;
import xf.xfvrp.base.SiteType;
import xf.xfvrp.base.exception.XFVRPException;
import xf.xfvrp.base.exception.XFVRPExceptionType;
import xf.xfvrp.opt.Solution;

import java.util.Arrays;
import java.util.Objects;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 * <p>
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
public class XFPDPMoveUtil {

    private static final Node[][] NO_CHANGES = new Node[0][];

    public static Node[][] change(Solution solution, float[] val) throws XFVRPException {
        int srcRouteIdx = (int) val[1];
        int dstRouteIdx = (int) val[2];
        int srcPickPos = (int) val[3];
        int srcDeliPos = (int) val[4];
        int dstPickPos = (int) val[5];
        int dstDeliPos = (int) val[6];

        return move(
                solution,
                srcRouteIdx,
                dstRouteIdx,
                srcPickPos,
                srcDeliPos,
                dstPickPos,
                dstDeliPos
        );
    }

    /**
     * Replaces the transport of an already routed PDP shipment with a direct route segment
     * or one handoff. The move contains, in order:
     * {@code [srcPickRouteIdx, dstPickRouteIdx, dstDeliRouteIdx, srcPickPos, dstPickPos,
     * dstDeliPos, dstPickHubPos, dstDeliHubPos, hubIdx]}.
     * Destination gaps refer to the original arrays. Hub fields are ignored when both targets
     * are the same route. The shipment's existing chain is assumed valid; neither evaluation
     * nor normalization is performed here.
     *
     * @param work reusable scratch space that also maps each returned array to its route index
     * @return the original arrays of just the changed routes, in ascending slot order, for structural undo
     * @throws IllegalArgumentException if the move refers to invalid slots, stops or gaps
     */
    public static Node[][] fullShipmentMove(Solution solution, float[] values, FullShipmentMoveWorkspace work) {
        work.changedCount = 0;
        try {
            readFullShipmentMove(solution, values, work);
            var key = collectShipment(solution, work);
            var changed = prepareRoutes(solution.getRoutes(), key, work);
            return applyEdits(solution, changed, work);
        } finally {
            work.clear();
        }
    }

    private static void readFullShipmentMove(Solution solution, float[] values, FullShipmentMoveWorkspace work) {
        if (values == null || values.length != 9) {
            throw new IllegalArgumentException("A full PDP shipment move requires nine fields.");
        }
        var model = solution.getModel();
        if (!model.getParameter().isWithPDP()) {
            throw new IllegalArgumentException("A full shipment move requires a pickup-and-delivery model.");
        }
        var routes = solution.getRoutes();
        work.srcRoute = index(values[0], 0, routes.length, "srcPickRouteIdx");
        work.pickRoute = index(values[1], 0, routes.length, "dstPickRouteIdx");
        work.deliRoute = index(values[2], 0, routes.length, "dstDeliRouteIdx");
        var source = routeAt(routes, work.srcRoute);
        work.pickup = source[index(values[3], 1, source.length - 1, "srcPickPos")];
        var pickup = work.pickup;
        if (pickup.getSiteType() != SiteType.CUSTOMER || pickup.getLoadType() != LoadType.PICKUP
                || pickup.getShipmentIdx() < 0) {
            throw new IllegalArgumentException("srcPickPos must identify a customer pickup of a shipment.");
        }

        var pickTarget = routeAt(routes, work.pickRoute);
        var deliTarget = routeAt(routes, work.deliRoute);
        work.pickPos = index(values[4], 1, pickTarget.length, "dstPickPos");
        work.deliPos = index(values[5], 1, deliTarget.length, "dstDeliPos");
        if (work.pickRoute == work.deliRoute) {
            if (work.pickPos > work.deliPos) {
                throw invalidStopOrder();
            }
            return;
        }

        work.pickHubPos = index(values[6], 1, pickTarget.length, "dstPickHubPos");
        work.deliHubPos = index(values[7], 1, deliTarget.length, "dstDeliHubPos");
        work.hub = model.getNodes()[index(values[8], 0, model.getNbrOfNodes(), "hubIdx")];
        if (work.hub.getHubType() != HubType.TRANSSHIPMENT) {
            throw new IllegalArgumentException("hubIdx must identify a transshipment hub.");
        }
        if (work.pickPos > work.pickHubPos || work.deliHubPos > work.deliPos) {
            throw invalidStopOrder();
        }
    }

    private static int index(float value, int start, int end, String name) {
        var idx = (int) value;
        if (idx != value || idx < start || idx >= end) {
            throw new IllegalArgumentException("Invalid " + name + ": " + value);
        }
        return idx;
    }

    private static Node[] routeAt(Node[][] routes, int idx) {
        var route = routes[idx];
        if (route == null || route.length < 2) {
            throw new IllegalArgumentException("Route slot " + idx + " does not contain a route or depot template.");
        }
        return route;
    }

    private static IllegalArgumentException invalidStopOrder() {
        return new IllegalArgumentException("A shipment must be loaded before it is unloaded on its route.");
    }

    /** Collects removal positions and validates the insertion segments in the same route pass. */
    private static String collectShipment(Solution solution, FullShipmentMoveWorkspace work) {
        String key = null;
        if (work.hub != null) {
            key = "move:" + work.pickup.getShipmentIdx() + ":" + work.hub.getIdx();
        }

        if (solution.hasTransfers()) {
            if (collectCoupledRoutes(solution, key, work)) {
                key = nextTransferId(solution, key);
            }
        } else {
            collectDirectRoutes(solution.getRoutes(), work);
        }
        if (work.delivery == null) {
            throw new IllegalArgumentException("The selected shipment does not have a routed customer delivery.");
        }
        return key;
    }

    /** Visits only the source and two targets in an uncoupled plan, in slot order. */
    private static void collectDirectRoutes(Node[][] routes, FullShipmentMoveWorkspace work) {
        var slot = Math.min(work.srcRoute, Math.min(work.pickRoute, work.deliRoute));
        while (slot < routes.length) {
            collectRoute(routes[slot], slot, slot == work.srcRoute, null, work);
            var next = routes.length;
            if (work.srcRoute > slot) {
                next = work.srcRoute;
            }
            if (work.pickRoute > slot) {
                next = Math.min(next, work.pickRoute);
            }
            if (work.deliRoute > slot) {
                next = Math.min(next, work.deliRoute);
            }
            slot = next;
        }
    }

    /** Uses the existing transfer flags to skip unrelated routes when locating the old chain. */
    private static boolean collectCoupledRoutes(Solution solution, String key, FullShipmentMoveWorkspace work) {
        var routes = solution.getRoutes();
        var collision = false;
        for (int slot = 0; slot < routes.length; slot++) {
            var hasTransfer = solution.hasTransfers(slot);
            var scanShipment = slot == work.srcRoute || hasTransfer;
            if (!scanShipment && !work.isTarget(slot)) {
                continue;
            }
            String checkKey = null;
            if (hasTransfer && !collision) {
                checkKey = key;
            }
            if (collectRoute(routes[slot], slot, scanShipment, checkKey, work)) {
                collision = true;
            }
        }
        return collision;
    }

    private static boolean collectRoute(Node[] route, int slot, boolean scanShipment, String key, FullShipmentMoveWorkspace work) {
        var target = work.isTarget(slot);
        var end = route.length - 1;
        var segmentStart = end;
        var segmentEnd = end;
        if (target) {
            if (work.hub == null) {
                segmentStart = work.pickPos;
                segmentEnd = work.deliPos;
            } else {
                segmentStart = 1;
            }
        }
        var from = segmentStart;
        var to = segmentEnd;
        if (scanShipment) {
            from = 1;
            to = end;
        }
        var removedBefore = work.removalCount;
        var ship = work.pickup.getShipmentIdx();
        var collision = false;
        for (int i = from; i < to; i++) {
            var node = route[i];
            if (i >= segmentStart && i < segmentEnd && (node.isReplenishHub() || node.getSiteType() == SiteType.DEPOT)) {
                throw new IllegalArgumentException("A PDP shipment cannot be moved through an interior depot or replenish stop.");
            }
            if (scanShipment && node.getShipmentIdx() == ship && node.isServiceStop()) {
                work.addRemoval(i);
                if (node.getSiteType() == SiteType.CUSTOMER && node.getLoadType() == LoadType.DELIVERY) {
                    work.delivery = node;
                }
            }
            if (key != null && key.equals(node.getTransferId())) {
                collision = true;
                key = null;
            }
        }
        if (target || work.removalCount != removedBefore) {
            work.addSlot(slot);
        }
        return collision;
    }

    /** Only probes alternative IDs on collision; the common case needs no set or second scan. */
    private static String nextTransferId(Solution solution, String key) {
        for (int suffix = 1; ; suffix++) {
            var candidate = key + ":" + suffix;
            if (!hasTransferId(solution, candidate)) {
                return candidate;
            }
        }
    }

    private static boolean hasTransferId(Solution solution, String id) {
        var routes = solution.getRoutes();
        for (int i = 0; i < routes.length; i++) {
            if (solution.hasTransfers(i)) {
                for (var node : routes[i]) {
                    if (id.equals(node.getTransferId())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Prepares all replacements before writing any route, including customerless mainlines. */
    private static int prepareRoutes(Node[][] routes, String key, FullShipmentMoveWorkspace work) {
        var pickUnload = work.delivery;
        var pickUnloadPos = work.deliPos;
        Node deliLoad = null;
        if (work.hub != null) {
            pickUnload = work.hub.createTransferOperation(key, work.delivery);
            pickUnloadPos = work.pickHubPos;
            deliLoad = work.hub.createTransferOperation(key, work.pickup);
        }
        var changed = 0;
        var from = 0;
        for (int i = 0; i < work.slotCount; i++) {
            var slot = work.slots[2 * i];
            var to = work.slots[2 * i + 1];
            var original = routes[slot];
            Node[] replacement;
            if (slot == work.pickRoute) {
                replacement = replaceStops(original, work.removals, from, to, work.pickPos, pickUnloadPos, work.pickup, pickUnload);
            } else if (slot == work.deliRoute) {
                replacement = replaceStops(original, work.removals, from, to, work.deliHubPos, work.deliPos, deliLoad, work.delivery);
            } else {
                replacement = replaceStops(original, work.removals, from, to, original.length, original.length, null, null);
            }
            if (!Arrays.equals(original, replacement)) {
                work.replacements[i] = replacement;
                changed++;
            }
            from = to;
        }
        return changed;
    }

    /** Copies runs of unchanged stops between the sorted insertions and removals on the original array. */
    private static Node[] replaceStops(Node[] original, int[] removed, int from, int to, int loadPos, int unloadPos,
                                       Node load, Node unload) {
        if (from == to) {
            return insertPair(original, load, unload, loadPos, unloadPos);
        }
        var length = original.length - (to - from);
        if (load != null) {
            length += 2;
        } else if (to - from == 2) {
            return remove(original, removed[from], removed[from + 1]);
        }
        var replacement = new Node[length];
        var in = 0;
        var out = 0;
        while (from < to || loadPos < original.length || unloadPos < original.length) {
            var next = Math.min(loadPos, unloadPos);
            if (from < to) {
                next = Math.min(next, removed[from]);
            }
            if (next > in) {
                var count = next - in;
                System.arraycopy(original, in, replacement, out, count);
                out += count;
            }
            if (next == loadPos) {
                replacement[out++] = load;
                loadPos = original.length;
            }
            if (next == unloadPos) {
                replacement[out++] = unload;
                unloadPos = original.length;
            }
            in = next;
            if (from < to && next == removed[from]) {
                in++;
                from++;
            }
        }
        System.arraycopy(original, in, replacement, out, original.length - in);
        return replacement;
    }

    private static Node[][] applyEdits(Solution solution, int changed, FullShipmentMoveWorkspace work) {
        if (changed == 0) {
            return NO_CHANGES;
        }
        var oldRoutes = new Node[changed][];
        var next = 0;
        for (int i = 0; i < work.slotCount; i++) {
            var replacement = work.replacements[i];
            if (replacement != null) {
                var slot = work.slots[2 * i];
                // The removal ranges are no longer needed; reuse the prefix for undo slots.
                work.slots[next] = slot;
                oldRoutes[next++] = solution.getRoutes()[slot];
                solution.setRoute(slot, replacement);
            }
        }
        work.changedCount = next;
        return oldRoutes;
    }

    /** Reusable scratch space for one search thread. It holds no route arrays between calls. */
    public static final class FullShipmentMoveWorkspace {
        private int srcRoute, pickRoute, deliRoute, pickPos, deliPos, pickHubPos, deliHubPos;
        private Node pickup, delivery, hub;
        // Each pair stores the slot index and the end of its range in the removal buffer.
        private int[] slots = new int[8];
        private int[] removals = new int[8];
        private Node[][] replacements = new Node[4][];
        private int slotCount, removalCount, changedCount;

        /** Returns the route index for an old array from the last move, valid until the next use of this workspace. */
        public int getChangedRouteIndex(int index) {
            return slots[Objects.checkIndex(index, changedCount)];
        }

        private boolean isTarget(int slot) {
            return slot == pickRoute || slot == deliRoute;
        }

        private void addRemoval(int pos) {
            if (removalCount == removals.length) {
                removals = Arrays.copyOf(removals, removals.length * 2);
            }
            removals[removalCount++] = pos;
        }

        private void addSlot(int slot) {
            if (slotCount == replacements.length) {
                slots = Arrays.copyOf(slots, slots.length * 2);
                replacements = Arrays.copyOf(replacements, replacements.length * 2);
            }
            slots[2 * slotCount] = slot;
            slots[2 * slotCount + 1] = removalCount;
            slotCount++;
        }

        private void clear() {
            Arrays.fill(replacements, 0, slotCount, null);
            slotCount = 0;
            removalCount = 0;
            pickup = null;
            delivery = null;
            hub = null;
        }
    }

    private static Node[][] move(Solution solution, int srcRouteIdx, int dstRouteIdx, int srcPickPos, int srcDeliPos, int dstPickPos, int dstDeliPos) {
        if (srcDeliPos < srcPickPos || dstDeliPos < dstPickPos)
            throw new XFVRPException(XFVRPExceptionType.ILLEGAL_ARGUMENT,
                    String.format("Delivery is before pickup (%d %d %d %d)", srcPickPos, srcDeliPos, dstPickPos, dstDeliPos)
            );
        if (srcPickPos == 0 || srcDeliPos == 0 || dstPickPos == 0 || dstDeliPos == 0) {
            throw new XFVRPException(XFVRPExceptionType.ILLEGAL_ARGUMENT,
                    String.format("Cannot have src or dst on first node of route (%d %d %d %d)", srcPickPos, srcDeliPos, dstPickPos, dstDeliPos)
            );
        }

        Node[] srcRoute = solution.getRoutes()[srcRouteIdx];
        Node[] dstRoute = solution.getRoutes()[dstRouteIdx];

        if (srcRouteIdx != dstRouteIdx) {
            solution.setRoute(srcRouteIdx, remove(srcRoute, srcPickPos, srcDeliPos));
            solution.setRoute(dstRouteIdx, insertPair(dstRoute, srcRoute[srcPickPos], srcRoute[srcDeliPos], dstPickPos, dstDeliPos));

            return new Node[][]{
                    srcRoute,
                    dstRoute
            };
        } else {
            solution.setRoute(srcRouteIdx, moveIntraRoute(srcRoute, srcRoute[srcPickPos], srcRoute[srcDeliPos], dstPickPos, dstDeliPos));

            return new Node[][]{
                    srcRoute,
            };
        }
    }

    /**
     * Removes 2 nodes at posA and posB
     */
    private static Node[] remove(Node[] orig, int posA, int posB) {
        Node[] arr = new Node[orig.length - 2];
        System.arraycopy(orig, 0, arr, 0, posA);
        if (posB - posA > 1)
            System.arraycopy(orig, posA + 1, arr, posA, posB - posA - 1);
        System.arraycopy(orig, posB + 1, arr, posB - 1, orig.length - posB - 1);

        return arr;
    }

    /**
     * Inserts a pair before the given positions in the original route. Equal positions
     * insert the pickup and delivery consecutively, in that order.
     */
    public static Node[] insertPair(Node[] orig, Node pickup, Node delivery, int pickupPos, int deliveryPos) {
        Node[] arr = new Node[orig.length + 2];

        System.arraycopy(orig, 0, arr, 0, pickupPos);
        arr[pickupPos] = pickup;
        if (deliveryPos - pickupPos > 0)
            System.arraycopy(orig, pickupPos, arr, pickupPos + 1, deliveryPos - pickupPos);
        arr[deliveryPos + 1] = delivery;
        System.arraycopy(orig, deliveryPos, arr, deliveryPos + 2, orig.length - deliveryPos);

        return arr;
    }

    private static Node[] moveIntraRoute(Node[] orig, Node pickup, Node delivery, int pickupPos, int deliveryPos) {
        Node[] arr = new Node[orig.length];

        int pos = 0;
        for (int i = 0; i < orig.length; i++) {
            if (i == pickupPos) {
                arr[pos++] = pickup;
            }
            if (i == deliveryPos) {
                arr[pos++] = delivery;
            }

            if (orig[i] == pickup || orig[i] == delivery) {
                continue;
            }

            arr[pos++] = orig[i];
        }

        return arr;
    }
}
