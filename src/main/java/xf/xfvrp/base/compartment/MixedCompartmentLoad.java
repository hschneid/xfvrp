package xf.xfvrp.base.compartment;

import xf.xfvrp.base.LoadType;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 *
 * @author hschneid
 *
 */
public class MixedCompartmentLoad implements CompartmentLoad {

    private final int compartmentIdx;
    private final boolean isReplenished;
    private final boolean signedDemands;

    private float load;
    private float maxCommonLoad;

    public MixedCompartmentLoad(int compartmentIdx, boolean isReplenished) {
        this(compartmentIdx, isReplenished, false);
    }

    MixedCompartmentLoad(int compartmentIdx, boolean isReplenished, boolean signedDemands) {
        this.compartmentIdx = compartmentIdx;
        this.isReplenished = isReplenished;
        this.signedDemands = signedDemands;
    }

    @Override
    public void addAmount(float[] demand, LoadType loadType) {
        if(loadType == LoadType.PICKUP || loadType == LoadType.PRELOAD_AT_DEPOT ||
                (signedDemands && loadType == LoadType.DELIVERY)) {
            load += demand[compartmentIdx];
            maxCommonLoad = Math.max(load, maxCommonLoad);
        } else if(loadType == LoadType.DELIVERY) {
            load -= demand[compartmentIdx];
        }
    }

    @Override
    public float checkCapacity(float[] capacities) {
        return Math.max(0, maxCommonLoad - capacities[compartmentIdx]);
    }

    @Override
    public void clear() {
        load = 0;
        maxCommonLoad = 0;
    }

    @Override
    public void replenish() {
        if(isReplenished) {
            load = 0;
        }
    }
}
