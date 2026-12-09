# AI Incident Triage Assistant

A Spring Boot REST service for on-call engineers. It ingests production incidents (logs and stack traces), finds
similar past incidents using embeddings, and uses a local LLM with retrieval over past incidents and runbooks to
suggest a likely root cause and fixes, **with references to the sources it used**. If nothing relevant is retrieved it
says "insufficient data" instead of guessing.

Everything is free and local: Ollama (models), PostgreSQL + pgvector (Docker), Testcontainers, GitHub Actions.
No paid APIs, no cloud, all demo data is synthetic.

## What it does

| Capability | Endpoint |
|---|---|
| Submit an incident. Text is normalized, embedded, stored; similar past incidents are returned with scores | `POST /api/incidents` |
| List (filters: `service`, `severity`, `status`) and fetch one | `GET /api/incidents`, `GET /api/incidents/{id}` |
| Similar past incidents only (no LLM call) | `GET /api/incidents/{id}/similar` |
| Triage: retrieve incidents and runbook chunks, build a grounded prompt, call the LLM, return validated JSON | `POST /api/incidents/{id}/triage` |
| Record the real root cause and fix, so future triage improves | `POST /api/incidents/{id}/resolution` |
| Upload a runbook (`.md` / `.txt`): chunked and embedded | `POST /api/runbooks` |
| Set service and/or severity of an incident afterwards | `PATCH /api/incidents/{id}` |
| See service/severity detected in an incident's logs (read-only) | `GET /api/incidents/{id}/suggestions` |
| Import real incidents from a `.csv` or `.json` file (validate first with `dryRun=true`) | `POST /api/incidents/import` |
| Load 30 synthetic incidents and 3 runbooks; repair the search index | `POST /api/admin/seed`, `POST /api/admin/reindex` |

## Web UI (Angular)

A small Angular 21 app in `frontend/` (standalone components, signals, plain CSS, no UI library):

- **Incidents:** list with service, severity and status filters.
- **New incident:** submit form with the same limits as the API, and a note to paste only the relevant log lines.
- **Import:** upload a `.csv` or `.json` file. *Check file* is a dry run that saves nothing; *Import* saves, and both show the report (counts and row-numbered problems).
- **Incident detail:** similar past incidents with scores, a **Run triage** button (root cause, fixes, confidence, clickable
  references, and a clear "not enough data" message), and a form to record the resolution.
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
| 404 | unknown incident or path |
| 409 | incident already resolved |
| 413 | request larger than 1 MB |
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

## Configuration (`application.yml`)

| Property | Default | Meaning |
|---|---|---|
| `spring.ai.ollama.chat.options.model` / `.format` | `llama3.2` / `json` | chat model; JSON mode |
| `spring.ai.ollama.embedding.options.model` | `nomic-embed-text` | embedding model (must produce 768 dims; see migration `V2`) |
| `triage.similarity.top-k` / `min-score` | `5` / `0.68` | similar incidents returned and the cosine similarity floor |
| `triage.retrieval.runbook-top-k` / `runbook-min-score` | `3` / `0.70` | runbook chunks given to the LLM |
| `triage.chunking.max-chars` / `overlap-chars` | `800` / `100` | runbook chunk size and overlap |
| `triage.import.max-rows` | `1000` | a file with more rows is rejected (each row costs one embedding call) |
| `triage.limits.max-request-bytes` | `1048576` | requests above this get 413 before parsing |
| `DB_URL`, `DB_USER`, `DB_PASSWORD`, `OLLAMA_URL` | localhost values | environment overrides |
| `SPRING_PROFILES_ACTIVE=json` | off | one JSON object per log line |

The similarity thresholds were **calibrated on real `nomic-embed-text` scores** using 40 synthetic incidents in 8 failure
categories (same category = related; wording differs, they are not paraphrases):

- Incidents (0.68): same-category pairs score 0.54-0.81 (median 0.67); the highest unrelated pairs reach 0.70-0.74. At
  0.68, 83% of incidents get at least one related result and lists are 90% precise. Lower thresholds add almost no
  coverage but double the noise; higher ones empty most lists (at the earlier 0.72, 47% of incidents got no results).
- Runbooks (0.70): the right runbook scores 0.68-0.85, wrong ones at most 0.70 (92% precision, 80% recall).

Re-check them if you change the embedding model, the normalizer or the runbooks:
`mvn test -Dtest=ThresholdCalibrationOllamaIT -Deval.ollama=true` prints the score distributions and fails if the
configured thresholds stop meeting the targets.

## Tests

```bash
mvn verify       # unit + integration tests + coverage gate (needs Docker running; no Ollama, no network AI)
```

| Layer | What | How |
|---|---|---|
| Unit | log normalization, chunking, prompt building, LLM JSON parsing/validation (including malformed output), triage orchestration, retrieval, similarity, seed, vector adapter | JUnit 5 + Mockito; the LLM and vector store are mocked |
| Integration | submit -> similar -> triage -> resolve, runbook upload and rollback, error handling, seeding, log contents | Spring Boot Test + Testcontainers (`pgvector/pgvector:pg16`) with a **deterministic fake embedding** and a **stub chat model** |
| Threshold calibration | 40 incidents in 8 categories scored with the real model; unit-tested `ThresholdSelector` (precision-floor rule, AUC) runs in CI | `ThresholdCalibrationOllamaIT` (opt-in, needs Ollama) |
| Retrieval evaluation | 10 labelled incidents (5 similar pairs) + 3 runbooks: is the right partner in the top 3? recall@3 and MRR, with a score table | `RetrievalEvaluationIT` (fake embedding, runs in CI); `RetrievalEvaluationOllamaIT` (real Ollama, opt-in) |
| Frontend | 50 Jasmine/Karma specs: API client, error formatting, list/filters, form, import page (dry run, report, errors, double-click guard), detail page (similar, triage incl. insufficient data and errors, resolution) | `HttpTestingController` replaces the backend; runs in CI |
| Coverage gate | JaCoCo: service package at least 90% lines and 80% branches (currently 100% / 92%) | enforced in `mvn verify` and in CI |

## CI

`.github/workflows/ci.yml` runs on every push and pull request: `mvn verify` (all tests and the coverage gate),
then a Docker image build with `push: false`. There is no deploy job.

## Project layout

```
src/main/java/com/incidenttriage/
  web/        controllers, request/response records, GlobalExceptionHandler, request-id and size-limit filters
  service/    IncidentService, SimilarityService, RetrievalService, TriageService, RunbookService, SeedService
  llm/        LlmClient (interface), SpringAiLlmClient, PromptBuilder, TriageResponseParser, TriageResult
  vector/     VectorIndex (interface), SpringAiVectorIndex
  normalize/  LogNormalizer         chunk/  MarkdownChunker        seed/  demo-data loader
  domain/     entities and plain records     repository/  Spring Data repositories
frontend/                           Angular UI (src/app: one file per screen + api client)
src/main/resources/
  prompts/    triage-system.txt, triage-user.txt, triage-retry.txt   (prompt wording lives in files)
  db/migration/  Flyway SQL        seed/  incidents.json + runbooks (synthetic)
docs/INTERVIEW_NOTES.md             design decisions, alternatives, interview Q&A
```

## Honest status

- Verified with the real models (`llama3.2`, `nomic-embed-text` via Ollama 0.40 on a 18 GB Mac): retrieval evaluation
  recall@3 = 1.00 and MRR = 1.00; seeding takes about 2 seconds; a triage call takes 7-10 seconds and returned valid
  JSON on the first attempt, citing a retrieved incident and a retrieved runbook chunk.
- Running the real model found a bug the fake embedding could not: with the original runbook threshold (0.45) an
  unrelated incident still pulled in three runbook chunks, the model cited an id it was not given, and the user got a
  502. Raising the thresholds from the measured scores fixed it: that incident now gets "insufficient data" with no
  model call.
- Answer *quality* was checked on one case by reading it, not measured: the 3B model's answers are plausible and
  grounded but generic. Confidence tends to be LOW or MEDIUM.
- The GitHub Actions workflow is syntax-checked but not run on GitHub.
- No authentication, and the admin endpoints are open: this is a local demo.
