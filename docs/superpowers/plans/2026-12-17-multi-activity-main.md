# Multi-Activity Main Integration Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Port opt-in multi-activity publishing to current `main` while preserving the redesign.

**Architecture:** `PresenceSourceArbiter` owns selection. All active candidates are serialized as separate Discord cards in one Gateway update with no artificial card-count limit. Card order is priority descending. Manual overrides and custom Studio presets can stack as separate candidates. The highest-priority candidate controls account status. Existing single-winner mode remains default; oversized or invalid multi-activity payloads fall back to the top-ranked activity.

**Tech Stack:** Kotlin 2.0.21, Android Views, standalone Kotlin self-tests, Gradle 8.10.2.

**Spec:** `docs/superpowers/specs/2026-12-17-multi-activity-follow-up-design.md`

## Global Constraints

- Base on `origin/main`; preserve redesigned UI.
- Do not port `.bak` files or unrelated development commits.
- Multi-Activity Mode OFF by default and opt-in in Settings.
- Existing sources: Android app, media session, browser, manual and stacked manual overrides; no card-count limit.
- Highest-priority candidate controls account status.
- Keep 4,096-byte guard and single-activity fallback.
- Home labels preview as local only.
- No dependency changes or Compose migration.

## Review Focus

- Empty selection clears activities and previews no active source.
- Four source classes are priority ordered.
- Duplicates collapse deterministically.
- Expired candidates stop at the expiry boundary.
- Oversize or invalid multi-payload falls back to top-ranked activity.

---

### Task 1: Candidate selection

**Files:** Modify `PresenceSourceArbiter.kt`, `tests/PresenceRulesSelfTest.kt`

- [ ] Add selection assertions for all source classes, prioritized ordering, duplicate removal, expiry, stacked manual overrides, and no card-count limit.
- [ ] Run `bash scripts/test-core.sh`; expect FAIL before implementation.
- [ ] Implement `select` without `MAX_ACTIVITY_COUNT`.
- [ ] Run `bash scripts/test-core.sh`; expect PASS.

### Task 2: Gateway protocol and publisher

**Files:** Modify `DiscordGatewayProtocol.kt`, `DiscordGatewayPublisher.kt`, `DiscordGatewayProtocolSelfTest.kt`

- [ ] Add protocol assertions for multiple, empty, and five-activity input.
- [ ] Run `bash scripts/test-core.sh`; expect FAIL before implementation.
- [ ] Implement `presenceUpdateMany`, `publishActivities`, snapshots, and fallback.
- [ ] Run `bash scripts/test-core.sh`; expect PASS.

### Task 3: Engine, Settings, and Home preview

**Files:** Modify `PresenceEngineService.kt`, `MainActivity.kt`, `scripts/verify-source.sh`

- [ ] Add source-contract assertions for OFF default, refresh, selection, status, and preview.
- [ ] Run `bash scripts/verify-source.sh`; expect FAIL before implementation.
- [ ] Implement `KEY_MULTI_ACTIVITY_ENABLED`, refresh handling, and selection snapshot.
- [ ] Add an explicit warning/switch in redesigned Settings.
- [ ] Render all selected local activities on Home.
- [ ] Run `bash scripts/verify-source.sh`; expect PASS.

### Task 4: Docs and verification

**Files:** Modify `PRODUCT.md`, `DESIGN.md`, `docs/DISCORD_GATEWAY.md`

- [ ] Document opt-in mode and unsupported Discord behavior.
- [ ] Run core tests, source/security checks, Android unit tests, and both debug flavor builds.
- [ ] Commit feature branch changes and merge only them into `main`.
