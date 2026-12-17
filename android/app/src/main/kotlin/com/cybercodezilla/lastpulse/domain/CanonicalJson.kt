package com.cybercodezilla.lastpulse.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest
import java.util.Base64

/**
 * Deterministic RFC 8785 JSON canonicalization, strict JSON parsing (rejecting duplicate keys),
 * SHA-256 hex digesting, and unpadded base64url encoding/decoding.
 */
object CanonicalJson {
    private val base64UrlEncoder = Base64.getUrlEncoder().withoutPadding()
    private val base64UrlDecoder = Base64.getUrlDecoder()
    private val validBase64UrlRegex = Regex("^[A-Za-z0-9_-]+$")
    private val jsonParser = Json {
        ignoreUnknownKeys = false
        isLenient = false
    }

    /**
     * Serializes [element] following RFC 8785 JCS key ordering (lexicographic UTF-16 code units)
     * with zero extra whitespace.
     */
    fun canonicalize(element: JsonElement): String {
        val sb = StringBuilder()
        writeElement(element, sb)
        return sb.toString()
    }

    fun canonicalBytes(element: JsonElement): ByteArray =
        canonicalize(element).toByteArray(Charsets.UTF_8)

    fun canonicalizeJsonString(raw: String): String {
        val parsed = parseStrictJson(raw)
        return canonicalize(parsed)
    }

    /**
     * Parses JSON while explicitly rejecting duplicate object keys at any nesting depth.
     */
    fun parseStrictJson(raw: String): JsonElement {
        validateNoDuplicateKeys(raw)
        return jsonParser.parseToJsonElement(raw)
    }

    private fun writeElement(element: JsonElement, sb: StringBuilder) {
        when (element) {
            is JsonNull -> sb.append("null")
            is JsonPrimitive -> {
                if (element.isString) {
                    writeEscapedString(element.content, sb)
                } else {
                    sb.append(element.content)
                }
            }
            is JsonArray -> {
                sb.append('[')
                element.forEachIndexed { index, child ->
                    if (index > 0) sb.append(',')
                    writeElement(child, sb)
                }
                sb.append(']')
            }
            is JsonObject -> {
                sb.append('{')
                val sortedKeys = element.keys.sortedWith { a, b -> compareUtf16(a, b) }
                sortedKeys.forEachIndexed { index, key ->
                    if (index > 0) sb.append(',')
                    writeEscapedString(key, sb)
                    sb.append(':')
                    writeElement(element.getValue(key), sb)
                }
                sb.append('}')
            }
        }
    }

    private fun compareUtf16(a: String, b: String): Int {
        val minLen = minOf(a.length, b.length)
        for (i in 0 until minLen) {
            val diff = a[i].code - b[i].code
            if (diff != 0) return diff
        }
        return a.length - b.length
    }

    private fun writeEscapedString(value: String, sb: StringBuilder) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u")
                        sb.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    /**
     * Lightweight recursive-descent scanner ensuring no JSON object in [raw] contains duplicate keys.
     */
    private fun validateNoDuplicateKeys(raw: String) {
        var idx = 0
        val n = raw.length

        fun skipWs() {
            while (idx < n && raw[idx] in charArrayOf(' ', '\t', '\r', '\n')) idx++
        }

        fun readString(): String {
            if (idx >= n || raw[idx] != '"') throw IllegalArgumentException("Expected JSON string at $idx")
            idx++
            val out = StringBuilder()
            while (idx < n) {
                val c = raw[idx++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (idx >= n) throw IllegalArgumentException("Unterminated escape")
                        val esc = raw[idx++]
                        when (esc) {
                            '"', '\\', '/' -> out.append(esc)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (idx + 4 > n) throw IllegalArgumentException("Invalid unicode escape")
                                val hex = raw.substring(idx, idx + 4)
                                out.append(hex.toInt(16).toChar())
                                idx += 4
                            }
                            else -> throw IllegalArgumentException("Unknown escape \\$esc")
                        }
                    }
                    else -> out.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        fun scanValue(depth: Int) {
            if (depth > 64) throw IllegalArgumentException("JSON nesting exceeds limit")
            skipWs()
            if (idx >= n) throw IllegalArgumentException("Unexpected end of JSON")
            when (raw[idx]) {
                '{' -> {
                    idx++
                    skipWs()
                    val seen = HashSet<String>()
                    if (idx < n && raw[idx] == '}') {
                        idx++
                        return
                    }
                    while (true) {
                        skipWs()
                        val key = readString()
                        if (!seen.add(key)) {
                            throw IllegalArgumentException("Duplicate JSON key detected: $key")
                        }
                        skipWs()
                        if (idx >= n || raw[idx] != ':') throw IllegalArgumentException("Expected ':' at $idx")
                        idx++
                        scanValue(depth + 1)
                        skipWs()
                        if (idx >= n) throw IllegalArgumentException("Unterminated JSON object")
                        when (raw[idx]) {
                            ',' -> idx++
                            '}' -> {
                                idx++
                                return
                            }
                            else -> throw IllegalArgumentException("Expected ',' or '}' at $idx")
                        }
                    }
                }
                '[' -> {
                    idx++
                    skipWs()
                    if (idx < n && raw[idx] == ']') {
                        idx++
                        return
                    }
                    while (true) {
                        scanValue(depth + 1)
                        skipWs()
                        if (idx >= n) throw IllegalArgumentException("Unterminated JSON array")
                        when (raw[idx]) {
                            ',' -> idx++
                            ']' -> {
                                idx++
                                return
                            }
                            else -> throw IllegalArgumentException("Expected ',' or ']' at $idx")
                        }
                    }
                }
                '"' -> readString()
                else -> {
                    val start = idx
                    while (idx < n && raw[idx] !in charArrayOf(',', ']', '}', ' ', '\t', '\r', '\n')) {
                        idx++
                    }
                    if (idx == start) throw IllegalArgumentException("Invalid token at $idx")
                }
            }
        }

        scanValue(0)
        skipWs()
        if (idx != n) throw IllegalArgumentException("Trailing content at $idx")
    }

    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    fun sha256Hex(bytes: ByteArray): String =
        sha256(bytes).joinToString("") { "%02x".format(it) }

    fun base64UrlEncode(bytes: ByteArray): String =
        base64UrlEncoder.encodeToString(bytes)

    fun base64UrlDecode(encoded: String): ByteArray {
        require(encoded.isNotEmpty() && validBase64UrlRegex.matches(encoded)) {
            "Invalid unpadded base64url string"
        }
        return base64UrlDecoder.decode(encoded)
    }
}
