# Profiling Guide

This guide is for bottleneck analysis during high-load tests.

## 1. JVM Flight Recorder (JFR)

Start profiling while running load test:

```powershell
jcmd <JAVA_PID> JFR.start name=rateLimiter settings=profile duration=180s filename=rate-limiter.jfr
```

After completion, inspect:

- CPU hotspots
- Lock/contention events
- Allocation pressure
- GC pause frequency

## 2. Thread dump sampling

Capture thread dumps during peak traffic:

```powershell
jcmd <JAVA_PID> Thread.print > threads-peak.txt
```

Check for:

- blocked/waiting thread growth
- Redis client contention
- request thread starvation

## 3. GC and heap quick checks

```powershell
jcmd <JAVA_PID> GC.heap_info
jcmd <JAVA_PID> GC.class_histogram > histogram.txt
```

## 4. Redis-side checks

Monitor command pressure:

```bash
redis-cli INFO stats
redis-cli INFO commandstats
```

Focus on:

- eval/evalsha volume
- latency spikes
- blocked clients

## 5. Bottleneck checklist

1. Throughput below target?
   - increase Redis pool size
   - increase preallocated VUs
   - check DB writes (analytics batch size)
2. P95/P99 too high?
   - confirm Lua script execution time
   - inspect GC pauses and allocation spikes
   - verify network RTT to Redis
3. Error rate high?
   - inspect 429 vs 5xx split
   - inspect Redis connection saturation
4. CPU high with low throughput?
   - identify hot methods in JFR
   - reduce expensive logging in hot path

## 6. Output artifacts

Store outputs under `benchmarks/results/`:

- `*.jfr`
- `threads-*.txt`
- `histogram*.txt`
- benchmark summary json/text files
