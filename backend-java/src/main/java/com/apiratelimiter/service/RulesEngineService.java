package com.apiratelimiter.service;

import com.apiratelimiter.dto.RequestRule;
import com.apiratelimiter.model.Tier;
import com.apiratelimiter.model.User;
import com.apiratelimiter.repo.UserRepository;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class RulesEngineService {

  private static final Map<String, Integer> BASE_RULES = Map.of(
      "GET:/api/data", 1,
      "GET:/api/heavy-data", 5
  );

  private final UserRepository userRepository;

  public RulesEngineService(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  public RequestRule resolveRequestRule(String endpoint, String method) {
    String normalizedMethod = method == null ? "GET" : method.toUpperCase(Locale.ROOT);
    int baseCost = BASE_RULES.getOrDefault(normalizedMethod + ":" + endpoint, 1);
    return new RequestRule(clampCost(baseCost));
  }

  public Tier resolveEffectiveTier(User user) {
    Tier currentTier = user.getTier() == null ? Tier.FREE : user.getTier();
    Instant tierExpiresAt = user.getTierExpiresAt();
    if (tierExpiresAt != null && tierExpiresAt.isBefore(Instant.now()) && currentTier != Tier.FREE) {
      user.setTier(Tier.FREE);
      user.setTierExpiresAt(null);
      userRepository.save(user);
      return Tier.FREE;
    }
    return currentTier;
  }

  private int clampCost(Integer value) {
    if (value == null) {
      return 1;
    }
    int numeric = value;
    if (numeric < 1) {
      return 1;
    }
    return Math.min(numeric, 20);
  }
}
