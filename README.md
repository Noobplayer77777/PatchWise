# PATCHWISE

**Local-first AI-assisted codebase intelligence, intelligent test selection, and isolated patch verification for Java repositories.**

## Problem Statement

When a Java build or test fails, developers lose time manually tracing dependencies across packages, running entire test suites for small edits, and sifting through stack traces without structured repository context. PATCHWISE combines deterministic AST/graph engineering with evidence-backed AI diagnosis and isolated patch verification—running completely locally without sending code or secrets to external services.

## Architecture

```mermaid
flowchart LR
  UI["React + TypeScript Dashboard (Vite :5173)"] -->|/api/*| API["Spring Boot 4.2.0 Modular Monolith (:8080)"]
  API --> ING["Ingestion & JavaParser 21 AST"]
  API --> GRAPH["Dependency Graph & BFS/DFS Impact"]
  API --> TESTS["JUnit 4/5 Test Selection & Maven Runner"]
  API --> DIAG["Failure Diagnosis (Mock / Local Ollama)"]
  API --> PATCH["Unified-Diff Validator & Isolated Worktree Verifier"]
  ING & GRAPH & TESTS & DIAG & PATCH --> PG[("PostgreSQL 18 + Flyway V1–V6")]
```

See [docs/adr-001.md](docs/adr-001.md) for architecture decisions and [docs/demo-script.md](docs/demo-script.md) for a 5-minute presentation script.

## Feature Walkthrough

1. **Repository Ingestion**: Recursively discovers `.java` files (ignoring `.git`, `build`, `target`, `node_modules`, generated files, and symlinks) and extracts packages, imports, types, methods, fields, and source locations while isolating syntax errors.
2. **Dependency Graph & Change Impact**: Builds deterministic `CONTAINS`, `IMPORTS`, `EXTENDS`, `IMPLEMENTS`, `REFERENCES_TYPE`, and `CALLS` edges; supports forward/reverse BFS & DFS traversal, canonical cycle detection, and snapshot/Git revision diffing.
3. **Intelligent Test Selection**: Detects JUnit 4 & JUnit 5 tests, maps tests to production symbols, ranks candidates with configurable weights (`DIRECT`, `TRANSITIVE`, `FULL_SUITE`), executes via safe Maven wrapper commands, and computes measured reduction, recall, and precision.
4. **AI-Assisted Failure Diagnosis**: Parses stack traces (marking external frames unresolved), redacts secrets/tokens, retrieves bounded evidence fragments (`EV-1`, `EV-2`, ...), and validates structured JSON from `mock` or optional local `ollama`—strictly separating **Observed Facts** from **AI Hypotheses**.
5. **Isolated Patch Verification**: Validates unified diffs (rejecting binary, malformed, absolute-path, or `..` traversal patches), verifies clean Git trees, applies diffs only inside detached `git worktree`s or disposable copies, runs `test-compile` → selected tests → optional full suite, and requires explicit human approval (`POST /api/patches/{id}/approve`) before any manual apply.
6. **Dashboard & Analytics**: 7-tab React + TypeScript UI covering Overview, Interactive Dependency Graph, Change Impact, Test Selection, Failure Diagnosis, Patch Verification, and real-data Engineering Analytics.

## Local Setup & Developer Commands

Copy `.env.example` if customizing settings (no real secrets required).

- **One-command local startup** (PostgreSQL 18 on port `5433`, Spring Boot backend on `8080`, Vite frontend on `5173`):
  ```powershell
  .\scripts\start-local.ps1
  ```
- **One-command full test suite** (Backend JUnit/Spring Boot + Benchmark smoke + Frontend Vitest + Vite build):
  ```powershell
  .\scripts\test-all.ps1
  ```
- **One-command benchmark suite**:
  ```powershell
  .\scripts\run-benchmarks.ps1
  ```
- **Optional local Ollama**:
  ```powershell
  ollama serve
  ollama pull qwen2.5-coder:7b
  $env:PATCHWISE_DIAGNOSIS_PROVIDER = 'ollama'
  ```

## Sample End-to-End Workflow

1. Check health (backend, PostgreSQL, optional Ollama): `GET http://localhost:8080/api/health`
2. Ingest `../samples/billing-service`: `POST /api/repositories/ingest`
3. Build dependency graph: `POST /api/repositories/{id}/analyze`
4. Discover tests: `POST /api/repositories/{id}/tests/discover`
5. Select & compare tests: `POST /api/repositories/{id}/tests/compare`
6. Diagnose a failing test: `POST /api/diagnoses`
7. Generate & verify a patch in isolation: `POST /api/diagnoses/{id}/patches` → `POST /api/patches/{id}/verify`

## Measured Benchmark Results (`samples/benchmark-suite/benchmark-config.json` v1.0.0)

Measured on Windows 11 (Java 21.0.12.1, PostgreSQL 18.7, `mock` AI provider):

| Fixture | Files | Nodes / Edges | Parse Time | Graph Time | Impact P / R | Test Sel P / R | Test Reduction | Selected vs Full Exec | Diag Latency | Heap Used |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| `mini-calculator` | 3 | 12 / 15 | 1883 ms (cold) | 501 ms | 1.00 / 1.00 | — | — | — | — | 45 MB |
| `inventory-service` | 4 | 18 / 27 | 297 ms | 324 ms | 1.00 / 1.00 | — | — | — | — | 51 MB |
| `order-platform` | 8 | 26 / 46 | 333 ms | 492 ms | 1.00 / 1.00 | — | — | — | — | 58 MB |
| `billing-service` | 7 | 22 / 31 | 245 ms | 328 ms | 1.00 / 1.00 | 1.00 / 1.00 | 25.00% | 10838 ms vs 10010 ms | 212 ms | 68 MB |

*Note: On small 4-test Maven projects, Maven JVM startup dominates wall-clock test execution time (`10838 ms` vs `10010 ms`), so time reduction becomes significant on larger test suites.*

## Known Limitations

- Intra-repository static AST resolution only; reflection, dynamic proxies, and runtime DI wiring without explicit interface calls are not resolved.
- External Maven build tools other than `mvnw`/`mvnw.cmd` or explicitly configured `patchwise.tests.runner.command` are not supported.
- Diagnosis quality with local `ollama` depends on the chosen model's JSON adherence.
- Verified patches require manual review and application; PATCHWISE never modifies the user's original repository.

## Roadmap

- Multi-module Maven/Gradle build graph integration.
- Bytecode/JaCoCo dynamic coverage fusion for reflection-heavy frameworks.
- Optional cloud LLM provider implementations behind the existing `DiagnosisAiProvider` and `PatchGenerationProvider` interfaces.
