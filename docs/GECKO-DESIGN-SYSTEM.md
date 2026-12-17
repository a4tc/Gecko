# Gecko Presence — Visual System

The current visual and component system lives in [`../DESIGN.md`](../DESIGN.md). This file records app-specific behavior invariants for the UI implementation.

## Product promise

Gecko turns selected Android signals into one Discord activity. The interface must distinguish local runtime state, the winning activity preview, and Discord Gateway delivery state.

## Navigation

Compact phones use five primary destinations: Home, Sources, Studio, Library, and Settings. On medium and expanded widths, navigation adapts to a rail. Automation and Developer Console remain secondary Settings routes. App profiles remain inside Studio; artwork and presets remain grouped in Library. Android system Back remains authoritative.

## Runtime

Home owns the single runtime action. Turn On starts the foreground service and requests Gateway connection together. Turn Off stops the service, detectors, and Gateway. No separate Connect/Disconnect control belongs in Developer Console.

Source preferences can be edited while runtime is off. They do not start a partial engine; saved preferences take effect the next time Turn On starts Gecko.

## Studio and profiles

Studio preserves every current presence field and validation rule. Its preview stays local and does not imply Discord accepted a payload. When a manual override is active, edits validate, persist, and republish after the existing 700ms debounce. When runtime is off, edits remain a draft until Turn On.

The preview keeps activity type, formatted headline, details, state, elapsed/countdown/range, platform, up to two action labels, account status, large artwork, and optional small artwork distinct.

## Artwork and privacy

Gallery imports stay private by default. Automatic public hosting remains a separate opt-in through the user's Discord webhook. Gecko uploads the image as a webhook attachment and uses Discord's `mp:` media-proxy reference; it does not add a third-party host. Stable `gecko:<id>` references continue to be re-hosted before the 12-hour reference expiry. Automatic artwork cache remains bounded at 200 SHA-256 keyed entries and does not consume the user's 40-item Gallery quota.

The Discord session import remains an isolated WebView flow, not OAuth2. The credential remains encrypted locally with Android Keystore and must never appear in UI logs or copy actions.

## Native constraints

- Keep native Android controls, system dialogs, permissions hand-offs, focus, touch feedback, and Back behavior.
- Preserve system-bar and IME inset handling.
- Keep interactive targets at least 48dp high and text in `sp`.
- Do not add a UI framework dependency or migrate to Compose for visual consistency alone.
- Automation remains disabled by default where existing configuration requires opt-in. No Experimental routes or features exist in the inspected implementation.
