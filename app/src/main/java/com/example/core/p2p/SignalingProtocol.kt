package com.example.core.p2p

import org.json.JSONObject

/**
 * Pure JSON wire contract for the stateless RAM-only signaling server (Step 6).
 *
 * Privacy guarantees:
 * - Carries only short-lived Dropr IDs and WebRTC SDP / ICE negotiation envelopes.
 * - Never carries file contents, filenames, or persistent accounts.
 * - No hardcoded production URL is shipped; callers supply an explicit server endpoint when
 *   a self-hosted signaling/TURN deployment is configured.
 */
data class SignalingConfig(
    val webSocketUrl: String,
    val turnUrls: List<String> = emptyList(),
) {
    fun isConfigured(): Boolean =
        webSocketUrl.startsWith("wss://") || webSocketUrl.startsWith("ws://")
}

sealed interface SignalingMessage {
    data class Register(val droprId: String) : SignalingMessage
    data class Offer(val fromId: String, val toId: String, val sdp: String) : SignalingMessage
    data class Answer(val fromId: String, val toId: String, val sdp: String) : SignalingMessage
    data class IceCandidate(
        val fromId: String,
        val toId: String,
        val candidate: String,
        val sdpMid: String,
        val sdpMLineIndex: Int,
    ) : SignalingMessage
    data class Bye(val fromId: String, val toId: String) : SignalingMessage
    data class Error(val code: String) : SignalingMessage
}

object SignalingProtocol {
    private const val MAX_MESSAGE_BYTES = 64 * 1024 // Prevent abusive signaling payloads
    private val ID_REGEX = Regex("^[A-Za-z0-9_-]{4,24}$")

    fun isValidDroprId(id: String?): Boolean = !id.isNullOrBlank() && ID_REGEX.matches(id)

    fun encode(message: SignalingMessage): String {
        val obj = JSONObject()
        when (message) {
            is SignalingMessage.Register -> {
                obj.put("type", "register")
                obj.put("id", message.droprId)
            }
            is SignalingMessage.Offer -> {
                obj.put("type", "offer")
                obj.put("from", message.fromId)
                obj.put("to", message.toId)
                obj.put("sdp", message.sdp)
            }
            is SignalingMessage.Answer -> {
                obj.put("type", "answer")
                obj.put("from", message.fromId)
                obj.put("to", message.toId)
                obj.put("sdp", message.sdp)
            }
            is SignalingMessage.IceCandidate -> {
                obj.put("type", "ice")
                obj.put("from", message.fromId)
                obj.put("to", message.toId)
                obj.put("candidate", message.candidate)
                obj.put("sdpMid", message.sdpMid)
                obj.put("sdpMLineIndex", message.sdpMLineIndex)
            }
            is SignalingMessage.Bye -> {
                obj.put("type", "bye")
                obj.put("from", message.fromId)
                obj.put("to", message.toId)
            }
            is SignalingMessage.Error -> {
                obj.put("type", "error")
                obj.put("code", message.code)
            }
        }
        return obj.toString()
    }

    fun decode(rawJson: String?): SignalingMessage? {
        if (rawJson.isNullOrBlank() || rawJson.length > MAX_MESSAGE_BYTES) return null
        return runCatching {
            val obj = JSONObject(rawJson)
            when (obj.optString("type")) {
                "register" -> {
                    val id = obj.optString("id")
                    if (isValidDroprId(id)) SignalingMessage.Register(id) else null
                }
                "offer" -> {
                    val from = obj.optString("from")
                    val to = obj.optString("to")
                    val sdp = obj.optString("sdp")
                    if (isValidDroprId(from) && isValidDroprId(to) && sdp.isNotBlank()) {
                        SignalingMessage.Offer(from, to, sdp)
                    } else null
                }
                "answer" -> {
                    val from = obj.optString("from")
                    val to = obj.optString("to")
                    val sdp = obj.optString("sdp")
                    if (isValidDroprId(from) && isValidDroprId(to) && sdp.isNotBlank()) {
                        SignalingMessage.Answer(from, to, sdp)
                    } else null
                }
                "ice" -> {
                    val from = obj.optString("from")
                    val to = obj.optString("to")
                    val candidate = obj.optString("candidate")
                    val mid = obj.optString("sdpMid")
                    val idx = obj.optInt("sdpMLineIndex", -1)
                    if (isValidDroprId(from) && isValidDroprId(to) && candidate.isNotBlank() && idx >= 0) {
                        SignalingMessage.IceCandidate(from, to, candidate, mid, idx)
                    } else null
                }
                "bye" -> {
                    val from = obj.optString("from")
                    val to = obj.optString("to")
                    if (isValidDroprId(from) && isValidDroprId(to)) SignalingMessage.Bye(from, to) else null
                }
                "error" -> {
                    val code = obj.optString("code")
                    if (code.isNotBlank()) SignalingMessage.Error(code.take(32)) else null
                }
                else -> null
            }
        }.getOrNull()
    }
}
