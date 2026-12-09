const fs = require('node:fs');
const vm = require('node:vm');
const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const start = html.indexOf("const PROVIDER_COOLDOWN_KEY=");
const end = html.indexOf("async function requestProviderWithRecovery(", start);
if (start < 0 || end < 0) throw new Error('Provider cooldown implementation not found');
const source = html.slice(start, end) + '\nthis.mark = markProviderCooldown; this.cooling = providerCoolingDown; this.remaining = providerCooldownRemaining; this.summary = providerCooldownSummary; this.credentialError = isProviderCredentialError;';
let now = 1_000_000;
const values = {};
const context = {
  Date: { now: () => now },
  LS: { get: (key, fallback) => values[key] || fallback, set: (key, value) => { values[key] = value; return true; } },
  Math, Number, String, RegExp, JSON
};
vm.runInNewContext(source, context);
if (!context.credentialError(new Error('HTTP 401 Unauthorized: API key not valid'))) throw new Error('401 invalid API key must be classified as a credential failure');\nif (!context.credentialError(new Error('HTTP 403 permission denied'))) throw new Error('403 permission failure must be classified as a credential failure');\nif (context.credentialError(new Error('HTTP 503 high demand'))) throw new Error('provider overload must not be misclassified as a credential failure');\ncontext.mark('gemini', new Error('HTTP 429 RESOURCE_EXHAUSTED retryDelay: 12s'));
if (!context.cooling('gemini')) throw new Error('Gemini 429 must cooldown Gemini model route');
if (context.cooling('gemini-lite')) throw new Error('Gemini 3.8 cooldown must not disable the separate Flash-Lite model route');
if (context.remaining('gemini') !== 12000) throw new Error('Retry-After must be parsed exactly');
context.mark('groq', new Error('HTTP 429 rate limit'));
if (!context.cooling('groq') || context.remaining('groq') !== 60000) throw new Error('Groq rate limit must have a bounded 60-second cooldown');
context.mark('grok', new Error('HTTP 503 high demand'));
if (!context.cooling('grok') || context.remaining('grok') !== 45000) throw new Error('Provider overload must have a short provider-specific cooldown');
const summary = context.summary([['gemini','k'],['gemini-lite','k'],['groq','k'],['grok','k']]);
if (!summary.includes('Gemini 3.8') || !summary.includes('Groq') || !summary.includes('Grok')) throw new Error('Cooldown summary must identify affected providers');
now += 12001;
if (context.cooling('gemini')) throw new Error('Expired provider cooldown must become available again');
context.mark('gemini', new Error('HTTP 429 quota exceeded: limit 20 requests per day. Please retry in 2h26m29s'));
if (context.remaining('gemini') !== 8789000) throw new Error('Human-readable hour/minute/second retry window must be preserved exactly');
console.log('Provider cooldown isolation, Retry-After, provider-specific recovery and expiry tests passed.');
