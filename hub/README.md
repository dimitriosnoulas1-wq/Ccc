# CryptoCycles market hub

One Node process pulls Binance, CoinGecko, news, and the other public feeds.
Phones read this cache instead of each opening their own API storm.

```bash
node hub/server.js
```

Default port is `8080`. Put a HTTPS reverse proxy in front of it (Caddy, nginx, Cloud Run).
Then rebuild the Android app with the hub URL baked in:

```bash
MARKET_HUB_URL=https://YOUR-HUB-HOST ./gradlew :app:assembleRelease
```

Health check: `GET /health`  
AI: `POST /v1/ai` (see below)  
Historical BTC price: `GET /v1/price?timestamp=<unix seconds>` → `{"priceUsd", "timestamp", "source"}`  
Proxy: `GET /v1/proxy?u=<https-url>`  
Derivatives: `GET /v1/derivatives?symbol=BTC`

`/v1/derivatives` pulls public perpetual data from Binance, Bybit, and OKX, caches it for 8s, and returns venue snapshots plus an aggregated score. Missing venue fields stay `null` — the hub never invents liquidations, taker, or OI.

If `MARKET_HUB_URL` is empty, the app talks to the exchanges directly (same as before).
If the hub is down at runtime, each phone falls back to the exchanges.

## AI keys (never in the app)

The app sends AI questions to `/v1/ai`; the Gemini / OpenAI keys exist only as env vars on the hub:

```bash
GEMINI_API_KEY=...          # required for Gemini
OPENAI_API_KEY=...          # optional backup
AI_PER_IP_10MIN=20          # requests per IP per 10 minutes (default 20)
AI_DAILY_LIMIT=3000         # total requests per UTC day (default 3000)
```

On Cloud Run set them as secrets (`--set-secrets`), not in the image, and deploy with `--max-instances=1`: the per-IP and daily limits are kept in memory, so each extra instance would get its own allowance. The daily cap bounds the worst-case bill
if someone scripts the endpoint. `GET /health` shows `"ai": true` once a key is set.

Request: `{"system", "prompt", "history": [{"role": "user"|"assistant", "text"}], "figures": [{"id", "label", "value", "source", "timestamp"}], "lang", "client_id"}` (only `prompt` is required).

Response: `{"summary", "figures_used", "sources_and_timestamps", "uncertainty", "disclaimer", "text", "tier", "cached", ...}`. The model only names figure ids; values, sources and times are copied from the request, and the disclaimer is added by the hub.

- Tiers: long, analytical or follow-up questions use `GEMINI_DEEP_MODELS` / `OPENAI_DEEP_MODELS`; the rest use the cheap list.
- History: the last 6 turns.
- Cache: an identical question (same caller, language and history) is answered from memory for 5 minutes. The reply carries the figures of the original answer, with their original timestamps.
- Timeouts: 60 s per model, 75 s for the whole request.

## Historical price (Coinranking)

```bash
COINRANKING_API_KEY=...      # without it /v1/price answers 503 and the app shows "unavailable"
PRICE_PER_IP_10MIN=60
PRICE_DAILY_LIMIT=2000
```

The app uses it only for days its own journal does not have. Check that your Coinranking plan covers this use before turning it on.

Tests: `cd hub && npm test`
