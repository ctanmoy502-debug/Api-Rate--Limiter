# Benchmarking and Profiling

This folder contains the deliverables for the high-performance option:

- Load test scripts (`k6` and `ab`)
- Benchmark result template with required metrics
- Profiling guide and bottleneck checklist

## Prerequisites

1. Start backend, Redis, and MongoDB.
2. Create a user and get a `JWT token` or `API key`.
3. Install at least one load tool:
   - k6: https://k6.io/docs/get-started/installation/
   - ApacheBench (`ab`): included in Apache HTTP Server tools

## k6 (recommended)

### Standard run

```powershell
cd backend-java/benchmarks
.\run-k6.ps1 -JwtToken "<YOUR_JWT>" -Profile standard -Endpoint "/api/data"
```

### High-performance run (10k+ req/sec target)

```powershell
cd backend-java/benchmarks
.\run-k6.ps1 -JwtToken "<YOUR_JWT>" -Profile highperf -Endpoint "/api/data"
```

### Override rate/duration manually

```powershell
cd backend-java/benchmarks
.\run-k6.ps1 -JwtToken "<YOUR_JWT>" -Rate 12000 -Duration "180s" -PreAllocatedVUs 2000 -MaxVUs 8000
```

### Override latency gates for your environment

```powershell
cd backend-java/benchmarks
.\run-k6.ps1 -JwtToken "<YOUR_JWT>" -Profile standard -P95ThresholdMs 40 -P99ThresholdMs 120
```

Default threshold policy:

- `standard`: `p95 < 40ms`, `p99 < 120ms`
- `highperf`: `p95 < 20ms`, `p99 < 60ms`
- Responses with `200` and `429` are treated as expected; only unexpected statuses fail the run.

Generated output:

- `benchmarks/results/latest-k6-summary.json` (compact metrics)
- `benchmarks/results/*-summary-export.json` (full k6 summary export)
- `benchmarks/results/*-stdout.txt` (terminal output)

## ApacheBench (optional)

```powershell
cd backend-java/benchmarks
.\run-ab.ps1 -JwtToken "<YOUR_JWT>" -Endpoint "/api/data" -Requests 10000 -Concurrency 200
```

## Required metrics checklist

Capture these in your report:

1. Throughput (`req/sec`)
2. Latency (`P50`, `P95`, `P99`, `P99.9`)
3. Error rate (`% failed requests`)
4. CPU and memory usage during benchmark
5. Before vs after optimization comparison

Use `results/RESULT_TEMPLATE.md` to document final numbers and graphs.
