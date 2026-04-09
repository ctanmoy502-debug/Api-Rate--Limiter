package com.apiratelimiter.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.apiratelimiter.config.AppProperties;
import com.apiratelimiter.exception.ApiException;
import com.apiratelimiter.model.ApiKeyRecord;
import com.apiratelimiter.model.User;
import com.apiratelimiter.repo.ApiKeyRepository;
import com.apiratelimiter.repo.UserRepository;
import com.apiratelimiter.service.JwtService;
import com.apiratelimiter.util.UserViewMapper;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

  @Mock
  private UserRepository userRepository;

  @Mock
  private ApiKeyRepository apiKeyRepository;

  @Mock
  private PasswordEncoder passwordEncoder;

  private JwtService jwtService;
  private AuthController authController;

  @BeforeEach
  void setUp() {
    AppProperties appProperties = new AppProperties();
    appProperties.setJwtSecret("test-secret-value-with-minimum-size-for-jwt-keys");
    jwtService = new JwtService(appProperties);
    authController = new AuthController(
        userRepository,
        apiKeyRepository,
        passwordEncoder,
        jwtService,
        null,
        new UserViewMapper()
    );
  }

  @Test
  void registerCreatesUserAndReturnsApiKey() {
    when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.empty());
    when(passwordEncoder.encode("StrongPass123")).thenReturn("encoded-password");
    when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
      User toSave = invocation.getArgument(0);
      toSave.setId("user-1");
      return toSave;
    });
    when(apiKeyRepository.save(any(ApiKeyRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

    ResponseEntity<Map<String, Object>> response = authController.register(Map.of(
        "email", "  Alice@Example.com ",
        "password", "StrongPass123"
    ));

    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertNotNull(response.getBody());
    assertEquals("Registered", response.getBody().get("message"));
    String apiKey = String.valueOf(response.getBody().get("apiKey"));
    assertTrue(apiKey.matches("^[a-f0-9]{64}$"));

    ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
    verify(userRepository).save(userCaptor.capture());
    User persisted = userCaptor.getValue();
    assertEquals("alice@example.com", persisted.getEmail());
    assertEquals("encoded-password", persisted.getPassword());
    verify(passwordEncoder).encode("StrongPass123");
  }

  @Test
  void registerRejectsDuplicateEmail() {
    User existing = new User();
    existing.setId("existing-user");
    existing.setEmail("alice@example.com");
    when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(existing));

    ApiException ex = assertThrows(ApiException.class, () -> authController.register(Map.of(
        "email", "alice@example.com",
        "password", "StrongPass123"
    )));

    assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    assertEquals("Email already registered", ex.getBody().get("msg"));
  }

  @Test
  void loginReturnsJwtForValidCredentials() {
    User existing = new User();
    existing.setId("user-1");
    existing.setEmail("alice@example.com");
    existing.setPassword("stored-hash");
    when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(existing));
    when(passwordEncoder.matches("StrongPass123", "stored-hash")).thenReturn(true);

    ResponseEntity<Map<String, Object>> response = authController.login(Map.of(
        "email", "alice@example.com",
        "password", "StrongPass123"
    ));

    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertNotNull(response.getBody());
    String token = String.valueOf(response.getBody().get("token"));
    assertNotNull(token);
    assertTrue(token.length() > 20);
    assertEquals("user-1", jwtService.extractUserId(token));
  }

  @Test
  void loginRejectsInvalidCredentials() {
    User existing = new User();
    existing.setId("user-1");
    existing.setEmail("alice@example.com");
    existing.setPassword("stored-hash");
    when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(existing));
    when(passwordEncoder.matches("WrongPass123", "stored-hash")).thenReturn(false);

    ApiException ex = assertThrows(ApiException.class, () -> authController.login(Map.of(
        "email", "alice@example.com",
        "password", "WrongPass123"
    )));

    assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    assertEquals("Invalid credentials", ex.getBody().get("msg"));
  }
}
