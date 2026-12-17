# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

Android users who want selected local activity signals or a manual activity to appear as Discord Rich Presence. Audience description follows the implementation brief; no narrower persona is established.

## Product Purpose

Gecko detects selected foreground apps, active media sessions, selected-browser hostnames, or a user-authored presence, then publishes the winning activity to Discord. Success means users can understand runtime state, source ownership, and expected Discord output without confusing a local preview with delivery confirmation.

## Positioning

Gecko combines on-device source detection and user-authored presence with local Discord publishing. It does not depend on a Gecko-hosted account or artwork service.

## Operating Context

Users configure Gecko on Android, grant optional system permissions, select sources and apps, create presence profiles, and manage local artwork. Runtime monitoring and publishing are explicitly started from Home.

## Capabilities and Constraints

- Native Android Views; do not migrate to Compose or add UI dependencies for this redesign.
- Preserve `PresenceEngineService`, source trackers, candidate arbitration, Discord Gateway publishing, artwork storage and automatic delivery, Studio persistence, profiles, presets, and encrypted Android Keystore storage.
- Secure and automation build variants expose different source capabilities. UI must reflect the actual variant.
- Automatic artwork upload is opt-in and uses the user's Discord webhook. Gallery images remain locally stored.
- Discord session import is a sensitive bearer-credential flow, not OAuth2; preserve warnings, isolation, and encrypted storage.
- Existing primary destinations are Home, Sources, Studio, Library, and Settings. Automation and Developer are secondary Settings routes. App profiles are edited inside Studio; Gallery and presets share Library.
- Multi-Activity Mode is a direct opt-in control in Settings, OFF by default. It is unsupported by Discord's normal-user Gateway documentation and must carry explicit account-risk and delivery caveats. Multiple active candidates and stacked manual overrides render as separate cards in priority order with no artificial count limit, guarded by the 4,096-byte payload check and top-ranked fallback.
- Builds, tests, and device rendering are authorized for this implementation task.

## Brand Commitments

The product is Gecko Presence. The requested creative references are BitChord's interface quality and organization and Cyberpunk: Edgerunners' atmosphere. Use them as directional references only; create original Gecko assets and do not copy their branding, artwork, characters, or exact layouts.

## Evidence on Hand

- Product source: `README.md` and `app/src/main/java/app/geckopresence/host/`.
- Existing Android implementation and source-level UX audit: `docs/UX-AUDIT-2026-11.md`.
- Existing visual reference: `docs/design-reference/gecko-cyberpunk-screens.png`. It is concept art, not a rendered APK.
- No user-provided product analytics, user research, or device screenshots were available.

## Product Principles

- Show real local state; never imply Discord accepted a payload when only a preview exists.
- Keep runtime control singular and explicit.
- Explain sensitive permissions and data handling before users enable them.
- Preserve local-first storage and existing security boundaries.
- Keep Android navigation, controls, system Back, and accessibility behavior native.

## Accessibility & Inclusion

Follow Android accessibility conventions: 48dp minimum interactive targets, scalable `sp` text, semantic labels and focus, clear non-color state cues, and usable layouts on compact and expanded widths. These are implementation requirements from the explicit redesign brief.
