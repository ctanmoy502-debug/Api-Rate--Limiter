package com.apiratelimiter.service;

import com.apiratelimiter.dto.LimiterResult;
import com.apiratelimiter.model.RateLimitAlgorithm;
import com.apiratelimiter.model.Tier;
import org.springframework.stereotype.Service;

@Service
public class TokenBucketService {

  private final RedisMemoryStore store;
  private final TierConfigService tierConfigService;

  public TokenBucketService(RedisMemoryStore store, TierConfigService tierConfigService) {
    this.store = store;
    this.tierConfigService = tierConfigService;
  }

  public LimiterResult evaluate(String userId, Tier tier, int cost) {
    int safeCost = Math.max(cost, 1);
    TierRateConfig tierConfig = tierConfigService.resolve(tier);

    LimiterResult result = new LimiterResult();
    result.setAlgorithm(RateLimitAlgorithm.TOKEN_BUCKET);
    result.setCost(safeCost);

    if (tierConfig.unlimited()) {
      result.setAllowed(true);
      result.setRemaining(Integer.MAX_VALUE);
      result.setCapacity(Integer.MAX_VALUE);
      result.setRefillRate(null);
      result.setRetryAfterSec(0);
      return result;
    }

    String key = "rate_limit:" + userId;
    long now = System.currentTimeMillis();
    long ttlSeconds = calculateTtlSeconds(tierConfig.capacity(), tierConfig.refillRatePerSecond());

    RedisMemoryStore.TokenConsumeResult consumeResult;
    boolean degraded = false;
    String degradedReason = null;

    try {
      consumeResult = store.consumeTokenBucket(
          key,
          tierConfig.capacity(),
          tierConfig.refillRatePerSecond(),
          safeCost,
          now,
          ttlSeconds
      );
    } catch (Exception ex) {
      consumeResult = store.consumeTokenBucketLocal(
          key,
          tierConfig.capacity(),
          tierConfig.refillRatePerSecond(),
          safeCost,
          now
      );
      degraded = true;
      degradedReason = "Redis unavailable, switched to local fallback";
    }

    result.setAllowed(consumeResult.allowed());
    result.setRemaining(Math.max((int) Math.floor(consumeResult.tokens()), 0));
    result.setCapacity(tierConfig.capacity());
    result.setRefillRate(tierConfig.refillRatePerSecond());
    result.setRetryAfterSec(consumeResult.retryAfterSec());
    result.setDegraded(degraded);
    result.setError(degradedReason);
    return result;
  }

  private long calculateTtlSeconds(int capacity, double refillRatePerSecond) {
    if (refillRatePerSecond <= 0D) {
      return 3600L;
    }
    long secondsToFill = (long) Math.ceil(capacity / refillRatePerSecond);
    return Math.max(secondsToFill * 2L, 3600L);
  }
}
