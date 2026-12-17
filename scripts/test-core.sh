#!/usr/bin/env sh
set -eu

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
KOTLINC="${KOTLINC:-kotlinc}"
JAVA="${JAVA:-java}"
OUT="${TMPDIR:-/tmp}/gecko-presence-core-tests.jar"

"$KOTLINC" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/PresenceRules.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/ArtworkMediaPolicy.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/DiscordArtworkPolicy.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/ArtworkUploadTokenSecurity.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/PresenceActivityMapper.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/AppPresenceProfile.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/PresenceUpdate.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/PresenceSourceArbiter.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/AppActivityRules.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/ForegroundEventReducer.kt" \
  "$ROOT/tests/ForegroundEventReducerSelfTest.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/RpcStartupPolicy.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/RuntimeTogglePolicy.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/PresenceTimestampPolicy.kt" \
  "$ROOT/tests/PresenceTimestampPolicySelfTest.kt" \
  "$ROOT/tests/RuntimeTogglePolicySelfTest.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/DiscordTokenSecurity.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/PresenceActivity.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/DiscordGatewayProtocol.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/GatewayCloseCodePolicy.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/GatewayInvalidSessionPolicy.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/GatewayConnectionStatePolicy.kt" \
  "$ROOT/tests/GatewayConnectionStatePolicySelfTest.kt" \
  "$ROOT/app/src/main/java/app/geckopresence/host/core/SensitiveDataRedactor.kt" \
  "$ROOT/tests/PresenceRulesSelfTest.kt" \
  "$ROOT/tests/DiscordTokenSecuritySelfTest.kt" \
  "$ROOT/tests/DiscordGatewayProtocolSelfTest.kt" \
  "$ROOT/tests/AppPresenceProfileSelfTest.kt" \
  "$ROOT/tests/GatewayFuzzSelfTest.kt" \
  "$ROOT/tests/ArtworkMediaPolicySelfTest.kt" \
  "$ROOT/tests/ArtworkUploadSecuritySelfTest.kt" \
  "$ROOT/tests/DiscordArtworkPolicySelfTest.kt" \
  -include-runtime -d "$OUT"
"$JAVA" -cp "$OUT" app.geckopresence.host.core.PresenceRulesSelfTestKt
"$JAVA" -cp "$OUT" app.geckopresence.host.core.DiscordTokenSecuritySelfTest
"$JAVA" -cp "$OUT" app.geckopresence.host.core.DiscordGatewayProtocolSelfTest
"$JAVA" -cp "$OUT" app.geckopresence.host.core.AppPresenceProfileSelfTestKt
"$JAVA" -cp "$OUT" app.geckopresence.host.core.GatewayFuzzSelfTestKt
"$JAVA" -cp "$OUT" app.geckopresence.host.core.ArtworkMediaPolicySelfTestKt
"$JAVA" -cp "$OUT" app.geckopresence.host.core.ForegroundEventReducerSelfTestKt
"$JAVA" -cp "$OUT" app.geckopresence.host.core.RuntimeTogglePolicySelfTestKt
"$JAVA" -cp "$OUT" app.geckopresence.host.core.PresenceTimestampPolicySelfTestKt
"$JAVA" -cp "$OUT" app.geckopresence.host.core.GatewayConnectionStatePolicySelfTestKt
"$JAVA" -cp "$OUT" app.geckopresence.host.core.ArtworkUploadSecuritySelfTestKt
"$JAVA" -cp "$OUT" app.geckopresence.host.core.DiscordArtworkPolicySelfTestKt
