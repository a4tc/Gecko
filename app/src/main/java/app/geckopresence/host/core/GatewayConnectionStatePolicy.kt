package app.geckopresence.host.core

/**
 * Pure lifecycle decision for the Discord Gateway connection.
 *
 * Disconnect tears the socket down asynchronously. A connect that arrives before that teardown
 * finishes must supersede it; otherwise the teardown clears the token of the new connection and
 * the connection loop exits immediately.
 */
object GatewayConnectionStatePolicy {
    enum class ConnectDecision {
        /** No live loop: start a fresh connection loop. */
        START,
        /** A live loop already serves the request: keep it. */
        ALREADY_ACTIVE,
        /** A disconnect is still tearing down: take it over instead of dropping the connect. */
        SUPERSEDE_PENDING_DISCONNECT,
    }

    fun connectDecision(connectionActive: Boolean, disconnectPending: Boolean): ConnectDecision = when {
        connectionActive && disconnectPending -> ConnectDecision.SUPERSEDE_PENDING_DISCONNECT
        connectionActive -> ConnectDecision.ALREADY_ACTIVE
        else -> ConnectDecision.START
    }

    /** Teardown may clear session state only if no newer connect bumped the generation. */
    fun shouldApplyTeardown(requestGeneration: Long, currentGeneration: Long): Boolean =
        requestGeneration == currentGeneration
}
