# DalalAI — Autonomous Financial Intelligence Platform

A **multi-agent AI system** in Java that autonomously monitors a watchlist of **NSE (India)**
companies, detects risk signals with AI, generates analyst-grade PDF reports, and fires smart
alerts — **without a human touching anything**. Pipeline activity streams **live** to the
dashboard, and every company has a drill-down with price-trend history.

> Built for the DalalAI initiative as an end-to-end, IC-owned AI product:
> requirements → design → development → testing → deployment → support.

---

## What it does

Every scheduled run (default 08:00 on weekdays), four cooperating agents execute a pipeline:

```
 ┌──────────────────┐   ┌──────────────────┐   ┌──────────────────┐   ┌──────────────────┐
 │  1. DATA          │   │  2. RISK          │   │  3. REPORT        │   │  4. ALERT         │
 │     COLLECTOR     │──▶│     ANALYZER      │──▶│     GENERATOR     │──▶│     & NOTIFY      │
 │                   │   │                   │   │                   │   │                   │
 │ Quotes, news      │   │ Claude AI scores  │   │ Charts + HTML/PDF │   │ Slack + email on  │
 │ Redis cache+limit │   │ risk & anomalies  │   │ analyst brief     │   │ threshold breach  │
 └──────────────────┘   └──────────────────┘   └──────────────────┘   └──────────────────┘
          │                       │                       │                       │
          └───────────────────────┴───────────┬───────────┴───────────────────────┘
                                               ▼
                              MongoDB  (full audit trail: snapshots,
                              analyses, reports, alerts, pipeline runs)
```

- **Data Collector** — fetches a live quote + recent news per company. Quotes are cached
  in **Redis** (5-min TTL) and outbound API calls are **rate-limited via Redis** counters.
- **Risk Analyzer** — sends each snapshot to **Anthropic Claude** (via Spring AI) for a
  structured risk score (0–100), signals, sentiment and a recommendation.
- **Report Generator** — renders **JFreeChart** charts into a **Thymeleaf** HTML brief and
  exports it to **PDF**.
- **Alert Agent** — evaluates thresholds (price move, volume spike, AI risk score) and
  delivers a digest to **Slack** and/or **email**.

Every run is recorded in MongoDB as a `PipelineRun` with a stage-by-stage trace.

## Live dashboard & drill-downs

- **Live activity feed** — the dashboard subscribes to a Server-Sent Events stream
  (`/api/pipeline/stream`); as a run executes you watch each agent light up and per-company
  events appear in real time (*"Collected RELIANCE → Analyzed: risk 63 → ⚠ alert"*), then it auto-refreshes.
- **Company drill-down** (`/company/{symbol}`) — price-trend chart, the latest AI assessment,
  full snapshot history and per-company alert history. Click any watchlist row.
- **Run history** (`/runs`) — every pipeline run with status, duration, stage trace and report links.
- **Distributions** — risk-level and news-sentiment breakdowns across the watchlist.

## Market

Tracks 10 **NSE blue-chips** (RELIANCE, TCS, INFY, HDFCBANK, ICICIBANK, SBIN, BHARTIARTL,
ITC, LT, HINDUNILVR) with prices in **₹ (INR)**. Real-time NSE data needs a paid provider,
so the realistic **simulator** is the default feed; the data source is pluggable (`MarketDataClient`).

## Works out of the box — no API keys required

The platform is fully demonstrable offline:

The platform runs fully offline, and the AI backend is **pluggable** (`finsight.analyzer.provider`):

| Capability | With keys | Without keys (default) |
|---|---|---|
| Market data | Finnhub live API | Built-in **simulator** (realistic NSE/INR quotes + news, with occasional spikes) |
| Risk analysis | **Groq** (free, Llama 3.3 70B) or **Anthropic Claude** | Deterministic **heuristic** analyzer (same output shape) |
| Alerts | Slack + email delivered | Logged to the audit trail |

Set `GROQ_API_KEY` (free — console.groq.com) for AI analysis at zero cost, or `ANTHROPIC_API_KEY`
for Claude. `provider: auto` picks Groq → Claude → heuristic. Add keys in `.env`, no code changes.

---

## Tech stack

- **Java 21**, **Spring Boot 3.4**
- **Spring AI** — pluggable across **Groq** (Llama 3.3 70B), **Anthropic Claude**, or a local heuristic
- **MongoDB** (audit-trail storage), **Redis** (cache + rate limiting)
- **Server-Sent Events** (live pipeline activity stream)
- **Thymeleaf** (dashboard, company drill-down, run history, report templates)
- **openhtmltopdf** + **JFreeChart** (PDF reports with charts)
- **Jsoup** (HTML normalisation / scraping)
- **Resilience4j** (retries), **springdoc-openapi** (Swagger UI)
- **JUnit 5** + **Testcontainers** (real Mongo + Redis in the integration test)

---

## Quick start

### Prerequisites
- Java 21, Maven 3.6+
- Docker (for MongoDB + Redis)

### 1. Start MongoDB + Redis
```bash
docker compose up -d mongo redis
# (also starts mongo-express on http://localhost:8081 to browse the DB)
```

### 2. (Optional) configure keys
```bash
cp .env.example .env
# edit .env to add ANTHROPIC_API_KEY / FINNHUB_API_KEY / Slack / SMTP — all optional
```

### 3. Run
```bash
mvn spring-boot:run
# or: mvn package && java -jar target/finsight-1.0.0.jar
```

### 4. Open the dashboard
- **Dashboard:** http://localhost:8080/
- **Swagger / API docs:** http://localhost:8080/swagger-ui.html

Click **▶ Run Pipeline Now** on the dashboard (or `POST /api/pipeline/run`) to execute
all four agents immediately and watch the watchlist, alerts and reports populate.

To run the pipeline automatically on startup: `PIPELINE_RUN_ON_STARTUP=true mvn spring-boot:run`

---

## API

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/pipeline/run` | Run the full 4-agent pipeline once |
| GET | `/api/pipeline/status` | Whether a run is in progress + last run |
| GET | `/api/runs` | Recent pipeline runs (audit trail) |
| GET | `/api/alerts` | Recent alerts |
| GET | `/api/reports` | Recent reports |
| GET | `/api/reports/{id}/html` | View a report as HTML |
| GET | `/api/reports/{id}/pdf` | Download a report PDF |

---

## Configuration (application.yml / .env)

| Setting | Default | Purpose |
|---|---|---|
| `finsight.pipeline.schedule-cron` | `0 0 8 * * MON-FRI` | Autonomous run schedule |
| `finsight.collector.watchlist` | 10 companies | Companies to monitor |
| `finsight.collector.quote-cache-ttl-seconds` | `300` | Redis quote cache TTL |
| `finsight.collector.rate-limit-per-minute` | `50` | Market-API rate limit (Redis) |
| `finsight.alerts.price-change-percent` | `5.0` | Price-move alert threshold |
| `finsight.alerts.volume-spike-multiple` | `2.0` | Volume-spike alert threshold |
| `finsight.alerts.risk-score-threshold` | `70` | AI-risk alert threshold |

---

## Testing

```bash
mvn test
```

- `HeuristicAnalyzerTest` — pure unit tests of the risk scoring logic.
- `PipelineIntegrationTest` — spins up **real MongoDB + Redis via Testcontainers** and runs
  the entire pipeline, asserting snapshots, analyses and a report are produced.

---

## Project structure

```
src/main/java/com/finsight/
├── agent/          # The 4 agents (DataCollector, RiskAnalyzer, ReportGenerator, Alert)
├── analyzer/       # LLM output model + heuristic fallback analyzer
├── collector/      # Market-data clients, Redis cache & rate limiter
├── config/         # Properties binding, Redis, web/OpenAPI config
├── domain/         # MongoDB documents (audit-trail schema)
├── orchestrator/   # Scheduled pipeline conductor
├── report/         # Chart factory + report view model
├── repository/     # Spring Data MongoDB repositories
├── service/        # Dashboard aggregation
└── web/            # REST API + dashboard controllers
src/main/resources/
├── templates/      # dashboard.html, report.html (Thymeleaf)
└── application.yml
```

---

## Presentation talking points

- **Agentic architecture** — four decoupled, single-responsibility agents coordinated by
  an orchestrator with run-level audit trails and overlap protection.
- **Production concerns, not a toy** — Redis caching + rate limiting, Resilience4j retries,
  graceful degradation (simulator/heuristic fallbacks), health endpoints, Dockerised infra.
- **Real deliverable** — an auto-generated analyst-grade PDF, the kind a junior analyst
  would hand to their manager.
- **Designed for the full lifecycle** — typed configuration, OpenAPI docs, unit +
  Testcontainers integration tests, one-command local deployment.
