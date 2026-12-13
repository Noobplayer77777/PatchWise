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
pnpm dev
```

Open `http://localhost:5173`. Requests to `/api/*` are proxied to `http://localhost:8080`.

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
