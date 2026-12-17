# Reference notes

Current 0.6.6+ implementation references:

- Discord Gateway v10 public documentation for Hello, Heartbeat, Identify, Resume, Presence Update, and close-code behavior. The public docs primarily describe bot/application clients; Gecko's user-session Identify compatibility fields are not documented by Discord.
- Public Kizzy Android source is used only as a behavioral reference for the observed user-session Gateway shape and local Discord web-session import pattern. Kizzy's GPL-3.0 source is not copied into Gecko.
- Ktor 2.3.13 client WebSockets documentation and API surface are used for the Kotlin WebSocket transport. This version remains on the 2.x line to avoid an unverified Kotlin toolchain migration from Kotlin Gradle Plugin 2.0.21.
- Android Developers documentation for WebView data-directory isolation and Android Keystore AES/GCM key management informs the local session vault.

Gecko 0.6.5 removed the Discord Social SDK AAR, JNI bridge, CMake project, and native Discord SDK bootstrap. The transport is Kotlin/Ktor only.

## Artwork hosting references (0.6.6)

- The Discord artwork transport uses the user's own Discord webhook: `POST` the image as a multipart attachment to the webhook execute endpoint, then convert the returned signed `cdn.discordapp.com` attachment URL into an `mp:` media-proxy reference. No third-party image host, Worker, or Gecko server is involved.
- `DiscordArtworkUploader` pins `discord.com`, disables redirects, bounds connect/read timeouts and response bytes (64 KB), validates the returned message ID and attachment CDN host, and deletes obsolete webhook messages best-effort.
- Studio and app profiles persist a stable `gecko:<id>` local reference. `ArtworkAutoPublisher` re-hosts and re-registers the image before the 12-hour media-proxy reference TTL expires, with a bounded 200-entry SHA-256 URL cache and in-memory bitmap processing.
- The webhook URL is stored as AES-GCM ciphertext under a dedicated Android Keystore key (`ArtworkUploadCredentialVault`); automatic artwork defaults on but is inactive until a webhook is saved. Legacy Imgur URL records remain readable for migration/backwards compatibility.
