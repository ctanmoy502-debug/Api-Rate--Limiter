package com.apiratelimiter.controller;

import com.apiratelimiter.dto.RateLimitDecision;
import com.apiratelimiter.exception.ApiException;
import com.apiratelimiter.model.User;
import com.apiratelimiter.service.AnalyticsService;
import com.apiratelimiter.service.AuthService;
import com.apiratelimiter.service.RateLimiterService;
import com.apiratelimiter.util.AnalyticsViewMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ProtectedApiController {

  private final AuthService authService;
  private final RateLimiterService rateLimiterService;
  private final AnalyticsService analyticsService;
  private final AnalyticsViewMapper analyticsViewMapper;

  public ProtectedApiController(
      AuthService authService,
      RateLimiterService rateLimiterService,
      AnalyticsService analyticsService,
      AnalyticsViewMapper analyticsViewMapper
  ) {
    this.authService = authService;
    this.rateLimiterService = rateLimiterService;
    this.analyticsService = analyticsService;
    this.analyticsViewMapper = analyticsViewMapper;
  }

  @GetMapping("/data")
  public ResponseEntity<?> data(HttpServletRequest request) {
    User user = resolveUser(request);
    RateLimitDecision decision = rateLimiterService.evaluate(request, user);
    if (!decision.isAllowed()) {
      return ResponseEntity.status(decision.getErrorStatus())
          .headers(decision.getHeaders())
          .body(decision.getErrorBody());
    }

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("message", "Protected API Access Granted");
    body.put("rateLimit", decision.getLimiterResult().toMap());
    return ResponseEntity.ok().headers(decision.getHeaders()).body(body);
  }

  @GetMapping("/heavy-data")
  public ResponseEntity<?> heavyData(HttpServletRequest request) {
    User user = resolveUser(request);
    RateLimitDecision decision = rateLimiterService.evaluate(request, user);
    if (!decision.isAllowed()) {
      return ResponseEntity.status(decision.getErrorStatus())
          .headers(decision.getHeaders())
          .body(decision.getErrorBody());
    }

    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("records", 5000);
    payload.put("generatedAt", Instant.now().toString());

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("message", "Heavy endpoint served");
    body.put("payload", payload);
    body.put("rateLimit", decision.getLimiterResult().toMap());
    return ResponseEntity.ok().headers(decision.getHeaders()).body(body);
  }

  @GetMapping("/analytics")
  public ResponseEntity<?> analytics(HttpServletRequest request) {
    try {
      User user = resolveUser(request);
      return ResponseEntity.ok(analyticsViewMapper.toMapList(analyticsService.recentForUser(user.getId())));
    } catch (ApiException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ApiException(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR, "Server Error");
    }
  }

  @GetMapping("/analytics/summary")
  public ResponseEntity<?> analyticsSummary(HttpServletRequest request) {
    try {
      User user = resolveUser(request);
      return ResponseEntity.ok(analyticsService.userSummary(user.getId()));
    } catch (ApiException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ApiException(
          org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR,
          Map.of("msg", "Failed to load analytics summary", "error", ex.getMessage())
      );
    }
  }

  private User resolveUser(HttpServletRequest request) {
    return authService.findUserOrThrow(authService.authenticate(request).userId());
  }
}
