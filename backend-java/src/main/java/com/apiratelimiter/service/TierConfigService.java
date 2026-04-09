package com.apiratelimiter.service;

import com.apiratelimiter.model.Tier;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class TierConfigService {

  private static final Map<Tier, TierRateConfig> DEFAULT_LIMITS = Map.of(
      Tier.FREE, new TierRateConfig(100, 100D / 3600D, false),
      Tier.PRO, new TierRateConfig(1000, 1000D / 3600D, false),
      Tier.ENTERPRISE, new TierRateConfig(10000, 10000D / 3600D, false),
      Tier.UNLIMITED, TierRateConfig.forUnlimitedTier()
  );

  private final Cache<Tier, TierRateConfig> configCache = Caffeine.newBuilder()
      .maximumSize(10_000)
      .expireAfterWrite(Duration.ofMinutes(5))
      .build();

  public TierRateConfig resolve(Tier tier) {
    Tier safeTier = tier == null ? Tier.FREE : tier;
    return configCache.get(safeTier, this::loadConfigFromSource);
  }

  private TierRateConfig loadConfigFromSource(Tier tier) {
    return DEFAULT_LIMITS.getOrDefault(tier, DEFAULT_LIMITS.get(Tier.FREE));
  }
}
