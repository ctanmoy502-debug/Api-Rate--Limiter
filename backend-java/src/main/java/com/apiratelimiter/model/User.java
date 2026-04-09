package com.apiratelimiter.model;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("users")
public class User {

  @Id
  private String id;

  @Indexed(unique = true)
  private String email;

  private String password;
  private Role role = Role.USER;
  private Tier tier = Tier.FREE;
  private Instant tierExpiresAt;

  public String getId() {
    return id;
  }

  public void setId(String id) {
    this.id = id;
  }

  public String getEmail() {
    return email;
  }

  public void setEmail(String email) {
    this.email = email;
  }

  public String getPassword() {
    return password;
  }

  public void setPassword(String password) {
    this.password = password;
  }

  public Role getRole() {
    return role;
  }

  public void setRole(Role role) {
    this.role = role;
  }

  public Tier getTier() {
    return tier;
  }

  public void setTier(Tier tier) {
    this.tier = tier;
  }

  public Instant getTierExpiresAt() {
    return tierExpiresAt;
  }

  public void setTierExpiresAt(Instant tierExpiresAt) {
    this.tierExpiresAt = tierExpiresAt;
  }
}
