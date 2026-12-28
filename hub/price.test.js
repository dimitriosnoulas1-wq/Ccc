'use strict';

const test = require('node:test');
const assert = require('node:assert');
const price = require('./price');

async function call(query, method = 'GET') {
  let out = null;
  await price.handlePrice(
    { method }, {}, new URL(`http://x/v1/price${query}`), (_res, code, body) => { out = { code, body }; }, '1.1.1.1'
  );
  return out;
}

test('timestamps must be whole seconds in the past', () => {
  const now = Date.parse('2026-09-26T00:00:00Z');
  assert.strictEqual(price.parseTimestamp('1713571200', now), 1713571200);
  for (const bad of [null, '', 'abc', '1.5', '-1', '100000000', String(now / 1000 + 10)]) {
    assert.strictEqual(price.parseTimestamp(bad, now), null, String(bad));
  }
});

test('off without a key, never a made-up price', async () => {
  const saved = price.config.apiKey;
  price.config.apiKey = '';
  try {
    assert.deepStrictEqual(await call('?timestamp=1713571200'), { code: 503, body: { error: 'price_not_configured' } });
    assert.strictEqual((await call('?timestamp=oops')).code, 400);
    assert.strictEqual((await call('?timestamp=1713571200', 'POST')).code, 405);
  } finally {
    price.config.apiKey = saved;
  }
});

test('returns the licensed price with source and time, cached, key never echoed', async () => {
  price.reset();
  const realFetch = global.fetch;
  const saved = price.config.apiKey;
  price.config.apiKey = 'SECRET-CR';
  let calls = 0;
  global.fetch = async (url, init) => {
    calls += 1;
    assert.ok(String(url).includes('/coin/Qwsogvtv82FCd/price?timestamp=1713571200'));
    assert.strictEqual(init.headers['x-access-token'], 'SECRET-CR');
    return new Response(JSON.stringify({ status: 'success', data: { price: '64000.5', timestamp: 1713571200 } }));
  };
  try {
    const first = await call('?timestamp=1713571200');
    const second = await call('?timestamp=1713571200');
    assert.deepStrictEqual(first, { code: 200, body: { priceUsd: 64000.5, timestamp: 1713571200, source: 'Coinranking' } });
    assert.deepStrictEqual(second, first);
    assert.strictEqual(calls, 1);
    assert.ok(!JSON.stringify(first).includes('SECRET'));

    global.fetch = async () => new Response(JSON.stringify({ data: { price: null } }));
    assert.strictEqual((await call('?timestamp=1713657600')).code, 404);
    global.fetch = async () => new Response('', { status: 500 });
    assert.strictEqual((await call('?timestamp=1713744000')).code, 502);
  } finally {
    global.fetch = realFetch;
    price.config.apiKey = saved;
    price.reset();
  }
});
