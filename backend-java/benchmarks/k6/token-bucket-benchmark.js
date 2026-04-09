import http from "k6/http";
import { check } from "k6";
import { Counter, Rate, Trend } from "k6/metrics";

const allowedRequests = new Counter("allowed_requests");
const blockedRequests = new Counter("blocked_requests");
const unexpectedErrors = new Counter("unexpected_errors");
const degradedResponses = new Counter("degraded_responses");
const okRate = new Rate("ok_rate");

const latency200 = new Trend("latency_200", true);
const latency429 = new Trend("latency_429", true);

const profiles = {
  standard: {
    rate: 500,
    duration: "60s",
    preAllocatedVUs: 150,
    maxVUs: 800,
    latencyP95ThresholdMs: 40,
    latencyP99ThresholdMs: 120
  },
  highperf: {
    rate: 10000,
    duration: "120s",
    preAllocatedVUs: 1500,
    maxVUs: 6000,
    latencyP95ThresholdMs: 20,
    latencyP99ThresholdMs: 60
  }
};

function toNumber(value, fallback) {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? n : fallback;
}

const profileName = (__ENV.PROFILE || "standard").toLowerCase();
const profile = profiles[profileName] || profiles.standard;

const testRate = toNumber(__ENV.RATE, profile.rate);
const testDuration = __ENV.DURATION || profile.duration;
const preAllocatedVUs = toNumber(__ENV.PREALLOCATED_VUS, profile.preAllocatedVUs);
const maxVUs = toNumber(__ENV.MAX_VUS, profile.maxVUs);
const p95ThresholdMs = toNumber(__ENV.P95_THRESHOLD_MS, profile.latencyP95ThresholdMs);
const p99ThresholdMs = toNumber(__ENV.P99_THRESHOLD_MS, profile.latencyP99ThresholdMs);

const baseUrl = __ENV.BASE_URL || "http://localhost:5001";
const endpoint = __ENV.ENDPOINT || "/api/data";
const jwtToken = __ENV.JWT_TOKEN || "";
const apiKey = __ENV.API_KEY || "";

if (!jwtToken && !apiKey) {
  throw new Error("Set JWT_TOKEN or API_KEY environment variable before running benchmark.");
}

const headers = {};
if (jwtToken) {
  headers.Authorization = `Bearer ${jwtToken}`;
}
if (apiKey) {
  headers["x-api-key"] = apiKey;
}

export const options = {
  discardResponseBodies: true,
  scenarios: {
    token_bucket_load: {
      executor: "constant-arrival-rate",
      rate: testRate,
      timeUnit: "1s",
      duration: testDuration,
      preAllocatedVUs,
      maxVUs
    }
  },
  thresholds: {
    ok_rate: ["rate>0.99"],
    unexpected_errors: ["count==0"],
    http_req_duration: [`p(95)<${p95ThresholdMs}`, `p(99)<${p99ThresholdMs}`]
  }
};

export default function () {
  const response = http.get(`${baseUrl}${endpoint}`, { headers });
  const ok = check(response, {
    "status is 200 or 429": (r) => r.status === 200 || r.status === 429
  });

  okRate.add(ok ? 1 : 0);

  if (response.status === 200) {
    allowedRequests.add(1);
    latency200.add(response.timings.duration);
    const degradedHeader = (response.headers["X-RateLimit-Degraded"] || "").toLowerCase();
    if (degradedHeader === "true") {
      degradedResponses.add(1);
    }
    return;
  }

  if (response.status === 429) {
    blockedRequests.add(1);
    latency429.add(response.timings.duration);
    return;
  }

  unexpectedErrors.add(1);
}

function numberOrZero(value) {
  return Number.isFinite(value) ? value : 0;
}

function format(value, digits = 2) {
  return numberOrZero(value).toFixed(digits);
}

export function handleSummary(data) {
  const durationMs = numberOrZero(data.state.testRunDurationMs);
  const durationSec = durationMs > 0 ? durationMs / 1000 : 1;

  const httpReqsCount = numberOrZero(data.metrics.http_reqs?.values?.count);
  const throughputRps = httpReqsCount / durationSec;

  const failedRate = numberOrZero(data.metrics.http_req_failed?.values?.rate) * 100;
  const p50 = numberOrZero(data.metrics.http_req_duration?.values?.["p(50)"]);
  const p95 = numberOrZero(data.metrics.http_req_duration?.values?.["p(95)"]);
  const p99 = numberOrZero(data.metrics.http_req_duration?.values?.["p(99)"]);
  const p999 = numberOrZero(data.metrics.http_req_duration?.values?.["p(99.9)"]);

  const allowed = numberOrZero(data.metrics.allowed_requests?.values?.count);
  const blocked = numberOrZero(data.metrics.blocked_requests?.values?.count);
  const degraded = numberOrZero(data.metrics.degraded_responses?.values?.count);
  const errors = numberOrZero(data.metrics.unexpected_errors?.values?.count);

  const summaryText = [
    "=== Token Bucket Benchmark Summary ===",
    `Profile: ${profileName}`,
    `Endpoint: ${endpoint}`,
    `Duration: ${format(durationSec, 1)} sec`,
    `Requests: ${httpReqsCount.toFixed(0)}`,
    `Throughput: ${format(throughputRps)} req/sec`,
    `Latency p50: ${format(p50)} ms`,
    `Latency p95: ${format(p95)} ms`,
    `Latency p99: ${format(p99)} ms`,
    `Latency p99.9: ${format(p999)} ms`,
    `Error rate: ${format(failedRate)}%`,
    `Allowed: ${allowed.toFixed(0)}`,
    `Blocked (429): ${blocked.toFixed(0)}`,
    `Degraded responses: ${degraded.toFixed(0)}`,
    `Unexpected errors: ${errors.toFixed(0)}`
  ].join("\n");

  const compact = {
    profile: profileName,
    endpoint,
    thresholds: {
      p95Ms: p95ThresholdMs,
      p99Ms: p99ThresholdMs
    },
    durationSec,
    requests: httpReqsCount,
    throughputRps,
    latencyMs: { p50, p95, p99, p99_9: p999 },
    errorRatePercent: failedRate,
    allowed,
    blocked,
    degraded,
    unexpectedErrors: errors
  };

  return {
    stdout: `${summaryText}\n`,
    "results/latest-k6-summary.json": JSON.stringify(compact, null, 2)
  };
}
