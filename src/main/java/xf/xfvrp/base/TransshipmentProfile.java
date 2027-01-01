package xf.xfvrp.base;

/*
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Immutable storage limits and availability delay at a transshipment hub. */
public final class TransshipmentProfile {

    private final float[] storageCapacity;
    private final float transferDelay;

    /**
     * Copies the storage limits and validates that every limit and the delay are finite
     * and nonnegative. The importer checks the number of limits against the model compartments.
     */
    public TransshipmentProfile(float[] capacity, float delay) {
        if (capacity == null) {
            throw new IllegalArgumentException("Storage capacity is required for a transshipment hub.");
        }

        storageCapacity = capacity.clone();
        for (int i = 0; i < storageCapacity.length; i++) {
            var limit = storageCapacity[i];
            if (!Float.isFinite(limit) || limit < 0) {
                throw new IllegalArgumentException("Storage capacity for compartment " + (i + 1)
                        + " must be finite and nonnegative, but was " + limit + ".");
            }
        }
        if (!Float.isFinite(delay) || delay < 0) {
            throw new IllegalArgumentException("Transfer delay must be finite and nonnegative, but was " + delay + ".");
        }
        transferDelay = delay;
    }

    /** Returns a copy of the storage limits in compartment order; zero disallows storage. */
    public float[] getStorageCapacity() {
        return storageCapacity.clone();
    }

    /** Returns the number of compartments for which a limit was supplied. */
    public int getNbrOfCompartments() {
        return storageCapacity.length;
    }

    /** Returns the minimum time between the end of unloading and the start of loading. */
    public float getTransferDelay() {
        return transferDelay;
    }
}
