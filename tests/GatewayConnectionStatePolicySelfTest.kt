package app.geckopresence.host.core

import app.geckopresence.host.core.GatewayConnectionStatePolicy.ConnectDecision

fun main() {
    // A connect request while a live connection exists keeps the running loop untouched.
    check(
        GatewayConnectionStatePolicy.connectDecision(
            connectionActive = true,
            disconnectPending = false,
        ) == ConnectDecision.ALREADY_ACTIVE,
    )

    // Turn Off followed by a fast Turn On: the pending teardown must not win.
    check(
        GatewayConnectionStatePolicy.connectDecision(
            connectionActive = true,
            disconnectPending = true,
        ) == ConnectDecision.SUPERSEDE_PENDING_DISCONNECT,
    )

    // Nothing is running: start a fresh connection loop.
    check(
        GatewayConnectionStatePolicy.connectDecision(
            connectionActive = false,
            disconnectPending = false,
        ) == ConnectDecision.START,
    )
    check(
        GatewayConnectionStatePolicy.connectDecision(
            connectionActive = false,
            disconnectPending = true,
        ) == ConnectDecision.START,
    )

    // Teardown clears session state only when no newer connect started meanwhile.
    check(GatewayConnectionStatePolicy.shouldApplyTeardown(requestGeneration = 4L, currentGeneration = 4L))
    check(!GatewayConnectionStatePolicy.shouldApplyTeardown(requestGeneration = 4L, currentGeneration = 5L))

    println("GatewayConnectionStatePolicySelfTest: OK")
}
