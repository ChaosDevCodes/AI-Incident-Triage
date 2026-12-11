# AI Incident Triage Assistant

A local-first incident triage assistant for on-call engineers. The Spring Boot API and Angular UI let you submit incident
logs, search past incidents and runbooks by meaning, and request a suggested root cause and next steps. Triage answers
include references to the retrieved evidence; when there is not enough relevant context, the assistant says
"insufficient data" rather than inventing an answer.

The default setup uses Ollama for chat and embeddings and PostgreSQL + pgvector for storage, so no paid AI API is
required. The included demo incidents and runbooks are synthetic. By default these services run locally; changing
`OLLAMA_URL` or `DB_URL` can send or store incident data on other systems.

## At a glance

![Incident page: similar past incidents, triage with references, and a rating](docs/img/incident-triage.png)

*Screenshots use made-up sample data (the API is mocked), to show the screens.*

| Insights | Triage accuracy |
|---|---|
| ![Insights: outage clusters, trends, runbook gaps](docs/img/insights.png) | ![Accuracy: verdicts, insufficient-data rate, per-service accuracy](docs/img/accuracy.png) |

```mermaid
flowchart LR
    subgraph In[Where incidents come from]
        UI[Web UI / API]
        AM[Alertmanager and other tools]
        SL[Slack /triage]
    end
    In --> RED[Redact secrets and PII]
    RED --> STORE[(PostgreSQL + pgvector<br/>incidents, runbooks, triage runs)]
    STORE --> RET[Hybrid retrieval<br/>vector + full-text, rank fusion]
    RET --> LLM[Chat model<br/>Ollama, OpenAI-compatible or Anthropic]
    LLM --> ANS[Validated answer with references<br/>or "insufficient data"]
    ANS --> FB[Engineer verdict + real root cause]
    FB --> ACC[Accuracy, trends, runbook gaps]
    ACC -.improves.-> STORE
    ANS --> OBS[Prometheus metrics, Grafana]
```

## What it does

| Capability | Endpoint |
|---|---|
| Submit an incident. Text is normalized, embedded, stored; similar past incidents are returned with scores | `POST /api/incidents` |
| List (filters: `service`, `severity`, `status`) and fetch one | `GET /api/incidents`, `GET /api/incidents/{id}` |
| Similar past incidents only (no LLM call) | `GET /api/incidents/{id}/similar` |
| Triage: retrieve incidents and runbook chunks, build a grounded prompt, call the LLM, return validated JSON | `POST /api/incidents/{id}/triage` |
| Record the real root cause and fix, so future triage improves | `POST /api/incidents/{id}/resolution` |
| Upload a runbook (`.md` / `.txt`): chunked and embedded | `POST /api/runbooks` |
| Rate the latest triage answer (`CORRECT`, `PARTIAL`, `INCORRECT`) | `POST /api/incidents/{id}/triage/feedback` |
| Triage accuracy: verdicts, "insufficient data" rate, overlap with real root causes, per service | `GET /api/stats/triage` |
| Set service and/or severity of an incident afterwards | `PATCH /api/incidents/{id}` |
| See service/severity detected in an incident's logs (read-only) | `GET /api/incidents/{id}/suggestions` |
| Import real incidents from a `.csv` or `.json` file (validate first with `dryRun=true`) | `POST /api/incidents/import` |
| Live triage over Server-Sent Events (progress, raw reply, then the validated result) | `POST /api/incidents/{id}/triage/stream` |
| Groups of open incidents that look like one outage; trends; incidents no runbook covers | `GET /api/insights/clusters`, `/trends`, `/runbook-gaps` |
| Draft a runbook (Markdown) from resolved incidents | `POST /api/incidents/{id}/runbook-draft` |
| Open incidents from Alertmanager or any tool; Slack `/triage` command | `POST /api/webhooks/alertmanager`, `/generic`, `/slack` |
| Load 30 synthetic incidents and 3 runbooks; repair the search index | `POST /api/admin/seed`, `POST /api/admin/reindex` |

## Typical workflow

1. Add operational context by uploading runbooks and importing resolved incidents.
2. Submit an incident with the relevant log lines and stack trace.
3. Review similar incidents, then run triage to get evidence-linked suggestions.
4. Confirm the actual root cause and fix. Recording the resolution makes it available as context for future incidents.

## Web UI (Angular)

A small Angular 21 app in `frontend/` (standalone components, signals, plain CSS, no UI library):

- **Incidents:** list with service, severity and status filters.
- **New incident:** submit form with the same limits as the API, and a note to paste only the relevant log lines.
- **Import:** upload a `.csv` or `.json` file. *Check file* is a dry run that saves nothing; *Import* saves, and both show the report (counts and row-numbered problems).
- **Incident detail:** similar past incidents with scores, a **Run triage** button (root cause, fixes, confidence, clickable
  references, and a clear "not enough data" message), and a form to record the resolution.
- **Run live:** the same triage, shown as it is produced. **Was this answer right?** buttons rate the answer.
- **Insights:** likely-same-outage clusters, trends, recurring root causes, and runbook gaps with a "Draft runbook" action.
- **Accuracy:** verdict-based accuracy, "insufficient data" rate, overlap with real root causes, per service.
- Loading and error states everywhere. Error messages show the backend's text and request id.

```bash
# backend running on :8080 (see below), then:
cd frontend && npm install && npm start      # http://localhost:4200
npm test                                     # Jasmine + Karma, needs Chrome
npm run test:ci                              # same, headless, as in CI
```

The API allows browser calls from `http://localhost:4200` only (`triage.cors.allowed-origins`). Runbook references in a
triage answer are shown as labelled text, not links, because the API has no endpoint to read a single runbook.

## Architecture

```mermaid
flowchart LR
    Client([Engineer / curl]) --> C[Controllers<br/>web]
    C --> S[Services<br/>incident, similarity, retrieval,<br/>triage, runbook, seed]
    S --> N[LogNormalizer]
    S --> K[MarkdownChunker]
    S --> P[PromptBuilder<br/>+ prompt files]
    S --> R[TriageResponseParser]
    S --> L{{LlmClient}}
    S --> V{{VectorIndex}}
    S --> DB[(JPA repositories)]
    L --> SA1[SpringAiLlmClient<br/>ChatModel]
    V --> SA2[SpringAiVectorIndex<br/>VectorStore]
    SA1 --> O[Ollama<br/>llama3.2]
    SA2 --> E[Ollama<br/>nomic-embed-text]
    SA2 --> PG[(PostgreSQL + pgvector<br/>vector_store)]
    DB --> PG2[(PostgreSQL<br/>incidents, runbooks)]
```

The two diamond shapes are interfaces. Business logic depends on them, never on Spring AI directly, so tests replace
the model and the vector store without touching any service code.

### What happens on `POST /api/incidents/{id}/triage`

```mermaid
sequenceDiagram
    participant U as Engineer
    participant T as TriageService
    participant R as RetrievalService
    participant V as pgvector
    participant M as LLM (Ollama)
    U->>T: POST /triage
    T->>R: retrieve(incident)
    R->>V: similar incidents + runbook chunks
    V-->>R: top matches with scores
    alt no resolved incident and no runbook chunk
        T-->>U: "insufficient data" (LLM is NOT called)
    else useful context
        T->>M: grounded prompt (ids, root causes, fixes, runbook text)
        M-->>T: JSON text
        T->>T: parse + validate (schema, cited ids must be in the context)
        opt invalid output
            T->>M: same prompt + what was wrong (one retry only)
        end
        T-->>U: validated JSON, or 502 if still invalid
    end
```

## One-command start (Docker)

```bash
./start.sh        # PostgreSQL + Ollama (downloads the models once) + backend + UI
# then, in another terminal, load the demo data and open http://localhost:4200
curl -X POST localhost:8080/api/admin/seed
```

`start.sh` runs `docker compose --profile full up --build`, which starts five containers: PostgreSQL + pgvector, Ollama,
a one-off `ollama-init` that pulls `llama3.2` and `nomic-embed-text` (later starts skip the download), the backend on
`:8080`, and the Angular UI on `:4200` (served by nginx, the origin the API allows through CORS). The first run builds
two images and downloads a few GB of models. This path has not been exercised in the environment where it was written
(no Docker there), so treat a failure as a bug to report. The manual steps below are the tested route.

The compose project name is pinned (`aiknowledgeassistant`), so moving or renaming this folder keeps the database volume.

## Run it locally

**Prerequisites:** Java 21, Maven 3.9+, Docker, [Ollama](https://ollama.com/download).
(If your default JDK is not 21, point `JAVA_HOME` at a 21 install before running Maven.)

```bash
# 1. PostgreSQL with pgvector
docker compose up -d postgres

# 2. Models (one-time download, a few GB)
ollama pull llama3.2          # chat model
ollama pull nomic-embed-text  # embedding model (768 dimensions)

# 3. Run the app on http://localhost:8080  (Flyway creates the schema on startup)
mvn spring-boot:run

# 4. Load the demo data (30 incidents, 3 runbooks); takes a little while because every text is embedded
curl -s -X POST localhost:8080/api/admin/seed
```

Model names and URLs are configuration, not code: see `spring.ai.ollama.*` in `src/main/resources/application.yml`.

**Everything in Docker instead** (the app container reaches Ollama on your host):

```bash
docker compose --profile app up --build
# or, with Ollama in Docker too:
OLLAMA_URL=http://ollama:11434 docker compose --profile app --profile ollama up --build
docker compose exec ollama ollama pull llama3.2 && docker compose exec ollama ollama pull nomic-embed-text
```

API docs: <http://localhost:8080/swagger-ui.html> (OpenAPI JSON at `/v3/api-docs`).

## API examples

```bash
# Submit an incident. The response includes the closest past incidents and "indexed": true
curl -s -X POST localhost:8080/api/incidents -H 'Content-Type: application/json' -d '{
  "service": "orders-api",
  "severity": "HIGH",
  "title": "Checkout requests failing: database connection pool exhausted",
  "logText": "2024-11-04T09:12:31.204Z ERROR HikariPool-1 - Connection is not available, request timed out after 30000ms (total=50, active=50, idle=0, waiting=41)",
  "stackTrace": "java.sql.SQLTransientConnectionException: HikariPool-1 - Connection is not available\n\tat com.zenith.orders.OrderRepository.findById(OrderRepository.java:64)"
}'
# -> 201 { "id": "...", "status": "OPEN", "normalizedText": "... <TS> ERROR HikariPool-<NUM> ...",
#          "similarIncidents": [ { "incidentId": "...", "title": "...", "status": "RESOLVED", "score": 0.9096 } ],
#          "indexed": true }

# List with filters (page/size are optional; size is capped at 100) and fetch one
curl -s 'localhost:8080/api/incidents?service=orders-api&severity=HIGH&status=OPEN'
curl -s localhost:8080/api/incidents/<id>

# Similar past incidents only (no LLM involved)
curl -s localhost:8080/api/incidents/<id>/similar

# Triage
curl -s -X POST localhost:8080/api/incidents/<id>/triage
# -> 200 { "likelyRootCause": "...", "suggestedFixes": ["..."], "confidence": "MEDIUM",
#          "references": [ { "incidentId": "...", "snippet": "..." }, { "runbookId": "...", "snippet": "..." } ] }
# With nothing relevant retrieved:
#    { "likelyRootCause": "insufficient data", "suggestedFixes": [], "confidence": "NONE", "references": [] }

# Record the real root cause and fix (this is what makes future triage better)
curl -s -X POST localhost:8080/api/incidents/<id>/resolution -H 'Content-Type: application/json' \
  -d '{"rootCause": "A report query held connections for minutes", "fix": "Added a statement timeout and moved the report to a replica"}'

# Import real incidents from a CSV or JSON file (see "Importing your own incidents" below)
curl -s -X POST 'localhost:8080/api/incidents/import?dryRun=true' -F 'file=@examples/incidents-example.csv'   # validate only
curl -s -X POST localhost:8080/api/incidents/import -F 'file=@examples/incidents-example.csv'                 # import

# Upload a runbook (.md or .txt)
curl -s -X POST localhost:8080/api/runbooks -F 'file=@src/main/resources/seed/runbooks/kafka-consumer-lag.md'

# Demo data and index repair
curl -s -X POST localhost:8080/api/admin/seed                # no-op if data already exists
curl -s -X POST 'localhost:8080/api/admin/seed?force=true'   # seed anyway
curl -s -X POST localhost:8080/api/admin/reindex             # re-embed every incident

curl -s localhost:8080/actuator/health
```

### Error format and status codes

Every error, from any layer, has the same JSON shape, including a `requestId` that is also sent back in the
`X-Request-Id` response header (send your own `X-Request-Id` to correlate; unsafe values are replaced):

```json
{ "timestamp": "...", "status": 400, "error": "Bad Request",
  "message": "Validation failed", "requestId": "...", "fieldErrors": { "title": "must not be blank" } }
```

| Status | When |
|---|---|
| 400 | validation failure, malformed JSON, unknown enum value, bad UUID, unsupported runbook type, empty file |
| 401 / 403 | API key missing (401) or wrong (403) when `TRIAGE_API_KEY` is set; webhook token or Slack signature missing/wrong (401), or the webhook or Slack integration is not configured (403) |
| 404 | unknown incident or path |
| 409 | incident already resolved; rating a triage answer when the incident has not been triaged yet |
| 413 | request larger than 1 MB; more than 50 alerts in one Alertmanager call |
| 502 | the LLM answered twice with invalid output (one retry is allowed) |
| 503 | Ollama is unreachable (chat or embedding) |
| 500 | anything unexpected; the message is generic and nothing internal is leaked |

## Importing your own incidents

Use this to load real incident history (an export from your ticket or alerting tool). Imported incidents go through
exactly the same normalize, embed and index path as ones submitted by hand, so they are searchable and usable by triage
straight away. Rows that carry a root cause and a fix are stored as **resolved**: that is the history triage learns from.

```bash
curl -s -X POST 'localhost:8080/api/incidents/import?dryRun=true' -F 'file=@my-incidents.csv'   # check it first
curl -s -X POST localhost:8080/api/incidents/import -F 'file=@my-incidents.csv'
```

**Columns / JSON keys** (case, spaces and underscores are ignored, so `log_text` and `Log Text` work; other columns are
ignored): only `title` is required; `logText`, `stackTrace`, `rootCause`, `fix`, `service` and `severity` are optional.
`severity` is `LOW`, `MEDIUM`, `HIGH` or `CRITICAL` in any case (a value that is given but misspelled is reported, not
dropped). Raw logs often say neither which service nor how severe, so leave them out and set them afterwards on the
incident page, or with `PATCH /api/incidents/{id}` and `{"service":"orders-api","severity":"HIGH"}` (either one alone is fine).
They are not saved automatically: open the incident and the page shows what was **detected in the logs** with its evidence
(`GET /api/incidents/{id}/suggestions`), and you press *Use* then *Save* to confirm.

**What is detected:** a service from `service=x`, `service.name: x`, `"service":"x"`, `app=x` or `application_name=x`; a
severity from `severity=high` (or `sev=`), otherwise from the highest log level found (`WARN`→MEDIUM, `ERROR`→HIGH,
`FATAL`/`CRITICAL`→CRITICAL; `INFO`/`DEBUG` give nothing). Two different service names in one log give no suggestion, and
the word "error" in a sentence does not count (levels are matched in upper case or as `level=error`). A suggestion is
a hint, not a fact: an ERROR line does not always mean a HIGH incident, so you confirm it. `rootCause` and `fix` must be given together. JSON must
be an array of objects. Samples: `examples/incidents-example.csv` and `.json` (synthetic).

**What you get back** is a report, not just "ok":
`{"dryRun":false,"totalRows":2,"imported":2,"resolved":1,"duplicates":0,"skipped":0,"notIndexed":0,"errors":[]}`.
A bad row is skipped and listed with its row number (the header is not counted) and every problem in it; good rows still
import. Re-importing the same file adds nothing (`duplicates`): rows match on service, title, log and stack trace.

**Limits:** the same field limits as the API (`logText` and `stackTrace` 50,000 characters each, `title` 300, ...), at
most 1000 rows, and the file must be under 1 MB. A 1000-line log is roughly 75,000 characters, so it is reported as too
long, never silently cut: trim it to the relevant lines (the last 100 usually include the error). If Ollama is down,
a real import returns 503 and writes nothing; `dryRun=true` still works. If Ollama fails *during* an import,
`notIndexed` counts the incidents that were saved but not embedded: run `POST /api/admin/reindex`.
Imported incidents get today's date as their creation time, because the API has no field for the original timestamp.

## Opening incidents from monitoring and Slack

Disabled until you configure a secret.

```bash
export TRIAGE_WEBHOOK_TOKEN=change-me

# Prometheus Alertmanager: add a webhook receiver pointing at this URL, with the header below.
#   url: http://<host>:8080/api/webhooks/alertmanager     http_config: { authorization / custom header X-Webhook-Token }
# Only firing alerts create incidents (service from the service/app/job/namespace label, severity from the severity label).
# A redelivered alert with the same fingerprint is skipped while its incident is open; resolving the incident frees the key.

# Anything else (PagerDuty rules, Sentry, Grafana, scripts): one JSON incident
curl -s -X POST localhost:8080/api/webhooks/generic -H 'X-Webhook-Token: change-me' -H 'Content-Type: application/json' \
  -d '{"title":"Disk full on db-1","service":"db","severity":"HIGH","logText":"no space left on device"}'
```

**Slack:** create a Slack app with a slash command `/triage` whose request URL is
`https://<public-host>/api/webhooks/slack`, set `SLACK_SIGNING_SECRET` to the app's signing secret and
`TRIAGE_PUBLIC_URL` to where the UI is served (for links). `/triage <paste the error>` opens an incident, acknowledges at
once (Slack allows 3 seconds) and posts the root cause, fixes and a link into the channel when triage finishes. Requests
are verified with Slack's signature (and rejected after 5 minutes); replies are only sent to `hooks.slack.com`. Slack must
be able to reach the server, so a local demo needs a tunnel.

## Choosing the model

Triage answers come from local Ollama by default. Set `TRIAGE_LLM_PROVIDER` to switch only the chat model (embeddings stay
on Ollama, so stored vectors keep one size):

| Provider | Settings |
|---|---|
| `ollama` (default) | `spring.ai.ollama.*`; nothing leaves your machine |
| `openai` | `TRIAGE_LLM_API_KEY`, optional `TRIAGE_LLM_MODEL` (default `gpt-4o-mini`) and `TRIAGE_LLM_BASE_URL` for OpenAI-compatible servers such as vLLM or LM Studio |
| `anthropic` | `TRIAGE_LLM_API_KEY` (required), optional `TRIAGE_LLM_MODEL` (default `claude-haiku-5-5`) |

A hosted provider receives the incident text. Secrets are masked first (see "Privacy"), but check that sending your data
to that provider is allowed. The live-streaming endpoint falls back to one piece for these providers.

## Insights: outages, trends and runbook gaps

The **Insights** page (and `/api/insights/*`) turns the incident history into three views:

- **Clusters** (`GET /api/insights/clusters`): open incidents from the last 24 hours whose similarity is at least
  `triage.insights.cluster-threshold` (0.85) are grouped, single-link, so twenty alerts for one outage read as one item.
  Each incident costs one similarity search, so at most `cluster-max-incidents` (100) are examined.
- **Trends** (`GET /api/insights/trends?days=30`): volume per service and week, average time to resolve, and root causes
  recorded on two or more resolved incidents ("this keeps coming back"). Causes are matched after lower-casing and
  stripping punctuation, so differently worded causes count separately.
- **Runbook gaps** (`GET /api/insights/runbook-gaps`): incidents whose latest triage said "insufficient data".
  `POST /api/incidents/{id}/runbook-draft` writes a Markdown runbook from that incident's resolution and the closest
  resolved incidents. It refuses when nothing is resolved yet, and saves nothing: review it, then upload it as a runbook.

## Live triage (streaming)

`POST /api/incidents/{id}/triage/stream` answers with Server-Sent Events: `status` (retrieving, generating, retrying),
`token` (the model's raw reply piece by piece), then one `result` (the same validated JSON as the normal endpoint) or
`error`. The incident page has a **Run live** button next to **Run triage**. The raw tokens are only progress: the
answer you act on is the validated `result`. The normal endpoint is unchanged.

## Metrics and dashboards

`/actuator/prometheus` exposes `triage_requests_total{outcome}`, `triage_duration_seconds` and
`triage_llm_duration_seconds` (plus the standard JVM and HTTP metrics). Only outcomes and timings are recorded, never
incident text. `docker compose --profile monitoring up -d` starts Prometheus and Grafana; add a Prometheus data source
(`http://prometheus:9090`) and import `ops/grafana/triage-dashboard.json`.

## API keys

Off by default (open local demo). Set `TRIAGE_API_KEY` to require `X-API-Key` on every `/api/**` call, and
`TRIAGE_ADMIN_KEY` to protect `/api/admin/**` separately. Health, metrics and webhooks are not covered (webhooks use
their own token). The UI sends the key from `localStorage.triageApiKey`. A shared key is basic protection for a
trusted network, not user accounts: put it behind HTTPS and an identity-aware proxy for anything more.

## Measuring triage accuracy

Every triage answer is stored (`triage_runs`). After a triage, the incident page asks "Was this answer right?" (Yes,
Partly, No). When the incident is later resolved, the suggested root cause is also compared with the real one by word
overlap (F1). The **Accuracy** page in the UI and `GET /api/stats/triage` report accuracy (a partial counts as half),
how often the model answered "insufficient data", the average overlap, and a per-service breakdown. Overlap measures
wording, not meaning, so use it as a trend next to the human verdicts.

## Hybrid retrieval

Embeddings are good at meaning and weak at exact identifiers (`ORA-00054`, a class name, a hostname). Search therefore
runs two ways and fuses them with reciprocal rank fusion: pgvector cosine similarity, and PostgreSQL full-text search
over the same rows (`content_tsv`, migration V4). Reported scores stay cosine similarities. An incident up to
`triage.hybrid.rescue-margin` below `min-score` is still returned if it also matches on keywords; runbooks are
reordered but never rescued, because their threshold is tuned for precision. Set `triage.hybrid.enabled=false` for
pure vector search. Limit: keyword matching only reorders and rescues incidents that are already among the vector
candidates (the `candidate-pool` best by cosine, down to `rescue-margin` below the threshold). An incident that matches
a keyword exactly but is far from the query in embedding space is not found, because it has no cosine score to report.
The effect on recall@3 and MRR has not been measured yet: run `HybridBenchmarkOllamaIT` (see "Benchmarks") and record
the numbers.

## Privacy: secrets are masked before storage

Logs often contain credentials. Before an incident is stored, embedded or sent to the LLM, `SensitiveDataRedactor`
replaces passwords and `key=value` secrets, bearer tokens, JWTs, cloud/VCS/Slack keys, URL credentials, private key
blocks, emails and card numbers with placeholders such as `<SECRET>` and `<EMAIL>`. Turn it off with
`triage.redaction.enabled=false`. It is pattern based, so it reduces the risk but is not a guarantee.

## Configuration (`application.yml`)

| Property | Default | Meaning |
|---|---|---|
| `spring.ai.ollama.chat.options.model` / `.format` | `llama3.2` / `json` | chat model; JSON mode |
| `spring.ai.ollama.embedding.options.model` | `nomic-embed-text` | embedding model (must produce 768 dims; see migration `V2`) |
| `triage.similarity.top-k` / `min-score` | `5` / `0.68` | similar incidents returned and the cosine similarity floor |
| `triage.retrieval.runbook-top-k` / `runbook-min-score` | `3` / `0.70` | runbook chunks given to the LLM |
| `triage.chunking.max-chars` / `overlap-chars` | `800` / `100` | runbook chunk size and overlap |
| `triage.import.max-rows` | `1000` | a file with more rows is rejected (each row costs one embedding call) |
| `triage.hybrid.enabled` / `candidate-pool` / `rescue-margin` / `rrf-k` | `true` / `20` / `0.05` / `60` | hybrid search (vector + full-text) |
| `triage.insights.cluster-threshold` / `cluster-window-hours` / `cluster-max-incidents` | `0.85` / `24` / `100` | outage clustering |
| `triage.llm.provider` / `model` / `base-url` / `api-key` | `ollama` / empty / empty / empty | chat provider (`TRIAGE_LLM_*`); `timeout-seconds` 60, `max-tokens` 1024 |
| `triage.webhooks.token` / `slack-signing-secret` / `public-url` | empty / empty / `http://localhost:4200` | webhooks are disabled while empty (`TRIAGE_WEBHOOK_TOKEN`, `SLACK_SIGNING_SECRET`, `TRIAGE_PUBLIC_URL`) |
| `triage.security.api-key` / `admin-key` | empty | open demo while empty (`TRIAGE_API_KEY`, `TRIAGE_ADMIN_KEY`) |
| `triage.redaction.enabled` | `true` | mask secrets and personal data before storing, embedding or prompting |
| `triage.cors.allowed-origins` | `http://localhost:4200` | comma-separated browser origins |
| `triage.limits.max-request-bytes` | `1048576` | requests above this get 413 before parsing |
| `DB_URL`, `DB_USER`, `DB_PASSWORD`, `OLLAMA_URL` | localhost values | environment overrides |
| `SPRING_PROFILES_ACTIVE=json` | off | one JSON object per log line |

The similarity thresholds are tuned for the default `nomic-embed-text` model and the included data. Embedding models
and incident collections produce different scores, so evaluate and adjust the thresholds if you change the model,
normalization, or runbooks. The optional calibration test prints score distributions:
`mvn test -Dtest=ThresholdCalibrationOllamaIT -Deval.ollama=true`.

## Tests

```bash
mvn verify       # unit + integration tests + coverage gate (needs Docker running; no Ollama, no network AI)
```

| Layer | What | How |
|---|---|---|
| Backend | Unit and integration coverage for incident flows, retrieval, runbooks, imports, API errors, and persistence | JUnit 5, Mockito, Spring Boot Test, and Testcontainers; AI services are stubbed for repeatable tests |
| Retrieval evaluation | Checks whether known related incidents and runbooks are retrieved | Runs with deterministic test embeddings; optional real-Ollama evaluations are available |
| Backend (no Docker needed) | Redaction, hybrid-search fusion, accuracy statistics, clustering, trends, runbook gaps, API-key filter, webhooks and Slack signature checking, LLM providers (against a local fake HTTP server) | JUnit 5 and Mockito; run with `mvn test -Dtest='*Test'` |
| Frontend | API client and incident list, form, import, insights, accuracy and detail-screen behavior | Jasmine/Karma with mocked HTTP; runs in CI |
| Coverage gate | Service-layer minimums of 90% line and 80% branch coverage | Enforced by `mvn verify` and CI |

## CI

`.github/workflows/ci.yml` runs on every push and pull request, in three jobs:

1. **Backend:** `mvn verify` on Java 21 (all tests and the coverage gate); test and coverage reports are uploaded.
2. **Frontend:** `npm ci`, the Karma/Jasmine specs in headless Chrome, and a production build (Node 22).
3. **Docker image:** builds the backend image with `push: false`, after the backend job passes.

There is no deploy job.

## Project layout

```
src/main/java/com/incidenttriage/
  web/        controllers (incidents, import, runbooks, insights, stats, admin, live triage stream), request/response
              records, GlobalExceptionHandler, filters (request id, size limit, API key), CORS
  service/    IncidentService, IncidentImportService, SimilarityService, RetrievalService, TriageService, RunbookService,
              SeedService, TriageRunService (feedback, accuracy), ClusterService, TrendService, RunbookGapService
  llm/        LlmClient (interface), SpringAiLlmClient, OpenAiCompatibleLlmClient, AnthropicLlmClient, PromptBuilder, ...
  vector/     VectorIndex (interface), SpringAiVectorIndex, JdbcKeywordSearch, RankFusion
  redact/     SensitiveDataRedactor         webhook/  Alertmanager, generic and Slack endpoints
  hints/      service/severity detected in logs        importer/  CSV and JSON file parser
  normalize/  LogNormalizer         chunk/  MarkdownChunker        seed/  demo-data loader
  domain/     entities and plain records     repository/  Spring Data repositories
frontend/                           Angular UI (src/app: one file per screen + api client, API-key interceptor, SSE reader)
src/main/resources/
  prompts/    triage-system.txt, triage-user.txt, triage-retry.txt   (prompt wording lives in files)
  db/migration/  Flyway SQL, V1-V6 (pgvector, core tables, optional service/severity, full-text index,
                 triage runs, incident source ref)        seed/  incidents.json + runbooks (synthetic)
ops/          Prometheus config and Grafana dashboard
examples/     sample import files (CSV and JSON)           docs/img/  README screenshots
start.sh      one-command Docker start (compose "full" profile)
```

## Benchmarks

Numbers for this table come from a run, not from estimates. Cells marked "not run" are waiting for one. Reproduce with
Ollama running and the models pulled:

```bash
mvn test -Dtest=HybridBenchmarkOllamaIT -Deval.ollama=true   # prints these two rows
```

| Embedding model | Search | recall@3 | MRR | median search ms |
|---|---|---|---|---|
| nomic-embed-text | pure vector | not run | not run | not run |
| nomic-embed-text | hybrid (vector + full-text) | not run | not run | not run |

The corpus is the 10 labelled incidents (5 similar pairs) and 3 runbooks used by `RetrievalEvaluationOllamaIT`, so it is
small: a difference of one pair moves recall@3 by 0.1. Triage latency depends on the chat model and your hardware; read it
from `triage_duration_seconds` on the Grafana dashboard rather than from a table here.

## Scope and data handling

This project is intended for local development and demonstrations, not as a production incident-management service.
By default it has no authentication and its administrative endpoints are open. An optional shared API key (see "API
keys") adds basic protection, but there are no user accounts or roles. Do not expose it to an untrusted network.

Incident logs, stack traces, imported files, and uploaded runbooks may contain sensitive information. Use synthetic or
appropriately sanitized data unless you have approval to process the source material. PostgreSQL stores incident and
runbook content, and Ollama receives text for embedding and triage; both use local URLs by default, but can be pointed
at remote services through configuration. Review data retention, access controls, and service locations before using
real incident data.
