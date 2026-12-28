'use strict';

// AI proxy: the Gemini / OpenAI keys live only here (env vars), never in the app.
// Anyone can call a public endpoint, so every request is size-capped, rate-limited
// per IP and counted against a daily cap that bounds the worst-case bill.

const crypto = require('node:crypto');

const GEMINI_URL = 'https://generativelanguage.googleapis.com/v1beta/models';
const OPENAI_URL = 'https://api.openai.com/v1/chat/completions';

function list(env, fallback) {
  return (env || fallback).split(',').map((s) => s.trim()).filter(Boolean);
}

const config = {
  geminiKey: (process.env.GEMINI_API_KEY || '').trim(),
  openaiKey: (process.env.OPENAI_API_KEY || '').trim(),
  // "fast" tier: cheapest reliable models first.
  geminiModels: list(process.env.GEMINI_MODELS, 'gemini-3.5-flash-lite,gemini-3.1-flash-lite,gemini-3.6-flash'),
  openaiModels: list(process.env.OPENAI_MODELS, 'gpt-5-nano,gpt-4.1-nano,gpt-4o-mini'),
  // "deep" tier for long or analytical questions, with the cheap models as backup.
  geminiDeepModels: list(process.env.GEMINI_DEEP_MODELS, 'gemini-3.6-flash,gemini-3.5-flash-lite'),
  openaiDeepModels: list(process.env.OPENAI_DEEP_MODELS, 'gpt-4o-mini,gpt-5-nano'),
  deepPromptChars: 280,
  perIpPer10Min: Number(process.env.AI_PER_IP_10MIN || 20),
  perDay: Number(process.env.AI_DAILY_LIMIT || 3000),
  maxBodyBytes: 96_000,
  maxPromptChars: 2_000,
  maxSystemChars: 40_000,
  maxHistoryTurns: 6,
  maxHistoryChars: 2_000,
  maxFigures: 60,
  cacheTtlMs: 5 * 60_000,
  cacheMaxEntries: 500,
  // One model call, and the whole request including fallbacks. The app waits longer than this.
  timeoutMs: 60_000,
  deadlineMs: 75_000,
  maxOutputTokens: 2048
};

const WINDOW_MS = 10 * 60_000;
const ipHits = new Map();
const daily = { day: '', count: 0 };
const cache = new Map();

const DISCLAIMERS = {
  en: 'Educational information only. Not investment advice.',
  el: 'Μόνο για εκπαιδευτική ενημέρωση. Δεν αποτελεί επενδυτική συμβουλή.',
  de: 'Nur zu Bildungszwecken. Keine Anlageberatung.',
  fr: 'Information éducative uniquement. Ceci n’est pas un conseil en investissement.',
  es: 'Solo información educativa. No es asesoramiento de inversión.',
  it: 'Solo informazione educativa. Non è una consulenza di investimento.'
};

const OUTPUT_RULES = [
  'Reply with one JSON object and nothing else, with exactly these keys:',
  '"summary": string, plain text, no markdown, no JSON, the direct answer;',
  '"figure_ids": array of the ids of the FIGURES you relied on (empty if none);',
  '"uncertainty": string, plain text, what is missing, stale or cannot be known.',
  'Only quote numbers that appear in the context or FIGURES. Never give buy/sell instructions or price targets.'
].join('\n');

const SCHEMA_PROPERTIES = {
  summary: { type: 'string' },
  figure_ids: { type: 'array', items: { type: 'string' } },
  uncertainty: { type: 'string' }
};
const SCHEMA_REQUIRED = ['summary', 'figure_ids', 'uncertainty'];

function reset() {
  ipHits.clear();
  cache.clear();
  daily.day = '';
  daily.count = 0;
}

/** Returns null when allowed, or the reason it is refused. Counts the request when allowed. */
function admit(ip, now = Date.now()) {
  const day = new Date(now).toISOString().slice(0, 10);
  if (daily.day !== day) {
    daily.day = day;
    daily.count = 0;
  }
  if (daily.count >= config.perDay) return 'daily_limit';
  const recent = (ipHits.get(ip) || []).filter((t) => now - t < WINDOW_MS);
  if (recent.length >= config.perIpPer10Min) {
    ipHits.set(ip, recent);
    return 'rate_limited';
  }
  recent.push(now);
  ipHits.set(ip, recent);
  daily.count += 1;
  if (ipHits.size > 50_000) {
    for (const [key, hits] of ipHits) {
      if (!hits.some((t) => now - t < WINDOW_MS)) ipHits.delete(key);
    }
  }
  return null;
}

function text(value, max) {
  return typeof value === 'string' ? value.trim().slice(0, max) : '';
}

/** The last N turns: N user messages and the replies between and after them. */
function cleanHistory(history) {
  if (!Array.isArray(history)) return [];
  const rows = [];
  for (const item of history.slice(-4 * config.maxHistoryTurns)) {
    const role = item && item.role;
    const content = text(item && item.text, config.maxHistoryChars);
    if ((role === 'user' || role === 'assistant') && content) rows.push({ role, text: content });
  }
  let users = 0;
  let start = rows.length;
  while (start > 0) {
    if (rows[start - 1].role === 'user') {
      users += 1;
      if (users === config.maxHistoryTurns) {
        start -= 1;
        break;
      }
    }
    start -= 1;
  }
  const kept = rows.slice(start);
  while (kept.length && kept[0].role !== 'user') kept.shift();
  return kept;
}

/** Figures the app vouches for. The model may only point at them by id, never restate their provenance. */
function cleanFigures(figures) {
  if (!Array.isArray(figures)) return [];
  const out = [];
  const seen = new Set();
  for (const f of figures.slice(0, config.maxFigures)) {
    const id = text(f && f.id, 40);
    const value = text(f && f.value, 80);
    const source = text(f && f.source, 120);
    if (!id || !value || !source || seen.has(id)) continue;
    seen.add(id);
    out.push({ id, label: text(f.label, 80) || id, value, source, timestamp: text(f.timestamp, 40) || null });
  }
  return out;
}

/** Validates { system, prompt, history?, figures?, lang?, client_id? }. Returns the clean request or { error }. */
function parseRequest(raw) {
  let body;
  try {
    body = JSON.parse(raw);
  } catch (_e) {
    return { error: 'bad_json' };
  }
  if (!body || typeof body !== 'object') return { error: 'bad_json' };
  const system = typeof body.system === 'string' ? body.system : '';
  const prompt = typeof body.prompt === 'string' ? body.prompt.trim() : '';
  if (!prompt) return { error: 'empty_prompt' };
  if (prompt.length > config.maxPromptChars) return { error: 'prompt_too_long' };
  if (system.length > config.maxSystemChars) return { error: 'system_too_long' };
  return {
    system,
    prompt,
    history: cleanHistory(body.history),
    figures: cleanFigures(body.figures),
    lang: Object.hasOwn(DISCLAIMERS, body.lang) ? body.lang : 'en',
    clientId: text(body.client_id, 64)
  };
}

function clientIp(req) {
  const fwd = String(req.headers['x-forwarded-for'] || '').split(',')[0].trim();
  return fwd || (req.socket && req.socket.remoteAddress) || 'unknown';
}

const DEEP_HINTS = /\b(why|compare|explain|analy[sz]e|analysis|scenario|difference|history|backtest)\b|γιατί|γιατι|σύγκρι|συγκρι|εξήγη|εξηγη|ανάλυ|αναλυ|σενάρι|σεναρι|διαφορά|διαφορα/i;

function chooseTier(prompt, history) {
  return prompt.length > config.deepPromptChars || history.length >= 4 || DEEP_HINTS.test(prompt) ? 'deep' : 'fast';
}

/**
 * Identical question from the same phone. The system context carries live prices and a clock, so
 * it is not part of the key; scoping by caller keeps one client from seeding another's answers.
 */
function cacheKey(ip, req) {
  return crypto.createHash('sha256')
    .update(JSON.stringify([ip, req.clientId, req.lang, req.prompt, req.history]))
    .digest('hex');
}

function cacheGet(key, now = Date.now()) {
  const hit = cache.get(key);
  if (!hit) return null;
  if (now - hit.at >= config.cacheTtlMs) {
    cache.delete(key);
    return null;
  }
  return hit.body;
}

function cacheSet(key, body, now = Date.now()) {
  cache.set(key, { at: now, body });
  while (cache.size > config.cacheMaxEntries) cache.delete(cache.keys().next().value);
}

function readBody(req, limit) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on('data', (c) => {
      size += c.length;
      if (size > limit) {
        reject(new Error('too_large'));
        req.destroy();
        return;
      }
      chunks.push(c);
    });
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    req.on('error', reject);
  });
}

function systemText(req) {
  const figures = req.figures.length
    ? req.figures.map((f) => `- ${f.id}: ${f.label} = ${f.value} (${f.source}, ${f.timestamp || 'time not reported'})`).join('\n')
    : '(none)';
  return `${req.system}\n\nFIGURES:\n${figures}\n\n${OUTPUT_RULES}`;
}

async function callGemini(model, req, timeoutMs) {
  const res = await fetch(`${GEMINI_URL}/${encodeURIComponent(model)}:generateContent`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'x-goog-api-key': config.geminiKey },
    body: JSON.stringify({
      systemInstruction: { parts: [{ text: systemText(req) }] },
      contents: [
        ...req.history.map((h) => ({ role: h.role === 'user' ? 'user' : 'model', parts: [{ text: h.text }] })),
        { role: 'user', parts: [{ text: req.prompt }] }
      ],
      generationConfig: {
        temperature: 0.3,
        maxOutputTokens: config.maxOutputTokens,
        responseMimeType: 'application/json',
        responseSchema: { type: 'object', properties: SCHEMA_PROPERTIES, required: SCHEMA_REQUIRED }
      }
    }),
    signal: AbortSignal.timeout(timeoutMs)
  });
  if (!res.ok) throw new Error(`gemini_${res.status}`);
  const json = await res.json();
  const parts = (((json.candidates || [])[0] || {}).content || {}).parts || [];
  return parts.map((p) => p.text || '').join('').trim();
}

async function callOpenAi(model, req, timeoutMs) {
  const res = await fetch(OPENAI_URL, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${config.openaiKey}` },
    body: JSON.stringify({
      model,
      messages: [
        { role: 'system', content: systemText(req) },
        ...req.history.map((h) => ({ role: h.role, content: h.text })),
        { role: 'user', content: req.prompt }
      ],
      response_format: {
        type: 'json_schema',
        json_schema: {
          name: 'analyst_answer',
          strict: true,
          schema: { type: 'object', properties: SCHEMA_PROPERTIES, required: SCHEMA_REQUIRED, additionalProperties: false }
        }
      },
      max_completion_tokens: config.maxOutputTokens
    }),
    signal: AbortSignal.timeout(timeoutMs)
  });
  if (!res.ok) throw new Error(`openai_${res.status}`);
  const json = await res.json();
  return String((((json.choices || [])[0] || {}).message || {}).content || '').trim();
}

/** Removes markdown so no formatting marks reach the screen. */
function plain(value) {
  return String(value || '')
    .replace(/```[a-z]*\n?/gi, '')
    .replace(/^\s{0,3}#{1,6}\s+/gm, '')
    .replace(/^\s*[*+-]\s+/gm, '• ')
    .replace(/\[([^\]]+)\]\((?:[^)]+)\)/g, '$1')
    .replace(/\*\*|__|`/g, '')
    .replace(/(^|\s)\*([^*\n]+)\*(?=\s|[.,;:!?]|$)/g, '$1$2')
    .trim();
}

/** The model's JSON as a checked answer, or null when it is unusable. */
function structure(raw, req) {
  let parsed;
  try {
    parsed = JSON.parse(String(raw).trim().replace(/^```(?:json)?\s*/i, '').replace(/\s*```$/, ''));
  } catch (_e) {
    return null;
  }
  if (!parsed || typeof parsed.summary !== 'string') return null;
  const summary = plain(parsed.summary);
  if (!summary || summary.startsWith('{') || summary.startsWith('[')) return null;
  const byId = new Map(req.figures.map((f) => [f.id, f]));
  const ids = Array.isArray(parsed.figure_ids) ? [...new Set(parsed.figure_ids)] : [];
  const figuresUsed = ids.map((id) => byId.get(id)).filter(Boolean);
  const sources = new Map();
  for (const f of figuresUsed) sources.set(`${f.source}|${f.timestamp}`, { source: f.source, timestamp: f.timestamp });
  return {
    summary,
    figures_used: figuresUsed,
    sources_and_timestamps: [...sources.values()],
    uncertainty: plain(parsed.uncertainty),
    disclaimer: DISCLAIMERS[req.lang]
  };
}

/** Flat rendering for clients that only read "text". */
function asText(answer) {
  const lines = [answer.summary];
  for (const f of answer.figures_used) {
    lines.push(`• ${f.label}: ${f.value} (${f.source}${f.timestamp ? `, ${f.timestamp}` : ''})`);
  }
  if (answer.uncertainty) lines.push(answer.uncertainty);
  lines.push(answer.disclaimer);
  return lines.join('\n');
}

async function answer(req) {
  const tier = chooseTier(req.prompt, req.history);
  const attempts = [];
  if (config.geminiKey) {
    for (const model of tier === 'deep' ? config.geminiDeepModels : config.geminiModels) {
      attempts.push({ provider: 'gemini', model, call: callGemini });
    }
  }
  if (config.openaiKey) {
    for (const model of tier === 'deep' ? config.openaiDeepModels : config.openaiModels) {
      attempts.push({ provider: 'openai', model, call: callOpenAi });
    }
  }
  const deadline = Date.now() + config.deadlineMs;
  for (const attempt of attempts) {
    const remaining = deadline - Date.now();
    if (remaining <= 0) break;
    try {
      const raw = await attempt.call(attempt.model, req, Math.min(config.timeoutMs, remaining));
      const structured = structure(raw, req);
      if (structured) {
        return {
          ...structured,
          text: asText(structured),
          provider: attempt.provider,
          model: attempt.model,
          tier,
          generated_at: new Date().toISOString(),
          cached: false
        };
      }
    } catch (_e) {
      // try the next model
    }
  }
  return null;
}

async function handleAi(req, res, sendJson) {
  if (req.method !== 'POST') {
    sendJson(res, 405, { error: 'method_not_allowed' });
    return;
  }
  if (!config.geminiKey && !config.openaiKey) {
    sendJson(res, 503, { error: 'ai_not_configured' });
    return;
  }
  let raw;
  try {
    raw = await readBody(req, config.maxBodyBytes);
  } catch (_e) {
    sendJson(res, 413, { error: 'too_large' });
    return;
  }
  const parsed = parseRequest(raw);
  if (parsed.error) {
    sendJson(res, 400, { error: parsed.error });
    return;
  }
  const ip = clientIp(req);
  const key = cacheKey(ip, parsed);
  const hit = cacheGet(key);
  if (hit) {
    sendJson(res, 200, { ...hit, cached: true });
    return;
  }
  const refused = admit(ip);
  if (refused) {
    sendJson(res, 429, { error: refused });
    return;
  }
  const result = await answer(parsed);
  if (!result) {
    sendJson(res, 503, { error: 'ai_unavailable' });
    return;
  }
  cacheSet(key, result);
  sendJson(res, 200, result);
}

module.exports = {
  handleAi, admit, parseRequest, clientIp, config, reset,
  chooseTier, structure, plain, cacheGet, cacheSet
};
