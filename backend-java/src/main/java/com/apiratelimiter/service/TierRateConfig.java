package com.apiratelimiter.service;

public record TierRateConfig(
  int capacity,
  double refillRatePerSecond,
  boolean unlimited
) {

  public static TierRateConfig forUnlimitedTier() {
    return new TierRateConfig(Integer.MAX_VALUE, Double.MAX_VALUE, true);
  }
}
