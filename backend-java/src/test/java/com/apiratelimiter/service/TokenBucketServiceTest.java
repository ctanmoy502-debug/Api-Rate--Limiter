package com.apiratelimiter.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.apiratelimiter.config.AppProperties;
import com.apiratelimiter.dto.LimiterResult;
import com.apiratelimiter.model.Tier;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

class TokenBucketServiceTest {

  @Test
  void freeTierEventuallyBlocksWhenBucketIsExhausted() {
    AppProperties appProperties = new AppProperties();
    appProperties.setRedisUrl("memory");
    RedisMemoryStore store = new RedisMemoryStore(appProperties, mock(StringRedisTemplate.class));
    TokenBucketService tokenBucketService = new TokenBucketService(store, new TierConfigService());

    LimiterResult first = tokenBucketService.evaluate("user-free", Tier.FREE, 1);
    assertTrue(first.isAllowed());
    assertEquals(99, first.getRemaining());
    assertEquals(100, first.getCapacity());

    LimiterResult current = first;
    for (int i = 0; i < 100; i++) {
      current = tokenBucketService.evaluate("user-free", Tier.FREE, 1);
    }

    assertFalse(current.isAllowed());
    assertNotNull(current.getRemaining());
    assertTrue(current.getRemaining() <= 1);
    assertTrue(current.getRetryAfterSec() > 0);
    assertFalse(current.isDegraded());
  }

  @Test
  void unlimitedTierBypassesRateLimit() {
    AppProperties appProperties = new AppProperties();
    appProperties.setRedisUrl("memory");
    RedisMemoryStore store = new RedisMemoryStore(appProperties, mock(StringRedisTemplate.class));
    TokenBucketService tokenBucketService = new TokenBucketService(store, new TierConfigService());

    LimiterResult result = tokenBucketService.evaluate("enterprise-user", Tier.UNLIMITED, 25);
    assertTrue(result.isAllowed());
    assertEquals(Integer.MAX_VALUE, result.getCapacity());
    assertEquals(Integer.MAX_VALUE, result.getRemaining());
    assertEquals(0, result.getRetryAfterSec());
  }

  @Test
  void nonPositiveCostIsClampedToOne() {
    AppProperties appProperties = new AppProperties();
    appProperties.setRedisUrl("memory");
    RedisMemoryStore store = new RedisMemoryStore(appProperties, mock(StringRedisTemplate.class));
    TokenBucketService tokenBucketService = new TokenBucketService(store, new TierConfigService());

    LimiterResult zeroCost = tokenBucketService.evaluate("user-clamp", Tier.FREE, 0);
    LimiterResult negativeCost = tokenBucketService.evaluate("user-clamp", Tier.FREE, -7);

    assertEquals(1, zeroCost.getCost());
    assertEquals(1, negativeCost.getCost());
    assertTrue(negativeCost.isAllowed());
  }

  @Test
  void fallsBackToLocalStoreWhenRedisIsUnavailable() {
    RedisMemoryStore store = mock(RedisMemoryStore.class);
    TierConfigService tierConfigService = mock(TierConfigService.class);
    when(tierConfigService.resolve(Tier.FREE)).thenReturn(new TierRateConfig(10, 1.0, false));
    when(store.consumeTokenBucket(anyString(), eq(10), eq(1.0), eq(1), anyLong(), anyLong()))
        .thenThrow(new RuntimeException("redis down"));
    when(store.consumeTokenBucketLocal(anyString(), eq(10), eq(1.0), eq(1), anyLong()))
        .thenReturn(new RedisMemoryStore.TokenConsumeResult(true, 9.0, 0));

    TokenBucketService tokenBucketService = new TokenBucketService(store, tierConfigService);
    LimiterResult result = tokenBucketService.evaluate("user-fallback", Tier.FREE, 1);

    assertTrue(result.isAllowed());
    assertTrue(result.isDegraded());
    assertEquals("Redis unavailable, switched to local fallback", result.getError());
    verify(store).consumeTokenBucketLocal(anyString(), eq(10), eq(1.0), eq(1), anyLong());
  }
}
