# Rumin AI Gateway
This Cloudflare Worker provides a free-first text gateway (Gemini, Groq, OpenRouter) and an opt-in cited web research endpoint.

## Required Worker secrets
- APP_ACCESS_TOKEN: temporary single-owner/bootstrap bearer token.
- BRAVE_SEARCH_API_KEY: enables /v1/research.
- At least one provider key: GEMINI_API_KEY, GROQ_API_KEY, OPENROUTER_API_KEY.

## Endpoints
- GET /health
- POST /v1/chat with { "messages": [{ "role": "user", "content": "..." }] }
- POST /v1/research with { "question": "..." }

Research forwards only the question to Brave Search, never chat history, Gmail data, or private Drive memory. Results are treated as untrusted excerpts and the answer includes source IDs and source URLs.

## Security boundary
APP_ACCESS_TOKEN is only a private bootstrap credential and is NOT suitable for public multi-customer distribution. Do not ship it embedded in a public APK. Before customer rollout, replace it with verified per-user Google OAuth/JWT identity, derive tenant IDs server-side, isolate private archives, and enforce rate limits. The current Worker does not implement those controls. Live deployment also requires GitHub Actions Cloudflare credentials.
