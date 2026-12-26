import http from 'node:http';
import crypto from 'node:crypto';
import { pathToFileURL } from 'node:url';

export const DEFAULT_LIVE_MODEL = 'models/gemini-4-live';
const AUTH_TOKENS_URL = 'https://generativelanguage.googleapis.com/v1alpha/auth_tokens';
const LIVE_CONSTRAINED_WS_BASE =
  'wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContentConstrained';

export function buildAuthTokenPayload({
  model = DEFAULT_LIVE_MODEL,
  nowMs = Date.now(),
  ttlMinutes = 30,
  newSessionWindowMinutes = 2,
} = {}) {
  const expireTime = new Date(nowMs + ttlMinutes * 60_000).toISOString();
  const newSessionExpireTime = new Date(nowMs + newSessionWindowMinutes * 60_000).toISOString();
  return {
    uses: 1,
    expireTime,
    newSessionExpireTime,
    liveConnectConstraints: {
      model,
      config: {
        responseModalities: ['AUDIO'],
        temperature: 0.7,
      },
    },
  };
}

function sendJson(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
  });
  res.end(body);
}

function readJsonBody(req, maxBytes = 16_384) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        reject(new Error('Request body too large'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      if (chunks.length === 0) {
        resolve({});
        return;
      }
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
      } catch {
        reject(new Error('Invalid JSON body'));
      }
    });
    req.on('error', reject);
  });
}

function timingSafeEqualStr(a, b) {
  const ba = Buffer.from(a);
  const bb = Buffer.from(b);
  if (ba.length !== bb.length) return false;
  return crypto.timingSafeEqual(ba, bb);
}

export function createLiveBackendServer({
  apiKey = process.env.GEMINI_API_KEY || '',
  model = process.env.GEMINI_LIVE_MODEL || DEFAULT_LIVE_MODEL,
  clientToken = process.env.BACKEND_CLIENT_TOKEN || '',
  fetchImpl = globalThis.fetch,
} = {}) {
  return http.createServer(async (req, res) => {
    const url = new URL(req.url || '/', 'http://localhost');

    if (req.method === 'GET' && url.pathname === '/health') {
      sendJson(res, 200, {
        ok: true,
        model,
        configured: apiKey.trim().length > 0,
        authRequired: clientToken.trim().length > 0,
      });
      return;
    }

    if (req.method === 'POST' && url.pathname === '/api/live/token') {
      if (clientToken.trim().length > 0) {
        const auth = req.headers.authorization || '';
        const provided = auth.startsWith('Bearer ') ? auth.slice(7).trim() : '';
        if (!provided || !timingSafeEqualStr(provided, clientToken.trim())) {
          sendJson(res, 401, { error: 'Unauthorized backend client' });
          return;
        }
      }

      if (!apiKey || !apiKey.trim()) {
        sendJson(res, 503, {
          error: 'Backend GEMINI_API_KEY is not configured. Set it on the server.',
        });
        return;
      }

      let body = {};
      try {
        body = await readJsonBody(req);
      } catch (err) {
        sendJson(res, 400, { error: err.message });
        return;
      }

      const requestedModel = typeof body.model === 'string' && body.model.trim() ? body.model.trim() : model;
      if (requestedModel !== model) {
        sendJson(res, 400, { error: `Model must be ${model}` });
        return;
      }

      const tokenReq = buildAuthTokenPayload({ model });
      try {
        const upstream = await fetchImpl(AUTH_TOKENS_URL, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'x-goog-api-key': apiKey.trim(),
          },
          body: JSON.stringify(tokenReq),
        });

        const rawText = await upstream.text();
        let parsed = {};
        try {
          parsed = rawText ? JSON.parse(rawText) : {};
        } catch {
          parsed = { raw: rawText };
        }

        if (!upstream.ok) {
          const message = parsed?.error?.message || `Upstream auth_tokens failed (HTTP ${upstream.status})`;
          sendJson(res, upstream.status >= 400 && upstream.status < 500 ? 502 : 502, {
            error: message,
            upstreamStatus: upstream.status,
          });
          return;
        }

        const tokenName = parsed.name || parsed.token || '';
        if (!tokenName) {
          sendJson(res, 502, { error: 'Upstream auth_tokens response did not include a token name.' });
          return;
        }

        const wsUrl = `${LIVE_CONSTRAINED_WS_BASE}?access_token=${encodeURIComponent(tokenName)}`;
        sendJson(res, 200, {
          token: tokenName,
          wsUrl,
          model,
          expireTime: tokenReq.expireTime,
          newSessionExpireTime: tokenReq.newSessionExpireTime,
        });
      } catch (err) {
        sendJson(res, 502, { error: `Failed to contact Gemini auth_tokens: ${err.message}` });
      }
      return;
    }

    sendJson(res, 404, { error: 'Not found' });
  });
}

const isMain = process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;
if (isMain) {
  const port = Number(process.env.PORT || 8787);
  const server = createLiveBackendServer();
  server.listen(port, '0.0.0.0', () => {
    console.log(`Stardive Gemini Live backend listening on http://0.0.0.0:${port}`);
  });
}
