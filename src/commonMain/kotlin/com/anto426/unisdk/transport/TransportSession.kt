package com.anto426.unisdk.transport

/**
 * Opaque capability granting access to one authenticated transport-portal session.
 *
 * It intentionally contains no public identifier, cookie or serializable state. A session is
 * accepted only by the SDK instance that created it and becomes unusable after
 * [TransportService.closeTransportSession].
 */
class TransportSession internal constructor() {
    override fun toString(): String = "TransportSession([REDACTED])"
}

class InvalidTransportSessionException internal constructor() :
    IllegalStateException("The transport session is closed or belongs to another SDK instance")
