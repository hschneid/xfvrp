package xf.xfvrp;

import xf.xfvrp.base.Node;
import xf.xfvrp.base.Vehicle;
import xf.xfvrp.base.compartment.CompartmentType;

/**
 * Copyright (c) 2012-2026 Holger Schneider
 * All rights reserved.
 *
 * This source code is licensed under the MIT License (MIT) found in the
 * LICENSE file in the root directory of this source tree.
 **/
/** The sites and vehicle of a single routing callback. */
public record RoutingDataBag(Node[] nodes, CompartmentType[] compartmentTypes, Vehicle vehicle) {}
