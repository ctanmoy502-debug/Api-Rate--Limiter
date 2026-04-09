package com.apiratelimiter.service;

import com.apiratelimiter.dto.LimiterResult;
import com.apiratelimiter.dto.RateLimitDecision;
import com.apiratelimiter.dto.RequestRule;
import com.apiratelimiter.exception.ApiException;
import com.apiratelimiter.model.AnalyticsEvent;
import com.apiratelimiter.model.Tier;
import com.apiratelimiter.model.User;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class RateLimiterService {

  private final RulesEngineService rulesEngineService;
  private final TokenBucketService tokenBucketService;
  private final AnalyticsService analyticsService;

  public RateLimiterService(
      RulesEngineService rulesEngineService,
      TokenBucketService tokenBucketService,
      AnalyticsService analyticsService
  ) {
    this.rulesEngineService = rulesEngineService;
    this.tokenBucketService = tokenBucketService;
    this.analyticsService = analyticsService;
  }

  public RateLimitDecision evaluate(HttpServletRequest request, User user) {
    long start = System.currentTimeMillis();
    try {
      String endpoint = request.getRequestURI();
      RequestRule rule = rulesEngineService.resolveRequestRule(endpoint, request.getMethod());
      Tier effectiveTier = rulesEngineService.resolveEffectiveTier(user);

      LimiterResult limiterResult = tokenBucketService.evaluate(
          user.getId(),
          effectiveTier,
          rule.cost()
      );

      HttpHeaders headers = buildHeaders(limiterResult);
      if (!limiterResult.isAllowed()) {
        if (limiterResult.getRetryAfterSec() > 0) {
          headers.add("Retry-After", String.valueOf(limiterResult.getRetryAfterSec()));
          long resetAt = Math.floorDiv(System.currentTimeMillis(), 1000L) + limiterResult.getRetryAfterSec();
          headers.add("X-RateLimit-Reset", String.valueOf(resetAt));
        }

        analyticsService.save(newAnalyticsEvent(
            user.getId(),
            request,
            limiterResult,
            rule.cost(),
            false,
            limiterResult.isDegraded() ? "RATE_LIMIT_EXCEEDED_LOCAL_FALLBACK" : "RATE_LIMIT_EXCEEDED",
            System.currentTimeMillis() - start
        ));

        return RateLimitDecision.blocked(
            limiterResult,
            headers,
            HttpStatus.TOO_MANY_REQUESTS,
            "Rate limit exceeded"
        );
      }

      analyticsService.save(newAnalyticsEvent(
          user.getId(),
          request,
          limiterResult,
          rule.cost(),
          true,
          limiterResult.isDegraded() ? "ALLOWED_LOCAL_FALLBACK" : "ALLOWED",
          System.currentTimeMillis() - start
      ));

      return RateLimitDecision.allowed(limiterResult, headers);
    } catch (ApiException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ApiException(
          HttpStatus.INTERNAL_SERVER_ERROR,
          Map.of("msg", "Rate limiter failure", "error", ex.getMessage())
      );
    }
  }

  private HttpHeaders buildHeaders(LimiterResult limiterResult) {
    HttpHeaders headers = new HttpHeaders();
    headers.add("X-RateLimit-Algorithm", limiterResult.getAlgorithm().name());
    if (limiterResult.isDegraded()) {
      headers.add("X-RateLimit-Degraded", "true");
    }
    if (limiterResult.getCapacity() != null && limiterResult.getCapacity() != Integer.MAX_VALUE) {
      headers.add("X-RateLimit-Limit", String.valueOf(limiterResult.getCapacity()));
      headers.add("X-RateLimit-Capacity", String.valueOf(limiterResult.getCapacity()));
    }
    if (limiterResult.getRemaining() != null && limiterResult.getRemaining() != Integer.MAX_VALUE) {
      headers.add("X-RateLimit-Remaining", String.valueOf(limiterResult.getRemaining()));
    }
    return headers;
  }

  private AnalyticsEvent newAnalyticsEvent(
      String userId,
      HttpServletRequest request,
      LimiterResult limiterResult,
      int cost,
      boolean allowed,
      String reason,
      long latencyMs
  ) {
    AnalyticsEvent event = new AnalyticsEvent();
    event.setUserId(userId);
    event.setEndpoint(request.getRequestURI());
    event.setMethod(request.getMethod());
    event.setAlgorithm(limiterResult.getAlgorithm().name());
    event.setCost(cost);
    event.setAllowed(allowed);
    event.setReason(reason);
    event.setIp(request.getRemoteAddr() == null ? "" : request.getRemoteAddr());
    event.setUserAgent(request.getHeader("User-Agent") == null ? "" : request.getHeader("User-Agent"));
    event.setLatencyMs(latencyMs);
    event.setExpiresAt(Instant.now().plusSeconds(30L * 24 * 60 * 60));
    event.setTimestamp(Instant.now());
    return event;
  }
}
