# PATCHWISE

PATCHWISE is a local-first AI-assisted codebase intelligence and debugging platform for Java repositories.

## Repository Layout

- `backend/` — Spring Boot 4.2.0 (Java 21) application, JavaParser ingestion engine, Flyway migrations, and PostgreSQL persistence
- `frontend/` — React + TypeScript + Vite web interface
- `infra/` — Docker Compose and local PostgreSQL 18 configuration
- `samples/` — Fixture Java repositories for parser and ingestion tests (`mini-calculator`, `inventory-service`)

## Local Setup

### 1. Start PostgreSQL (Docker Compose)

```powershell
docker compose -f infra/compose.yml up -d --wait
```

PostgreSQL 18 listens on `localhost:5433` (database `patchwise`, user `patchwise`, password `patchwise`).

### 2. Run Backend Tests & Server

```powershell
cd backend
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot'
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run
```

### 3. Run Frontend

```powershell
cd frontend
pnpm install
pnpm test
pnpm dev
```

Open `http://localhost:5173`. Requests to `/api/*` are proxied to `http://localhost:8080`.

### 4. Optional Local Ollama Setup

```powershell
ollama serve
ollama pull qwen2.5-coder:7b
$env:PATCHWISE_DIAGNOSIS_PROVIDER = 'ollama'
```

## Complete End-to-End Local Demo Workflow

1. **Ingest**: In the dashboard top bar, enter `../samples/billing-service` and click **Ingest & Analyze** (`POST /api/repositories/ingest`, `POST /api/repositories/{id}/analyze`, `POST /api/repositories/{id}/tests/discover`).
2. **Explore Graph & Impact**: Open **Dependency Graph** to filter/inspect nodes and edges, and **Change Impact** to trace downstream files and tests for `src/main/java/com/example/billing/TaxCalculator.java`.
3. **Select & Compare Tests**: Open **Test Selection** to select `DIRECT` or `TRANSITIVE` tests and compare against `FULL_SUITE`.
4. **Diagnose Failure**: Open **Failure Diagnosis**, enter a failing test (`com.example.billing.TaxCalculatorTest#computesTenPercentTax`), and compare **Observed Facts** vs **AI Hypotheses** (`mock` or `ollama`).
5. **Generate & Verify Patch**: Open **Patch Verification**, generate a unified diff, click **Verify in Isolation** (runs compile + selected tests + optional full suite in an isolated Git worktree or disposable copy), and review or manually approve/reject without auto-applying to the original repository.
6. **Analytics**: Open **Analytics** to view measured test-selection runs, failure frequency by module, diagnosis latency, and patch verification success rate.

## API Examples

### Health Check

```powershell
Invoke-RestMethod -Uri 'http://localhost:8080/api/health'
```

### Ingest a Local Java Repository

```powershell
$body = @{ path = '../samples/inventory-service' } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/repositories/ingest' -ContentType 'application/json' -Body $body
```

Example response:

```json
{
  "id": 1,
  "rootPath": "C:\\path\\to\\Patchwise\\samples\\inventory-service",
  "name": "inventory-service",
  "lastIngestedAt": "2026-12-12T17:18:00Z",
  "stats": {
    "totalFiles": 4,
    "parsedFiles": 4,
    "failedFiles": 0,
    "totalTypes": 5,
    "totalMethods": 8,
    "totalFields": 7,
    "totalImports": 9
  },
  "files": [
    {
      "id": 1,
      "relativePath": "src/main/java/com/example/inventory/model/Item.java",
      "packageName": "com.example.inventory.model",
      "parseStatus": "PARSED",
      "errorMessage": null,
      "typeCount": 1,
      "importCount": 1
    }
  ]
}
```

### Get Repository Summary

```powershell
Invoke-RestMethod -Uri 'http://localhost:8080/api/repositories/1'
```

### Get Extracted Repository Symbols (Types, Methods, Fields, Imports)

```powershell
Invoke-RestMethod -Uri 'http://localhost:8080/api/repositories/1/symbols'
```

## Reproducible Test-Selection Benchmark (Phase 3)

With PostgreSQL running (`docker compose -f infra/compose.yml up -d --wait`) and the backend running on port `8080`:

```powershell
# 1. Ingest, analyze graph, and discover tests for samples/billing-service
$ingest = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/repositories/ingest' -ContentType 'application/json' -Body (@{ path = '../samples/billing-service' } | ConvertTo-Json)
$id = $ingest.id
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/repositories/$id/analyze" | Out-Null
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/repositories/$id/tests/discover" | Out-Null

# 2. Compare TRANSITIVE selection vs FULL_SUITE for a TaxCalculator change
$compareBody = @{
  changedFiles = @('src/main/java/com/example/billing/TaxCalculator.java')
  mode = 'TRANSITIVE'
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/repositories/$id/tests/compare" -ContentType 'application/json' -Body $compareBody | ConvertTo-Json -Depth 6
```
