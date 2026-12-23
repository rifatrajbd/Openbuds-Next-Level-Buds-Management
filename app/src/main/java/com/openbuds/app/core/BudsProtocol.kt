package com.openbuds.app.core

import java.util.UUID

/** One message to the buds. [replyId] identifies the answer that completes it. */
class Request(val id: Int, val payload: ByteArray, val replyId: Int, val attempts: Int = 3)

class Frame(val id: Int, val payload: ByteArray)

/** How to carry out a command: [writes] in order until one is refused, then [reads] to confirm. */
class Exchange(val writes: List<Request>, val reads: List<Request> = emptyList())

/** [status] is 0 when the frame isn't a refusal; other values are the brand's reason codes. */
class Decoded(val state: BudsState, val status: Int = 0, val event: BudsEvent? = null)

/**
 * A brand's wire protocol. To support another brand, implement this and
 * register its models in [Catalog]; nothing else in the app is brand-specific.
 * Instances hold per-connection state, so create one per connection.
 */
interface BudsProtocol {
    /** RFCOMM services to try, most likely first. */
    val services: List<UUID>

    /** Read-only questions asked after connecting. The first one must always be answered. */
    val handshake: List<(BudsState) -> Request?>

    fun encode(command: BudsCommand, state: BudsState): Exchange
    fun frame(request: Request): ByteArray

    /** Accepts any slice of the incoming stream and returns the frames it completes. */
    fun feed(bytes: ByteArray, length: Int): List<Frame>
    fun decode(state: BudsState, frame: Frame): Decoded

    /** Explains a refusal to the user. [status] is null when the buds didn't answer. */
    fun explain(status: Int?): String
}
