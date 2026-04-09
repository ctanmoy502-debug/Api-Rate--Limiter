package com.apiratelimiter.service;

import com.apiratelimiter.config.AppProperties;
import com.apiratelimiter.model.AnalyticsEvent;
import com.apiratelimiter.repo.AnalyticsRepository;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class AnalyticsService {

  private final AnalyticsRepository analyticsRepository;
  private final MongoTemplate mongoTemplate;
  private final Queue<AnalyticsEvent> pendingEvents = new ConcurrentLinkedQueue<>();
  private final AtomicBoolean flushRunning = new AtomicBoolean(false);
  private final ExecutorService flushExecutor = Executors.newSingleThreadExecutor(task -> {
    Thread worker = new Thread(task, "analytics-batch-writer");
    worker.setDaemon(true);
    return worker;
  });
  private final int batchSize;

  public AnalyticsService(
      AnalyticsRepository analyticsRepository,
      MongoTemplate mongoTemplate,
      AppProperties appProperties
  ) {
    this.analyticsRepository = analyticsRepository;
    this.mongoTemplate = mongoTemplate;
    this.batchSize = Math.max(appProperties.getAnalyticsBatchSize(), 25);
  }

  public void save(AnalyticsEvent event) {
    if (event == null) {
      return;
    }
    pendingEvents.offer(event);
    if (pendingEvents.size() >= batchSize) {
      requestFlush();
    }
  }

  @Scheduled(fixedDelayString = "${app.analytics-flush-interval-ms:500}")
  public void scheduledFlush() {
    requestFlush();
  }

  public List<AnalyticsEvent> recentForUser(String userId) {
    return analyticsRepository.findTop20ByUserIdOrderByTimestampDesc(userId);
  }

  public List<AnalyticsEvent> recentForAdmin(String userId) {
    if (userId == null || userId.isBlank()) {
      return analyticsRepository.findTop100ByOrderByTimestampDesc();
    }
    return analyticsRepository.findTop100ByUserIdOrderByTimestampDesc(userId);
  }

  public Map<String, Object> userSummary(String userId) {
    Document match = new Document("userId", userId);
    Document summary = aggregateSummary(match);
    String topEndpoint = aggregateTopEndpoint(match);

    Map<String, Object> response = new LinkedHashMap<>();
    response.put("totalRequests", number(summary.get("totalRequests")));
    response.put("allowedRequests", number(summary.get("allowedRequests")));
    response.put("blockedRequests", number(summary.get("blockedRequests")));
    response.put("avgLatencyMs", round2(doubleNumber(summary.get("avgLatencyMs"))));
    response.put("totalCost", number(summary.get("totalCost")));
    response.put("topEndpoint", topEndpoint);
    return response;
  }

  public Map<String, Object> adminSummary(String userId) {
    Document match = new Document();
    if (userId != null && !userId.isBlank()) {
      match.append("userId", userId);
    }

    Document summary = aggregateAdminSummary(match);
    List<String> uniqueUsers = mongoTemplate
        .getCollection("analytics")
        .distinct("userId", match, String.class)
        .into(new ArrayList<>());

    Map<String, Object> response = new LinkedHashMap<>();
    response.put("totalRequests", number(summary.get("totalRequests")));
    response.put("allowedRequests", number(summary.get("allowedRequests")));
    response.put("blockedRequests", number(summary.get("blockedRequests")));
    response.put("avgLatencyMs", round2(doubleNumber(summary.get("avgLatencyMs"))));
    response.put("impactedUsers", uniqueUsers.size());
    return response;
  }

  @PreDestroy
  public void flushBeforeShutdown() {
    flushNow(Integer.MAX_VALUE);
    flushExecutor.shutdown();
  }

  private void requestFlush() {
    if (!flushRunning.compareAndSet(false, true)) {
      return;
    }
    flushExecutor.execute(() -> {
      try {
        flushNow(batchSize * 4);
      } finally {
        flushRunning.set(false);
      }
    });
  }

  private void flushNow(int maxItems) {
    int drained = 0;
    while (drained < maxItems) {
      List<AnalyticsEvent> batch = new ArrayList<>(batchSize);
      while (batch.size() < batchSize) {
        AnalyticsEvent next = pendingEvents.poll();
        if (next == null) {
          break;
        }
        batch.add(next);
      }
      if (batch.isEmpty()) {
        break;
      }
      analyticsRepository.saveAll(batch);
      drained += batch.size();
    }
  }

  private Document aggregateSummary(Document match) {
    List<Document> pipeline = List.of(
        new Document("$match", match),
        new Document("$group", new Document("_id", null)
            .append("totalRequests", new Document("$sum", 1))
            .append("allowedRequests", new Document("$sum",
                new Document("$cond", List.of("$allowed", 1, 0))))
            .append("blockedRequests", new Document("$sum",
                new Document("$cond", List.of("$allowed", 0, 1))))
            .append("avgLatencyMs", new Document("$avg", "$latencyMs"))
            .append("totalCost", new Document("$sum",
                new Document("$ifNull", List.of("$cost", 0)))))
    );

    return firstOrEmpty(
        mongoTemplate.getCollection("analytics").aggregate(pipeline).into(new ArrayList<>())
    );
  }

  private Document aggregateAdminSummary(Document match) {
    List<Document> pipeline = List.of(
        new Document("$match", match),
        new Document("$group", new Document("_id", null)
            .append("totalRequests", new Document("$sum", 1))
            .append("allowedRequests", new Document("$sum",
                new Document("$cond", List.of("$allowed", 1, 0))))
            .append("blockedRequests", new Document("$sum",
                new Document("$cond", List.of("$allowed", 0, 1))))
            .append("avgLatencyMs", new Document("$avg", "$latencyMs")))
    );

    return firstOrEmpty(
        mongoTemplate.getCollection("analytics").aggregate(pipeline).into(new ArrayList<>())
    );
  }

  private String aggregateTopEndpoint(Document match) {
    List<Document> pipeline = List.of(
        new Document("$match", match),
        new Document("$group", new Document("_id", "$endpoint")
            .append("count", new Document("$sum", 1))),
        new Document("$sort", new Document("count", -1)),
        new Document("$limit", 1)
    );
    List<Document> result = mongoTemplate.getCollection("analytics")
        .aggregate(pipeline)
        .into(new ArrayList<>());
    if (result.isEmpty()) {
      return null;
    }
    return result.get(0).getString("_id");
  }

  private Document firstOrEmpty(List<Document> docs) {
    return docs.isEmpty() ? new Document() : docs.get(0);
  }

  private int number(Object value) {
    if (value instanceof Number numeric) {
      return numeric.intValue();
    }
    return 0;
  }

  private double doubleNumber(Object value) {
    if (value instanceof Number numeric) {
      return numeric.doubleValue();
    }
    return 0D;
  }

  private double round2(double value) {
    return Math.round(value * 100D) / 100D;
  }
}
