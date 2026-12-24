# Rumin Central Brain, Private Memory, and Research

## Product boundaries
Rumin must keep three separate systems:
1. Private customer memory: complete conversation archive, saved facts, tasks, preferences and Gmail metadata remain scoped to the authenticated account. Google Drive is the durable archive, encrypted before upload with AES-256-GCM; local storage is only a cache.
2. Shared knowledge: never publish raw chats or private memory. Only privacy-scrubbed, consented, provenance-backed candidates can be reviewed and approved into a separate shared collection. Corrections, retractions and audit history are required.
3. Research fallback: when model + private memory cannot answer a factual/current question confidently, search using only the question, compare trusted sources and return citations and URLs. Never forward private chat history or Gmail data to web search.

## Research gateway status
The Cloudflare Worker implements authenticated POST /v1/research, question length limits, Brave Search, provider fallback, citation IDs and a separate source list. Automated tests cover auth rejection, blank questions, cited answers, missing search configuration and malformed JSON. The service is not deployed until Cloudflare secrets are configured.

## Security status — not customer-ready
The current APP_ACCESS_TOKEN is a temporary single-owner/bootstrap bearer credential. It is not production multi-customer authentication and must not be embedded in a public APK. Before customer rollout, implement verified per-user Google OAuth/JWT authentication, server-derived tenant identity, per-tenant archive authorization, rate limiting, export/deletion controls and cross-tenant isolation tests. Never trust a client-supplied tenant ID.

## Shared knowledge status
The shared extraction, consent, PII redaction, moderation/review, publishing and correction pipeline is not implemented. Until it exists, no customer conversation may be reused as shared knowledge.

## Acceptance criteria
- Customer A cannot read, overwrite, restore or enumerate Customer B's data.
- Drive restores merge stable conversation IDs without duplicates.
- Gmail import remains metadata/snippet-only; no body or attachments.
- Shared knowledge contains no raw private transcripts and requires consent + review.
- Research returns verifiable sources, treats retrieved content as untrusted and says when evidence is insufficient.
- Android device acceptance tests verify real Google authorization, Drive backup/restore, task continuity and research behavior.
