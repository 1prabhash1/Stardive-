import test from 'node:test';
import assert from 'node:assert/strict';
import { createLiveBackendServer, buildAuthTokenPayload, DEFAULT_LIVE_MODEL } from './server.mjs';

async function withServer(options, fn) {
  const server = createLiveBackendServer(options);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const addr = server.address();
  const baseUrl = `http://127.0.0.1:${addr.port}`;
  try {
    await fn(baseUrl);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
}

test('buildAuthTokenPayload locks model and AUDIO modality', () => {
  const payload = buildAuthTokenPayload({ nowMs: 1_700_000_000_000 });
  assert.equal(payload.uses, 1);
  assert.equal(payload.liveConnectConstraints.model, DEFAULT_LIVE_MODEL);
  assert.deepEqual(payload.liveConnectConstraints.config.responseModalities, ['AUDIO']);
  assert.ok(payload.expireTime > payload.newSessionExpireTime);
});

test('GET /health reports readiness without exposing keys', async () => {
  await withServer({ apiKey: 'secret-test-key' }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/health`);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.ok, true);
    assert.equal(body.model, 'models/gemini-4-live');
    assert.equal(body.configured, true);
    assert.equal(JSON.stringify(body).includes('secret-test-key'), false);
  });
});

test('POST /api/live/token returns 503 when GEMINI_API_KEY is missing', async () => {
  await withServer({ apiKey: '' }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/api/live/token`, { method: 'POST' });
    assert.equal(res.status, 503);
    const body = await res.json();
    assert.match(body.error, /GEMINI_API_KEY/);
  });
});

test('POST /api/live/token enforces optional client bearer token', async () => {
  await withServer({ apiKey: 'secret-key', clientToken: 'client-123' }, async (baseUrl) => {
    const unauth = await fetch(`${baseUrl}/api/live/token`, { method: 'POST' });
    assert.equal(unauth.status, 401);
  });
});

test('POST /api/live/token mints constrained ephemeral token via x-goog-api-key', async () => {
  let capturedUrl = '';
  let capturedHeaders = {};
  let capturedBody = {};

  const fakeFetch = async (url, init) => {
    capturedUrl = url;
    capturedHeaders = init.headers;
    capturedBody = JSON.parse(init.body);
    return new Response(JSON.stringify({ name: 'auth_tokens/ephemeral-abc-123' }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    });
  };

  await withServer({ apiKey: 'server-gemini-secret', fetchImpl: fakeFetch }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/api/live/token`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ model: 'models/gemini-4-live' }),
    });
    assert.equal(res.status, 200);
    const body = await res.json();

    assert.equal(capturedUrl, 'https://generativelanguage.googleapis.com/v1alpha/auth_tokens');
    assert.equal(capturedHeaders['x-goog-api-key'], 'server-gemini-secret');
    assert.equal(capturedBody.liveConnectConstraints.model, 'models/gemini-4-live');
    assert.equal(body.token, 'auth_tokens/ephemeral-abc-123');
    assert.ok(
      body.wsUrl.startsWith(
        'wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContentConstrained?access_token=auth_tokens%2Fephemeral-abc-123',
      ),
    );
  });
});
