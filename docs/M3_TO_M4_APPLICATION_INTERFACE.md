# M3-to-M4 Application Contract Interface (Issue #13 -> Issue #19+)

> **Integration Status:** Contract-level specification and reusable fixtures only. **Real M4 integration is NOT claimed** until Issue `#19` (and downstream scoring artifacts owned by `Mohammedhany74`) are implemented and verified.

This document defines the exact handoff boundary between **M3 (Application Ingestion & Contracts, `ahmedtaha808`)** and **M4 (Scoring Engine, `Mohammedhany74`)** based on [API_CONTRACT.md](API_CONTRACT.md) and the Issue `#13` Java contracts in `com.smarthiring.applications`.

## 1. Handoff Model (`ResolvedApplicationProfile`)

M3 produces a validated `ResolvedApplicationProfile` (resolved via `ApplicationStructuredDataResolver.resolve(...)`) containing:

| Field | Java Type | Guarantee from M3 |
| --- | --- | --- |
| `applicationId` | `String` (nullable prior to server UUID generation in `#14`) | Non-blank, `<= 64` code points, no NUL bytes when present |
| `candidateName` | `String` | Non-blank, trimmed, `1..120` code points, no NUL bytes |
| `normalizedEmail` | `String` | Valid email syntax, trimmed, lowercased (`Locale.ROOT`), `<= 254` code points |
| `phone` | `String` (nullable) | `<= 40` code points, no NUL bytes when present |
| `location` | `String` (nullable) | `<= 120` code points, no NUL bytes when present |
| `cvText` | `String` | Non-blank, `1..100,000` code points, no NUL bytes |
| `effectiveSkills` | `List<String>` (never `null`, immutable) | Every entry is non-null, non-blank, no NUL bytes; raw strings preserved |
| `effectiveYearsExperience` | `BigDecimal` (never `null`) | Within `[0, 60]` (supports decimal values such as `2.5`) |
| `effectiveEducation` | `EducationLevel` (never `null`) | One of `NONE(0)`, `HIGH_SCHOOL(1)`, `BACHELOR(2)`, `MASTER(3)`, `PHD(4)` |
| `submittedAt` | `Instant` | Parsed UTC instant (missing timezone suffix treated as UTC) |

## 2. Structured-Data Precedence & Null/Empty Semantics

M3 enforces the contract precedence rule before M4 scores an application:

| Input State in Request JSON | M3 Resolution Behavior | Value Passed to M4 |
| --- | --- | --- |
| Optional field omitted (`skills`, `years_experience`, `education`) | Fall back to `ExtractedCvData` (from `#17`), else contract default | Extracted value or `[]` / `0` / `NONE` |
| Explicit `null` on optional field (`"skills": null`, `"years_experience": null`, `"education": null`) | Fall back to `ExtractedCvData` (from `#17`), else contract default | Extracted value or `[]` / `0` / `NONE` |
| Explicit empty array (`"skills": []`) | Explicit empty override (ignores CV-extracted skills) | `List.of()` (empty list) |
| Explicit zero (`"years_experience": 0`) | Explicit zero override (ignores CV-extracted experience) | `BigDecimal.ZERO` |
| Explicit `"education": "NONE"` | Explicit `NONE` override (ignores CV-extracted education) | `EducationLevel.NONE` |
| Explicit non-empty values | Overrides CV-extracted values | Exact validated structured values (raw submitted skills preserved) |
| Explicit `null` on required fields (`candidate`, `candidate.name`, `candidate.email`, `cv_text`, batch `applications`) | Rejected at validation boundary | `422` (`INVALID_APPLICATION` / `INVALID_EMAIL`) or `400` (`INVALID_BODY`) |

## 3. Division of Responsibilities

| Concern | Owner | Scope |
| --- | --- | --- |
| JSON syntax/schema decoding (`400`), length/size/MIME limits (`413`, `415`), field validation (`422`) | **M3 (`#13`)** | `ApplicationJsonCodec`, `ApplicationContractValidator` |
| Structured-data precedence (`skills`, `years_experience`, `education`) | **M3 (`#13`, `#17`)** | `ApplicationStructuredDataResolver` |
| Email lowercasing & ISO-8601 UTC timestamp parsing | **M3 (`#13`)** | `ApplicationContractValidator.normalizeEmail`, `ApplicationTimestampParser` |
| Skill normalization (lowercase, trim, alias table: `js`->`javascript`, `ts`->`typescript`, `k8s`->`kubernetes`, `postgres`->`postgresql`, `node`/`node.js`/`nodejs`->`nodejs`, `golang`->`go`, `c#`/`csharp`->`csharp`) | **M4 (`#19`)** | M4 scoring module (`com.smarthiring.scoring`) |
| Weighted skill matching (`0.85 * required + 0.15 * nice`), `matched_skills`, `missing_skills` | **M4 (`#19`)** | M4 scoring module |
| Experience & education scoring (`min(1, y/min_y)`, `min(1, level/min_level)`) | **M4 (`#20`)** | M4 scoring module |
| TF-IDF & cosine similarity (`text_similarity`) | **M4 (`#21`)** | M4 scoring module |
| Final 0–100 score rounding (2 decimals) and `must_have` knockout evaluation | **M4 (`#22`)** | M4 scoring module |

## 4. Reusable Contract Fixtures for M4

Located under `src/test/resources/contracts/applications/m4-handoff/`:

- `m4-structured-override.json` — Explicit structured `skills`, `years_experience`, and `education` that intentionally conflict with `cv_text`.
- `m4-alias-and-duplicate-skills.json` — Candidate submitting mixed-case skill aliases and duplicates (`"JS"`, `"javascript"`, `"Node.js"`, `"nodejs"`, `"k8s"`, `"Postgres"`, `"golang"`, `"C#"`) to test M4 `#19` normalization and deduplication.
- `m4-minimal-defaults.json` — Minimal submission with optional structured fields omitted (`skills`, `years_experience`, `education`).
- `m4-zero-and-empty-override.json` — Explicit `"skills": []`, `"years_experience": 0`, `"education": "NONE"` overriding CV content.

## 5. Confirmed Ownership & Remaining Coordination

1. **Skill normalization & deduplication ownership (Confirmed):**
   - **M3 (`#13`)** owns raw input validation and structured-data precedence, preserving submitted skill values at the M3 contract boundary.
   - **M4 (`#19`)** owns canonical skill normalization, alias mapping, and deduplication for scoring; duplicate normalized skills (e.g. `"JS"` and `"javascript"`) must never inflate scores or matched-skill counts.
2. **Explicit `null` and unknown JSON properties (Confirmed):**
   - Optional structured fields with omitted or explicit `null` values fall back to CV-extracted values or contract defaults (`[]`, `0`, `NONE`), whereas explicit `[]`, `0`, and `"NONE"` override CV extraction. Required fields continue to reject `null`.
   - Unknown JSON properties on application request DTOs are ignored (consistent with `POST /api/v1/jobs`), while malformed JSON, duplicate keys, trailing tokens, invalid known-field types, required fields, and out-of-range values remain strictly rejected.
3. **`ApplicationView.skills` representation (Deferred coordination):**
   - Whether `ApplicationView.skills` returns canonical deduplicated skills or raw submitted values remains a separate M3/M4/M5 coordination decision and is not silently altered in Issue `#13`.
