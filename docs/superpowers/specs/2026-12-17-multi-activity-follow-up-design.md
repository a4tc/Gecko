# Multi-Activity Follow-up Design

## Intent

Finish the opt-in multi-activity experiment on `main` while preserving the current redesigned native UI.

## Goals

- Preserve the existing single-winner behavior when the experiment is off.
- When enabled, include all active, eligible candidates from Android app, media session, browser hostname, and manual presence.
- Sort candidates by configured priority and retain deterministic tie-breaks and duplicate removal.
- Show every selected activity in Home's local preview without implying Discord accepted or displayed it.
- Test selection behavior and run source checks, unit tests, and both flavor builds in CI.

## Non-goals

- Guarantee Discord renders multiple activities. The user-session Gateway flow is undocumented and unsupported.
- Add new source types, per-source toggles, or live Discord integration tests.
- Change privacy filters or candidate collection.

## Constraints

- Multi-Activity Mode stays opt-in, OFF by default.
- Manual presence stacks with automatic candidates.
- Highest-priority selected candidate controls account status.
- Multi-Activity Mode selects every active unexpired source with no artificial card-count limit; manual overrides and custom Studio presets can stack as separate candidates.
- Multiple Discord cards are emitted: all active candidates, plus each stacked manual override as its own card. Card order is priority descending, preserving deterministic tie-breaks and duplicate removal.
- The top-ranked candidate controls account status.
- Manual overrides and custom Studio presets can be stacked as separate active candidates from Studio or Library.
- The 4,096-byte payload guard remains; oversized or locally invalid multi-activity payloads fall back to the top-ranked activity.
- The UI remains native Android Views.

## Approaches

1. Cap at three. Rejected: it can discard active sources.
2. Cap at four. Superseded by the follow-up decision: no card-count limit; rely on the 4,096-byte payload guard and top-ranked fallback.
3. No cap. Approved in the follow-up decision, with deterministic priority-descending ordering and payload-size fallback.
