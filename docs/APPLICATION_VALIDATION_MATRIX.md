# Application Contracts & Validation Matrix (M3-T01 / Issue #13)

This document maps the exact request/response DTOs, field boundaries, error codes, and structured-data precedence rules for **Routes 6–9** of [API_CONTRACT.md](API_CONTRACT.md) and aligns them with [V1__create_core_schema.sql](../src/main/resources/db/migration/V1__create_core_schema.sql).

## 1. DTO-to-Route Mapping (`com.smarthiring.applications`)

| Route | Method & Path | Request DTO | Success Response DTO |
| --- | --- | --- | --- |
| 6 | `POST /api/v1/jobs/{job_id}/applications` | `ApplicationSubmissionRequest` | `ApplicationAcceptedResponse` (`202`) |
| 7 | `POST /api/v1/jobs/{job_id}/applications/upload` | `ApplicationUploadRequest` | `ApplicationAcceptedResponse` (`202`) |
| 8 | `POST /api/v1/jobs/{job_id}/applications/batch` | `BatchApplicationRequest` | `BatchApplicationResponse` (`202`) |
| 9 | `GET /api/v1/applications/{application_id}` | Path `application_id` | `ApplicationViewResponse` (`200`) |

## 2. Field Validation Matrix

| Field | Required | Boundary / Rule | HTTP Status | Error Code |
| --- | --- | --- | --- | --- |
| Request JSON syntax | Yes (Routes 6, 8) | Valid UTF-8 JSON syntax, no trailing tokens, no duplicate JSON keys | `400` | `INVALID_JSON` |
| Request body shape / types | Yes (Routes 6, 8) | Non-empty JSON object matching known schema types (no string/boolean-to-number coercion); unknown JSON properties are ignored on request DTOs (consistent with `POST /api/v1/jobs`) | `400` | `INVALID_BODY` |
| String fields (`NUL` safety) | All strings | No NUL bytes (`\u0000`); lengths measured in Unicode code points | `422` | Field-specific `422` |
| `application_id` | Optional | Non-blank, 1–64 chars when provided | `422` | `INVALID_APPLICATION` |
| `candidate` | Yes | Non-null object | `422` | `INVALID_APPLICATION` |
| `candidate.name` | Yes | Non-blank, 1–120 chars (trimmed) | `422` | `INVALID_APPLICATION` |
| `candidate.email` | Yes | Valid email syntax, <= 254 chars; normalized lowercase | `422` | `INVALID_EMAIL` |
| `candidate.phone` | Optional | <= 40 chars | `422` | `INVALID_APPLICATION` |
| `candidate.location` | Optional | <= 120 chars | `422` | `INVALID_APPLICATION` |
| `cv_text` | Yes (Routes 6, 8) | Non-blank, 1–100,000 chars | `422` / `413` | `INVALID_APPLICATION` / `CV_TOO_LARGE` |
| `skills` | Optional | Array of non-blank strings | `422` | `INVALID_SKILLS` |
| `years_experience` | Optional | Numeric in `[0, 60]` | `422` | `INVALID_EXPERIENCE` |
| `education` | Optional | `NONE`, `HIGH_SCHOOL`, `BACHELOR`, `MASTER`, `PHD` | `422` | `INVALID_EDUCATION` |
| `submitted_at` | Optional | ISO-8601 UTC (missing timezone treated as UTC) | `422` | `INVALID_APPLICATION` |
| Upload `cv` file size | Yes (Route 7) | `1 .. 5,242,880` bytes (max 5 MB) | `422` / `413` | `INVALID_APPLICATION` / `CV_TOO_LARGE` |
| Upload `cv` file type | Yes (Route 7) | PDF (`application/pdf`), DOCX (`application/vnd.openxmlformats-officedocument.wordprocessingml.document`), TXT (`text/plain`) matching extension | `415` | `UNSUPPORTED_CV_TYPE` |
| Batch `applications` count | Yes (Route 8) | `1 .. 1,000` items | `422` / `413` | `INVALID_APPLICATION` / `BATCH_TOO_LARGE` |
| Batch request body size | Yes (Route 8) | `<= 20,971,520` bytes (max 20 MB) | `413` | `BATCH_TOO_LARGE` |
| Batch `errors` response list | Response | Capped at first 10 `{index, code}` items | `202` | — |

## 3. Structured-Data Precedence & Explicit `null` Rules

Per `API_CONTRACT.md` and central contract alignment, structured fields (`skills`, `years_experience`, `education`) **always** take precedence over values extracted from `cv_text`:

| Field | Omitted | Explicit `null` | Explicit Empty / Zero / `NONE` | Explicit Non-Empty Value |
| --- | --- | --- | --- | --- |
| `skills` | Use extracted values, else `[]` | Use extracted values, else `[]` | `[]` -> explicit empty override | Overrides extracted skills (raw values preserved) |
| `years_experience` | Use extracted value, else `0` | Use extracted value, else `0` | `0` -> preserve explicit zero | Overrides extracted experience |
| `education` | Use extracted value, else `NONE` | Use extracted value, else `NONE` | `"NONE"` -> preserve explicit `NONE` | Overrides extracted education |

Required fields (`candidate`, `candidate.name`, `candidate.email`, `cv_text`, and batch `applications`) still reject `null` with their exact contract error codes (`422 INVALID_APPLICATION`, `422 INVALID_EMAIL`, or `400 INVALID_BODY`), and `null` elements inside `skills` are rejected with `422 INVALID_SKILLS`.

## 4. ApplicationView State Invariants (Route 9)

- When `processing_status` is `QUEUED` or `FAILED`: `score`, `rank`, `breakdown`, `scored_version`, and `scored_at` must be `null`.
- When `processing_status` is `SCORED`: `score` is in `[0, 100]`, `scored_version >= 1`, and `scored_at` is non-null.
- When `knocked_out` is `true`: `rank` must be `null`.

## 5. Central Contract Alignment Decisions

- **Unknown JSON properties:** Ignored on application request DTOs (`ApplicationSubmissionRequest`, `CandidateDto`, `BatchApplicationRequest`, and `ApplicationJsonCodec`), consistent with `POST /api/v1/jobs`. Strict validation of malformed JSON, duplicate keys, trailing tokens, known-field types, required fields, education values, and numeric/length ranges is preserved. Unknown properties cannot bypass required-field validation.
- **Explicit `null` on optional fields:** Explicit `null` on optional structured fields (`skills`, `years_experience`, `education`) falls back to extracted CV values or contract defaults, while explicit `[]`, `0`, and `"NONE"` act as explicit overrides. Required fields continue to reject `null`.
- **Skill normalization ownership:** M3 (`#13`) owns raw input validation and structured-data precedence, preserving submitted skill strings at the M3 boundary. M4 (`#19`) owns canonical skill normalization, alias mapping, and deduplication for scoring so duplicate normalized skills never inflate scores or matched-skill counts. `ApplicationView.skills` public representation remains a separate M3/M4/M5 coordination decision.
