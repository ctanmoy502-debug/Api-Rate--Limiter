package com.apiratelimiter.service;

import com.apiratelimiter.config.AppProperties;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

@Service
public class RedisMemoryStore {

  private static final String TOKEN_BUCKET_SCRIPT = """
      local capacity = tonumber(ARGV[1])
      local refill_per_sec = tonumber(ARGV[2])
      local cost = tonumber(ARGV[3])
      local now_ms = tonumber(ARGV[4])
      local ttl_sec = tonumber(ARGV[5])

      local bucket = redis.call('HMGET', KEYS[1], 'tokens', 'last_refill')
      local tokens = tonumber(bucket[1])
      local last_refill = tonumber(bucket[2])

      if tokens == nil then
        tokens = capacity
      end
      if last_refill == nil then
        last_refill = now_ms
      end

      if now_ms > last_refill then
        local elapsed_ms = now_ms - last_refill
        local refill = (elapsed_ms / 1000.0) * refill_per_sec
        tokens = math.min(capacity, tokens + refill)
        last_refill = now_ms
      end

      local allowed = 0
      if tokens >= cost then
        tokens = tokens - cost
        allowed = 1
      end

      redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'last_refill', tostring(last_refill))
      redis.call('EXPIRE', KEYS[1], ttl_sec)

      local retry_after = 0
      if allowed == 0 then
        local deficit = cost - tokens
        if deficit < 0 then
          deficit = 0
        end
        if refill_per_sec > 0 then
          retry_after = math.ceil(deficit / refill_per_sec)
        else
          retry_after = 1
        end
      end

      return { tostring(allowed), tostring(tokens), tostring(retry_after) }
      """;

  private final boolean memoryMode;
  private final StringRedisTemplate redisTemplate;
  private final RedisScript<List> consumeScript;
  private final Map<String, AtomicReference<BucketSnapshot>> memoryBuckets = new ConcurrentHashMap<>();

  public RedisMemoryStore(AppProperties appProperties, StringRedisTemplate redisTemplate) {
    this.memoryMode = appProperties.useInMemoryRedisMock();
    this.redisTemplate = redisTemplate;
    DefaultRedisScript<List> script = new DefaultRedisScript<>();
    script.setResultType(List.class);
    script.setScriptText(TOKEN_BUCKET_SCRIPT);
    this.consumeScript = script;
  }

  public TokenConsumeResult consumeTokenBucket(
      String key,
      int capacity,
      double refillRatePerSecond,
      int cost,
      long nowMs,
      long ttlSeconds
  ) {
    if (memoryMode) {
      return consumeTokenBucketLocal(key, capacity, refillRatePerSecond, cost, nowMs);
    }

    List<?> raw = redisTemplate.execute(
        consumeScript,
        List.of(key),
        String.valueOf(capacity),
        String.valueOf(refillRatePerSecond),
        String.valueOf(cost),
        String.valueOf(nowMs),
        String.valueOf(ttlSeconds)
    );
    if (raw == null || raw.size() < 3) {
      throw new IllegalStateException("Invalid token bucket script response");
    }

    boolean allowed = parseInt(raw.get(0)) == 1;
    double tokens = parseDouble(raw.get(1));
    int retryAfterSec = parseInt(raw.get(2));
    return new TokenConsumeResult(allowed, tokens, retryAfterSec);
  }

  public TokenConsumeResult consumeTokenBucketLocal(
      String key,
      int capacity,
      double refillRatePerSecond,
      int cost,
      long nowMs
  ) {
    AtomicReference<BucketSnapshot> state = memoryBuckets.computeIfAbsent(
        key,
        _key -> new AtomicReference<>(new BucketSnapshot(capacity, nowMs))
    );

    while (true) {
      BucketSnapshot current = state.get();
      double tokens = Math.min(capacity, current.tokens());
      long lastRefill = current.lastRefillMs();

      if (nowMs > lastRefill) {
        double refill = ((nowMs - lastRefill) / 1000D) * refillRatePerSecond;
        tokens = Math.min(capacity, tokens + refill);
        lastRefill = nowMs;
      }

      boolean allowed = tokens >= cost;
      if (allowed) {
        tokens -= cost;
      }

      BucketSnapshot next = new BucketSnapshot(tokens, lastRefill);
      if (!state.compareAndSet(current, next)) {
        continue;
      }

      int retryAfterSec = allowed ? 0 : computeRetryAfterSec(cost, tokens, refillRatePerSecond);
      return new TokenConsumeResult(allowed, tokens, retryAfterSec);
    }
  }

  public boolean isRedisHealthy() {
    if (memoryMode) {
      return true;
    }
    try {
      String ping = redisTemplate.execute((RedisConnection connection) -> connection.ping());
      return ping != null && ping.equalsIgnoreCase("PONG");
    } catch (DataAccessException ex) {
      return false;
    }
  }

  public boolean isMemoryMode() {
    return memoryMode;
  }

  private int computeRetryAfterSec(int cost, double tokens, double refillRatePerSecond) {
    if (refillRatePerSecond <= 0D) {
      return 1;
    }
    double deficit = Math.max(cost - tokens, 0D);
    return Math.max((int) Math.ceil(deficit / refillRatePerSecond), 1);
  }

  private int parseInt(Object value) {
    return (int) Math.floor(Double.parseDouble(String.valueOf(value)));
  }

  private double parseDouble(Object value) {
    return Double.parseDouble(String.valueOf(value));
  }

  private record BucketSnapshot(double tokens, long lastRefillMs) {
  }

  public record TokenConsumeResult(boolean allowed, double tokens, int retryAfterSec) {
  }
}
