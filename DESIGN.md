# Gecko Android Design System

Mode: Operate. The app is a working Android utility; state clarity and native conventions outrank atmosphere.

## Direction

**Neon rainfall, instrument clarity.** Keep BitChord's information organization and product polish as the quality bar. Use Cyberpunk: Edgerunners only as an atmospheric reference: wet asphalt, night signage, restrained acid light, and confident contrast. No copied compositions, logos, characters, or proprietary artwork.

The first Home viewport answers three questions in order: Is Gecko running? What activity is active? Is Discord connected? The signature move is a quiet signal path from local detection to activity preview to Gateway, with state shown in labels and color together.

## Color roles

| Token | Value | Use |
|---|---|---|
| `app_background` | `#0B0D12` | Ink-charcoal screen ground |
| `app_surface` | `#151922` | Main grouped surfaces |
| `app_surface_raised` | `#1B2029` | Inputs, preview and selected surfaces |
| `app_surface_deep` | `#20242D` | Discord activity preview |
| `app_accent` | `#D5F270` | Primary action and selected navigation only |
| `app_info` | `#7EDDE8` | Source and Gateway information |
| `app_success` | `#87D6AB` | Confirmed running/connected state |
| `app_danger` | `#F27A96` | Error and destructive runtime action |
| `app_text` | `#F4F4EF` | Primary copy |
| `app_text_secondary` | `#C7CBD3` | Supporting copy |
| `app_text_muted` | `#9AA2AF` | Helper text and secondary metadata |
| `app_outline` | `#626D7C` | Field boundaries; 3.35:1 on main surface |
| `app_divider` | `#303743` | Quiet decorative separators and signal connectors |

Use a color only when it carries an action or state. No glow, gradient chrome, neon borders on every surface, or color-only status.

## Type

Use Android system sans for UI and body copy. Use `sans-serif-condensed` for screen and section titles. Reserve monospace for short state values, source identifiers, timestamps, and diagnostics. Scale all text in `sp`; labels remain readable at large font scale.

| Role | Size | Weight |
|---|---:|---|
| Screen title | 24sp | Semibold |
| Section title | 18sp | Semibold |
| Body | 14sp | Regular |
| Supporting | 12sp | Regular |
| Operational label | 11sp | Medium |
| Technical value | 11–12sp | Monospace |

## Layout and navigation

- Keep grouped controls 4–8dp apart, related fields 12–16dp apart, and major sections 24dp apart.
- Compact width or constrained-height windows use five-item bottom navigation: Home, Sources, Studio, Library, Settings.
- Medium width with adequate height uses a labeled rail. Expanded windows use a wider labeled rail and a centered content column.
- Bottom navigation height grows with system font scale; Android semantics keep complete destination names available.
- Preserve Android system Back and platform dialogs. Respect status, navigation, display-cutout, and IME insets.
- Keep controls at least 48dp high. Use a single scroll column on phones and a capped reading width on larger windows.

## Components

- Cards use a quiet raised fill with 18dp corners. Inputs use 14dp corners. Reserve outlines for fields and focus states.
- Primary buttons use the lime role. Secondary actions use a tonal surface. Destructive actions use danger only when their consequence is clear.
- Inputs use a visible label, 48dp minimum height, native keyboard behavior, and a distinct focus ring.
- Switches and pickers remain native Android controls.
- Status rows pair a concise label, readable state text, and semantic color.
- Empty, loading, failure, disabled, and selected states explain what happened and how to continue.
- Transient outcomes use Android's accessible feedback patterns; destructive or credential decisions require clear confirmation.

## Motion and accessibility

Use native touch feedback and short state transitions; add no decorative animation. Keep system font scaling, TalkBack order, keyboard focus, 48dp targets, and text contrast in scope. Never use color alone to convey engine, Gateway, permission, or source state.

## Product invariants

- Home owns one Turn On / Turn Off action for the engine and Gateway together.
- Local preview is not proof of Discord delivery.
- Secure and automation variants show only capabilities they actually include.
- Gallery is private local storage; automatic artwork hosting remains a separate explicit opt-in through the user's Discord webhook.
- Profiles and presets remain local and retain every existing field and action.
- Session import remains clearly disclosed as a sensitive, non-OAuth2 bearer-credential flow and keeps its isolated WebView and Keystore boundary.
- Multi-Activity Mode is a direct Experimental control in Settings, OFF by default. Explain unsupported Discord user-session behavior and keep Home's local preview separate from delivery confirmation. Manual overrides and custom presets can stack as separate cards; card order is priority descending, with no artificial card-count limit.
