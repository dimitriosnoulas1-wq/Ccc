'use strict';

// BTC price at a past moment from the licensed Coinranking API. The key stays on the hub.
// Without COINRANKING_API_KEY the endpoint is off and clients show the price as unavailable.

const BITCOIN_UUID = 'Qwsogvtv82FCd';
const FIRST_TIMESTAMP = 1279324800; // Jul 2010, before which there is no market price.

const config = {
  apiKey: (process.env.COINRANKING_API_KEY || '').trim(),
  perIpPer10Min: Number(process.env.PRICE_PER_IP_10MIN || 60),
  perDay: Number(process.env.PRICE_DAILY_LIMIT || 2000),
  timeoutMs: 12_000,
  cacheMaxEntries: 5000
};

const WINDOW_MS = 10 * 60_000;
const cache = new Map();
const ipHits = new Map();
const daily = { day: '', count: 0 };

function reset() {
  cache.clear();
  ipHits.clear();
  daily.day = '';
  daily.count = 0;
}

function admit(ip, now = Date.now()) {
  const day = new Date(now).toISOString().slice(0, 10);
  if (daily.day !== day) {
    daily.day = day;
    daily.count = 0;
    ipHits.clear();
  }
  if (daily.count >= config.perDay) return 'daily_limit';
  const recent = (ipHits.get(ip) || []).filter((t) => now - t < WINDOW_MS);
  if (recent.length >= config.perIpPer10Min) return 'rate_limited';
  recent.push(now);
  ipHits.set(ip, recent);
  daily.count += 1;
  return null;
}

/** Whole seconds in the past, or null. */
function parseTimestamp(raw, now = Date.now()) {
  if (!/^\d{9,11}$/.test(String(raw || ''))) return null;
  const seconds = Number(raw);
  if (seconds < FIRST_TIMESTAMP || seconds > Math.floor(now / 1000)) return null;
  return seconds;
}

async function fetchPrice(seconds) {
  const res = await fetch(`https://api.coinranking.com/v2/coin/${BITCOIN_UUID}/price?timestamp=${seconds}`, {
    headers: { 'x-access-token': config.apiKey, Accept: 'application/json' },
    signal: AbortSignal.timeout(config.timeoutMs)
  });
  if (!res.ok) throw new Error(`coinranking_${res.status}`);
  const json = await res.json();
  const price = Number(json && json.data && json.data.price);
  const timestamp = Number(json && json.data && json.data.timestamp);
  if (!(price > 0) || !(timestamp > 0)) return null;
  return { priceUsd: price, timestamp, source: 'Coinranking' };
}

async function handlePrice(req, res, url, sendJson, ip) {
  if (req.method !== 'GET') {
    sendJson(res, 405, { error: 'method_not_allowed' });
    return;
  }
  const seconds = parseTimestamp(url.searchParams.get('timestamp'));
  if (seconds === null) {
    sendJson(res, 400, { error: 'bad_timestamp' });
    return;
  }
  if (!config.apiKey) {
    sendJson(res, 503, { error: 'price_not_configured' });
    return;
  }
  // A settled past price does not change, so one paid call serves every phone.
  const hit = cache.get(seconds);
  if (hit) {
    sendJson(res, 200, hit);
    return;
  }
  const refused = admit(ip);
  if (refused) {
    sendJson(res, 429, { error: refused });
    return;
  }
  let body;
  try {
    body = await fetchPrice(seconds);
  } catch (_e) {
    sendJson(res, 502, { error: 'price_unavailable' });
    return;
  }
  if (!body) {
    sendJson(res, 404, { error: 'no_price' });
    return;
  }
  if (Date.now() / 1000 - seconds > 86_400) {
    cache.set(seconds, body);
    while (cache.size > config.cacheMaxEntries) cache.delete(cache.keys().next().value);
  }
  sendJson(res, 200, body);
}

module.exports = { handlePrice, parseTimestamp, config, reset };
