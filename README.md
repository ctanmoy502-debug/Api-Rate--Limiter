<p align="center">
  <img src="./assets/readme-banner.svg" alt="API Rate Limiter Service banner" width="100%" />
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java-21-f97316?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 21" />
  <img src="https://img.shields.io/badge/Spring_Boot-3.3.5-22c55e?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot 3.3.5" />
  <img src="https://img.shields.io/badge/Redis-7-e11d48?style=for-the-badge&logo=redis&logoColor=white" alt="Redis 7" />
  <img src="https://img.shields.io/badge/MongoDB-7-10b981?style=for-the-badge&logo=mongodb&logoColor=white" alt="MongoDB 7" />
</p>

# API Rate Limiter Service (Java)

A production-style rate limiting service built with Java and Spring Boot.  
It supports JWT and API key auth, Redis-backed token buckets, graceful fallback mode, and a built-in dashboard.

## Table of Contents

- [Why This Project](#why-this-project)
- [Key Features](#key-features)
- [Architecture](#architecture)
- [Quick Start (Local)](#quick-start-local)
- [Run with Docker Compose](#run-with-docker-compose)
- [Environment Variables](#environment-variables)
- [API Guide](#api-guide)
- [Rate Limit Defaults](#rate-limit-defaults)
- [Benchmarking](#benchmarking)
- [Validation](#validation)
- [Project Structure](#project-structure)
- [Render Deployment](#render-deployment)

## Why This Project

- Demonstrates realistic API throttling behavior using the `TOKEN_BUCKET` algorithm.
- Uses Redis Lua operations for atomic distributed limiting.
- Falls back to in-memory lock-free limiting when Redis is unavailable.
- Tracks usage analytics for visibility and debugging.
- Includes web pages for login, registration, and user dashboard.

## Key Features

- JWT auth (`Authorization: Bearer <token>`) and API key auth (`x-api-key`).
- Tier-based limits: `FREE`, `PRO`, `ENTERPRISE`, `UNLIMITED`.
- Optional tier expiry with automatic downgrade to `FREE`.
- Endpoint cost weighting (`/api/data` cost `1`, `/api/heavy-data` cost `5`).
- Rate-limit headers (`X-RateLimit-*`) and `Retry-After` on throttling.
- Async batched analytics writes for throughput.

## Architecture

```mermaid
flowchart LR
    Client[Client or Dashboard] --> App[Spring Boot API + Web]
    App --> Auth[JWT and API Key Auth]
    App --> Limiter[Token Bucket Service]
    Limiter --> Redis[(Redis Lua Atomic Ops)]
    Limiter --> Fallback[In-Memory Fallback]
    App --> Mongo[(MongoDB Analytics + Users)]
```

## Quick Start (Local)

### Prerequisites

- Java 21
- Maven 3.9+
- Redis (local)
- MongoDB (local)

### 1. Configure environment

Copy `backend-java/.env.example` to `backend-java/.env` and set at least:

```env
JWT_SECRET=replace_with_a_long_random_secret
```

### 2. Start the app

```bash
cd backend-java
mvn spring-boot:run
```

PowerShell:

```powershell
cd backend-java
mvn spring-boot:run
```

### 3. Open the app

- Dashboard: `http://localhost:5001/dashboard`
- Health: `http://localhost:5001/health`

## Run with Docker Compose

### 1. Prepare environment

Create `backend-java/.env` from `backend-java/.env.example`.

### 2. Build and start

```bash
docker compose -f docker-compose.prod.yml up -d --build
```

### 3. Verify

```bash
docker compose -f docker-compose.prod.yml ps
curl http://localhost:8080/health
```

### 4. Access

- Dashboard: `http://localhost:8080/dashboard`
- Health: `http://localhost:8080/health`

### 5. Stop

```bash
docker compose -f docker-compose.prod.yml down
```

Remove volumes:

```bash
docker compose -f docker-compose.prod.yml down -v
```

## Environment Variables

`backend-java/.env.example` includes these defaults:

```env
PORT=5001
MONGO_URI=mongodb://127.0.0.1:27017/api-rate-limiter
REDIS_URL=redis://127.0.0.1:6379
SPRING_REDIS_URL=redis://127.0.0.1:6379
JWT_SECRET=change_this_secret
CORS_ORIGIN=http://localhost:5001
OPEN_BROWSER_ON_STARTUP=true
STARTUP_PAGE=/dashboard
ANALYTICS_BATCH_SIZE=250
ANALYTICS_FLUSH_INTERVAL_MS=500
REDIS_POOL_MAX_ACTIVE=64
REDIS_POOL_MAX_IDLE=32
REDIS_POOL_MIN_IDLE=8
```

## API Guide

### Auth endpoints

- `POST /auth/register`
- `POST /auth/login`
- `GET /auth/me`
- `POST /auth/rotate-api-key`

### Protected endpoints

- `GET /api/data`
- `GET /api/heavy-data`
- `GET /api/analytics`
- `GET /api/analytics/summary`

### Health endpoint

- `GET /health`

### Example flow

Register:

```bash
curl -X POST http://localhost:5001/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"user@example.com","password":"password123"}'
```

Login:

```bash
curl -X POST http://localhost:5001/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"user@example.com","password":"password123"}'
```

Call protected API with JWT:

```bash
curl http://localhost:5001/api/data \
  -H "Authorization: Bearer <JWT_TOKEN>"
```

Call protected API with API key:

```bash
curl http://localhost:5001/api/data \
  -H "x-api-key: <API_KEY>"
```

## Rate Limit Defaults

Algorithm: `TOKEN_BUCKET`

Tier defaults (capacity refills continuously over one hour):

| Tier | Capacity | Refill rate |
|---|---:|---:|
| `FREE` | 100 | 100/hour |
| `PRO` | 1000 | 1000/hour |
| `ENTERPRISE` | 10000 | 10000/hour |
| `UNLIMITED` | effectively unlimited | unlimited |

Request cost defaults:

| Endpoint | Cost |
|---|---:|
| `GET /api/data` | 1 |
| `GET /api/heavy-data` | 5 |
| other routes | 1 |

## Benchmarking

Benchmark scripts and profiling docs are in `backend-java/benchmarks`.

Quick run:

```powershell
cd backend-java/benchmarks
.\run-k6.ps1 -JwtToken "<YOUR_JWT>" -Profile highperf -Endpoint "/api/data"
```

Main benchmark docs:

- `backend-java/benchmarks/README.md`
- `backend-java/benchmarks/results/RESULT_TEMPLATE.md`
- `backend-java/benchmarks/profiling/PROFILING_GUIDE.md`

## Validation

```bash
cd backend-java
mvn -q test
mvn -q -DskipTests package
```

## Project Structure

- `backend-java/` - Spring Boot app (API + Thymeleaf pages)
- `backend-java/benchmarks/` - k6 and ApacheBench scripts, reports, profiling guides
- `.github/workflows/ci.yml` - CI workflow for test + package checks
- `docker-compose.prod.yml` - Production-style local stack (Mongo, Redis, backend)
- `render.yaml` - Render Blueprint deployment

## Render Deployment

`render.yaml` is included for Render Blueprint deployment.

Expected environment variables:

- `JWT_SECRET`
- `MONGO_URI`
- `REDIS_URL`
- `SPRING_REDIS_URL`
- `CORS_ORIGIN` (optional)
- `OPEN_BROWSER_ON_STARTUP=false` (recommended on hosted infra)
