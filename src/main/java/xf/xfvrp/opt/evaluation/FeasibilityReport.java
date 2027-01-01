package xf.xfvrp.opt.evaluation;

/** Facts collected while checking the shape of a route. */
public record FeasibilityReport(boolean hasServiceStops, boolean hasTransfer) {}
