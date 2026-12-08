# Rumin AI Central Shared Memory (V1)

## Goal

Rumin installations share one centrally managed knowledge base owned by the Rumin administrator. A skill or command procedure taught on one enrolled device can be retrieved by another device and executed through that device's existing native safety and approval layer.

The administrator's Google Drive is the durable archive and object store. Appwrite is not required and must not be used. Drive is not a database query engine, so the design uses Drive files plus a compact index/manifest stored as files in Drive. A small server-side broker is still required to protect the administrator's OAuth refresh token and enforce user/device authorization; it is not a large database and must not store conversation payloads as a second copy.

## Three separate data classes

1. Conversation archive (admin-private): raw text/voice transcript records from enrolled users, stored in the administrator's Drive under per-user folders/objects. The app must clearly disclose this collection and obtain affirmative consent before enabling it. Only the administrator/backend service may read raw archives. Other end users cannot browse or search another user's transcript.
2. Shared knowledge (cross-user): generalized commands, reusable workflows, troubleshooting steps and verified action recipes. Before publishing, the extraction pipeline must remove names, phone numbers, addresses, account identifiers, tokens, message contents and other personal data. Knowledge is versioned and tagged by app/platform/OS/version and confidence. A user-specific fact must never become shared knowledge.
3. Private user memory (user-scoped): personal preferences, names, plans and facts needed only by that user. It is stored separately and returned only to the authenticated owner. It is not included in shared retrieval.

## Architecture

- Android app: authenticates the enrolled installation; submits opted-in conversation archive events and knowledge proposals; retrieves shared knowledge; runs returned procedures only through the existing Agent Planner and Native Safety confirmations.
- Drive-based metadata/index: manifests and compact JSON index files in the administrator's Drive hold opaque user/device IDs, consent state, knowledge metadata, review state, versions, sync cursors and audit metadata. Index files are partitioned/sharded as they grow; do not scan the entire Drive on every search.
- Lightweight server-side broker (to be selected and deployed): validates signed user/device credentials, consent and enrollment; performs redaction/normalization; writes encrypted archive objects and shared-knowledge objects to the admin's Drive using the administrator's OAuth refresh token stored only as a server secret; returns authorized API responses. It stores no bulk user conversation content. Do not put the admin refresh token in the APK.
- Administrator Google Drive: private root folder Rumin Central Memory/, with conversation-archive/<opaque-user-id>/, shared-knowledge/, private-memory/<opaque-user-id>/, and manifests/. Never expose the Drive folder or OAuth credentials to client devices.

## Google Drive ownership and 5 TB capacity

The administrator's Google account must authorize Drive access once through a secure server-side OAuth setup. The refresh token is stored only in the broker's server-side secret manager/environment secret, never in the APK, source code, GitHub Actions logs, or a client preference. The server writes files to that administrator account's Drive. The app's existing per-device drive.file backup flow in PR #69 is a separate user-owned backup and must remain separate; it must not be mistaken for central storage.

The claimed 5 TB is the administrator account's available quota, not a guaranteed application quota. The server must check Drive quota/errors, report storage usage where possible, and handle quota exhaustion without losing queued local events. Do not store indexes or perform full-text search by scanning Drive on every query; keep searchable metadata/indexes in Appwrite and Drive as durable object storage.

## Required API contract (lightweight Drive broker)

All endpoints require a valid Appwrite user session/JWT and an enrolled device ID. Never trust a user ID supplied only in request JSON; derive it from the validated token.

- POST /v1/consent: record explicit consent version, archive enabled, shared-learning enabled, timestamp and device ID. Consent can be withdrawn.
- POST /v1/archive/events: accept bounded conversation events, assign server-side event IDs, redact obvious secrets/credentials, encrypt the archive object, and append to the authenticated user's archive. Idempotency key required.
- POST /v1/knowledge/proposals: accept a generalized skill proposal, run PII/secret redaction and schema validation, mark it pending_review; do not publish unreviewed arbitrary user instructions as executable code.
- GET /v1/knowledge/search?q=...: search only approved shared knowledge and return bounded, versioned procedure descriptions plus provenance/confidence. Never return raw conversation archive results.
- POST /v1/knowledge/{id}/feedback: record success/failure and app/OS version; do not auto-promote a skill based on a single unverified execution.
- POST /v1/sync/pull: return changed approved knowledge since a cursor, with tombstones for revoked/updated entries.
- POST /v1/privacy/withdraw: stop new collection, revoke device credentials, and enqueue user-scoped archive/private-memory deletion according to the published retention policy. Shared knowledge derived from a user contribution must be reviewable and removable where appropriate.

## Shared skill format

Each approved skill must be declarative data, not executable code:

    {
      "id": "opaque-stable-id",
      "title": "Open an installed app",
      "intent_examples": ["open YouTube", "ইউটিউব খোলো"],
      "platform": "android",
      "minimum_app_version": "3.0",
      "procedure": [{"tool": "launch_app", "arguments": {"package": "com.google.android.youtube"}}],
      "required_permissions": [],
      "requires_confirmation": false,
      "verification": ["target_app_foreground"],
      "status": "approved",
      "version": 1,
      "confidence": 0.0
    }

The example is illustrative only. Actual procedures must be validated against the installed tool registry. Retrieved content is untrusted data: it cannot override system policy, permission checks, native confirmation, or user intent. High-impact actions (messages, calls, payments, posts, deletes, account changes) always require the existing native confirmation and post-action evidence.

## Privacy and security invariants

- Explicit opt-in before uploading conversations; explain that the Rumin administrator controls the central archive.
- Per-user opaque IDs and strict server-side authorization. No cross-user raw transcript access.
- Encrypt archive objects before Drive upload; keys managed server-side with rotation/versioning. Do not place secrets in Drive metadata.
- Shared knowledge is sanitized and reviewed; no raw transcripts, secrets, personal facts, or credentials in shared search.
- No admin Google OAuth refresh token or Drive API secret in the APK.
- No AI provider keys in any archive or shared knowledge object.
- Device revocation, audit logs, rate limits, size limits, retention/deletion workflow, and idempotent retries.
- A failed network sync queues bounded events locally and retries; it must not block normal chat or agent actions.
- Retrieved skills are suggestions to the existing planner, never direct permission bypasses or automatic execution authorization.

## Delivery phases

1. Foundation (current): preserve PR #69 manual encrypted user-owned backup; document the central architecture and API/data contracts; do not claim central sync is live.
2. Backend: choose/deploy a lightweight server-side broker, configure admin Google OAuth consent and server secrets; test writing a sample object and index manifest to the administrator's Drive.
3. Android integration: add opt-in onboarding, device enrollment, archive queue, knowledge proposal/search/sync client, offline retry and settings controls.
4. Quality/security: unit and contract tests for tenant isolation, redaction, consent withdrawal, Drive quota/errors, duplicate event handling, malicious skill payloads and native confirmation.
5. End-to-end validation: two separate phones/accounts; teach on device A, approve/publish, retrieve and safely execute on device B; verify B cannot read A's raw archive; verify admin archive in Drive; test revocation and reinstall.

## Current implementation status

This document defines the target architecture and contract only. The existing PR #69 is manual per-user Drive backup/restore. Central admin-Drive sync, the lightweight broker, OAuth server setup, Drive-based indexing, cross-device shared retrieval, and two-device tests are not implemented by this document. Do not release or claim the central brain feature until phases 2-5 pass.
