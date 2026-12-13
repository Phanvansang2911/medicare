# MediCare V2 - Sprint 3 / Gemini File Search MVP

## Scope

- JWT-authenticated `POST /api/ai/ask` (all signed-in users).
- Reads from **one configured** Gemini File Search Store; no database migration.
- Does **not** read patient medical records or invoke scheduling/appointment APIs.
- Returns answer only when the provider supplies `file_citation` metadata.
- No medical diagnosis, prescription, or personalized treatment. Emergency care is not handled by the assistant.

## Environment (backend process only)

- `GEMINI_API_KEY`: Gemini API key (do NOT commit).
- `GEMINI_FILE_SEARCH_STORE`: Full resource name, e.g. `fileSearchStores/medicare-knowledge-abc123`.
- `GEMINI_MODEL`: optional; defaults to `gemini-3.8-flash`.

Missing key/store => HTTP 503; invalid request => HTTP 400; provider failure => HTTP 502.

## Request

`POST /api/ai/ask` with `Authorization: Bearer <user jwt>` and JSON:

```json
{"question":"Quy trình đặt lịch khám trong tài liệu như thế nào?"}
```

A successful answer follows this shape:

```json
{
  "answer":"...",
  "sources":[{"fileName":"guide.pdf","source":"fileSearchStores/...","pageNumber":3}],
  "grounded":true
}
```

If the provider response has no file citations, `grounded=false` and the system refuses to present unsupported content as grounded.

## Safeguards and limitations

- This MVP uses Google's **Interactions API**, `store=false`, so no conversation state is retained as Interaction objects. Google may still process data under its API terms and File Search documents remain stored separately.
- Input pattern checking blocks obvious emails / telephone numbers but is **not** reliable medical-data de-identification. Do not enter names, records, phone numbers, addresses, identifiers, or patient-specific histories.
- Load only public or explicitly approved, properly licensed medical education materials; do not upload patient records. Validate content provenance and update dates before indexing.
- Source attribution is provider-derived; it does not prove every sentence is clinically correct. Human review remains necessary.
- Rate limiting, audit metadata, resilient retry, UI, upload workflow, and integration/E2E tests are NOT in this MVP.
- Calls may incur usage/indexing costs. Review Google AI Studio limits and billing.

## Docs

- https://aistudio.google.com/docs/file-search
- https://aistudio.google.com/docs/interactions-overview