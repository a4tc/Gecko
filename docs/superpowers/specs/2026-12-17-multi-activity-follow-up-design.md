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
- Four source classes set the maximum selected list size at four.
- Keep the 4,096-byte payload guard and single-activity fallback.
- The UI remains native Android Views.

## Approaches

1. Keep a cap of three. Rejected: it can discard an active source from one of the four current source classes.
2. Cap at four and test ordering/dedup/expiry/cap, while retaining an experimental Home/Settings warning. Recommended and approved.
3. No cap. Rejected: unnecessary while only four source classes exist and payload limits remain a separate guard.
