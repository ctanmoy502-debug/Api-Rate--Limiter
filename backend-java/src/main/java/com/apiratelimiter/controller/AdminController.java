package com.apiratelimiter.controller;

import com.apiratelimiter.exception.ApiException;
import com.apiratelimiter.model.Role;
import com.apiratelimiter.model.Tier;
import com.apiratelimiter.model.User;
import com.apiratelimiter.repo.UserRepository;
import com.apiratelimiter.service.AnalyticsService;
import com.apiratelimiter.service.AuthService;
import com.apiratelimiter.util.AnalyticsViewMapper;
import com.apiratelimiter.util.UserViewMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin")
public class AdminController {

  private static final Pattern OBJECT_ID_REGEX = Pattern.compile("^[a-fA-F0-9]{24}$");

  private final AuthService authService;
  private final UserRepository userRepository;
  private final AnalyticsService analyticsService;
  private final AnalyticsViewMapper analyticsViewMapper;
  private final UserViewMapper userViewMapper;

  public AdminController(
      AuthService authService,
      UserRepository userRepository,
      AnalyticsService analyticsService,
      AnalyticsViewMapper analyticsViewMapper,
      UserViewMapper userViewMapper
  ) {
    this.authService = authService;
    this.userRepository = userRepository;
    this.analyticsService = analyticsService;
    this.analyticsViewMapper = analyticsViewMapper;
    this.userViewMapper = userViewMapper;
  }

  @GetMapping("/users")
  public ResponseEntity<?> users(HttpServletRequest request) {
    try {
      requireAdmin(request);
      List<User> users = new ArrayList<>(userRepository.findAll());
      users.sort((a, b) -> String.valueOf(a.getEmail()).compareToIgnoreCase(String.valueOf(b.getEmail())));
      return ResponseEntity.ok(users.stream().map(userViewMapper::toPublicUser).toList());
    } catch (ApiException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ApiException(
          HttpStatus.INTERNAL_SERVER_ERROR,
          Map.of("msg", "Failed to load users", "error", ex.getMessage())
      );
    }
  }

  @GetMapping("/analytics")
  public ResponseEntity<?> analytics(
      HttpServletRequest request,
      @RequestParam(name = "userId", required = false) String userId
  ) {
    try {
      requireAdmin(request);
      return ResponseEntity.ok(analyticsViewMapper.toMapList(analyticsService.recentForAdmin(userId)));
    } catch (ApiException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ApiException(
          HttpStatus.INTERNAL_SERVER_ERROR,
          Map.of("msg", "Failed to load analytics", "error", ex.getMessage())
      );
    }
  }

  @GetMapping("/analytics/summary")
  public ResponseEntity<?> analyticsSummary(
      HttpServletRequest request,
      @RequestParam(name = "userId", required = false) String userId
  ) {
    try {
      requireAdmin(request);
      if (userId != null && !userId.isBlank() && !OBJECT_ID_REGEX.matcher(userId).matches()) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid userId");
      }
      return ResponseEntity.ok(analyticsService.adminSummary(userId));
    } catch (ApiException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ApiException(
          HttpStatus.INTERNAL_SERVER_ERROR,
          Map.of("msg", "Failed to load analytics summary", "error", ex.getMessage())
      );
    }
  }

  @PutMapping("/upgrade/{id}")
  public ResponseEntity<?> upgrade(
      HttpServletRequest request,
      @PathVariable("id") String userId,
      @RequestBody Map<String, Object> body
  ) {
    try {
      requireAdmin(request);

      String tierValue = String.valueOf(body.getOrDefault("tier", "")).trim().toUpperCase(Locale.ROOT);
      Tier tier;
      try {
        tier = Tier.valueOf(tierValue);
      } catch (Exception ex) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid tier value");
      }

      Integer durationHours = parsePositiveInt(body.get("durationHours"));
      String expiresAtInput = String.valueOf(body.getOrDefault("expiresAt", "")).trim();
      if (durationHours != null && !expiresAtInput.isBlank()) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "Use either durationHours or expiresAt");
      }

      Instant tierExpiresAt = null;
      if (tier != Tier.FREE && tier != Tier.UNLIMITED) {
        if (durationHours != null) {
          if (durationHours > 24 * 365) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "durationHours is too large");
          }
          tierExpiresAt = Instant.now().plus(Duration.ofHours(durationHours));
        } else if (!expiresAtInput.isBlank()) {
          try {
            tierExpiresAt = Instant.parse(expiresAtInput);
          } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "expiresAt must be ISO-8601 UTC format");
          }
        }
      }

      User user = userRepository.findById(userId)
          .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
      user.setTier(tier);
      user.setTierExpiresAt(tierExpiresAt);
      user = userRepository.save(user);
      return ResponseEntity.ok(userViewMapper.toAdminUpgradeUser(user));
    } catch (ApiException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ApiException(
          HttpStatus.INTERNAL_SERVER_ERROR,
          Map.of("msg", "Failed to update tier", "error", ex.getMessage())
      );
    }
  }

  private User requireAdmin(HttpServletRequest request) {
    try {
      User requester = authService.findUserOrThrow(authService.authenticate(request).userId());
      if (requester.getRole() != Role.ADMIN) {
        throw new ApiException(HttpStatus.FORBIDDEN, "Access denied: Admins only");
      }
      return requester;
    } catch (ApiException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ApiException(
          HttpStatus.INTERNAL_SERVER_ERROR,
          Map.of("msg", "Admin check failed", "error", ex.getMessage())
      );
    }
  }

  private Integer parsePositiveInt(Object value) {
    if (value == null || String.valueOf(value).isBlank()) {
      return null;
    }
    try {
      int parsed = (int) Math.floor(Double.parseDouble(String.valueOf(value)));
      return parsed > 0 ? parsed : null;
    } catch (Exception ex) {
      return null;
    }
  }
}
