package com.venusta.app

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

sealed interface VenustaLink { val serverUrl: String }
data class EnrollmentLink(override val serverUrl: String, val inviteCode: String?) : VenustaLink
data class GroupInviteLink(override val serverUrl: String, val inviteCode: String) : VenustaLink

fun parseVenustaLink(raw: String?): VenustaLink? = runCatching {
    val uri = URI(raw ?: return null)
    val linkHost = uri.host?.lowercase()
    if (!uri.scheme.equals("venusta", true) || linkHost !in setOf("connect", "join-group")) return null
    val parameters = uri.rawQuery.orEmpty().split('&').mapNotNull { part ->
        val pieces = part.split('=', limit = 2)
        if (pieces.size != 2) null else decode(pieces[0]) to decode(pieces[1])
    }.toMap()
    val serverUrl = parameters["server"]?.trim()?.trimEnd('/') ?: return null
    val server = URI(serverUrl)
    if (!server.scheme.equals("https", true) || server.host.isNullOrBlank() || server.userInfo != null || server.query != null || server.fragment != null || server.path !in setOf("", "/")) return null
    when (linkHost) {
        "connect" -> {
            val invite = parameters["invite"]?.trim()?.uppercase()?.takeIf(::validInvite)
            EnrollmentLink(serverUrl, invite)
        }
        "join-group" -> {
            val invite = parameters["code"]?.trim()?.uppercase()?.takeIf(::validInvite) ?: return null
            GroupInviteLink(serverUrl, invite)
        }
        else -> null
    }
}.getOrNull()

fun parseEnrollmentLink(raw: String?): EnrollmentLink? = parseVenustaLink(raw) as? EnrollmentLink

fun enrollmentDeepLink(serverUrl: String, inviteCode: String? = null): String = buildString {
    append("venusta://connect?server=")
    append(encode(serverUrl.trim().trimEnd('/')))
    inviteCode?.takeIf(String::isNotBlank)?.let { append("&invite="); append(encode(it.trim().uppercase())) }
}

fun groupInviteDeepLink(serverUrl: String, inviteCode: String): String =
    "venusta://join-group?server=${encode(serverUrl.trim().trimEnd('/'))}&code=${encode(inviteCode.trim().uppercase())}"

private fun validInvite(value: String) = value.matches(Regex("[A-Z0-9]{8,64}"))
private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

private fun decode(value: String): String = URLDecoder.decode(value, StandardCharsets.UTF_8.name())
