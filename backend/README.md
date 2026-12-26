# Stardive Gemini Live Token Backend

This lightweight Node.js service keeps `GEMINI_API_KEY` strictly on the backend and mints short-lived, constrained ephemeral tokens (`v1alpha/auth_tokens`) for `models/gemini-4-live` so the Android app never embeds or stores your Gemini API key.

## Run Locally (Node 22+)

```bash
export GEMINI_API_KEY="your-key-here"
node backend/server.mjs
```

On the Android emulator, use backend URL `http://10.0.2.2:8787`.
For physical devices or production, deploy to Cloud Run (or any HTTPS host) with `GEMINI_API_KEY` set as a server secret.

## Endpoints

- `GET /health` — Readiness and configured model info.
- `POST /api/live/token` — Mints a single-use ephemeral token constrained to `models/gemini-4-live` with `AUDIO` modality and returns `{ token, wsUrl, model, expireTime, newSessionExpireTime }`.

## Run Backend Tests

```bash
node --test backend/server.test.mjs
```
