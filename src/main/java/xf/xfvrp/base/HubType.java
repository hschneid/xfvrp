package xf.xfvrp.base;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 */

/** Describes the role of a site classified as a hub. */
public enum HubType {
    /** Allows the vehicle to unload and replenish its replenishable compartments. */
    REPLENISH,

    /** Marks a candidate site for transfers between routes; transfer planning is not yet supported. */
    TRANSSHIPMENT
}
