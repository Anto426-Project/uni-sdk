package com.anto426.unisdk.internal.library

import com.anto426.unisdk.errors.UniSdkErrorCode
import com.anto426.unisdk.errors.UniSdkException
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.json.*

private val DWR_VAR_NAME_REGEX = Regex("s[0-9]+")
private val DWR_NUMBER_REGEX = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")

internal fun invalidLibraryResponse(): Nothing = throw UniSdkException(UniSdkErrorCode.LIBRARY_RESPONSE_INVALID)

/** Data-only subset of DWR. Never evaluates scripts, constructors, functions or property getters. */
internal class LibraryDwrReader(private val source: String) {
    private sealed interface Node
    private class Atom(val value: JsonElement) : Node
    private class Obj(val fields: MutableMap<String, Node> = linkedMapOf()) : Node
    private class Arr(val fields: MutableMap<Int, Node> = linkedMapOf()) : Node
    private class Ref(val name: String) : Node
    private val variables = mutableMapOf<String, Node>()
    private var position = 0
    private var nodes = 0

    fun response(batch: String, call: String = "0"): JsonElement {
        if (source.length > 2 * 1024 * 1024) invalidLibraryResponse()
        whitespace()
        if (consume("throw")) {
            if (string() != "allowScriptTagRemoting is false.") invalidLibraryResponse()
            expect(";")
        }
        var result: Node? = null
        while (true) {
            whitespace()
            if (position == source.length) break
            when {
                consume("var ") -> {
                    do {
                        val name = identifier()
                        if (!name.matches(DWR_VAR_NAME_REGEX) || variables.containsKey(name)) invalidLibraryResponse()
                        expect("=")
                        variables[name] = value(0)
                    } while (consume(","))
                    expect(";")
                }
                consume("dwr.engine._remoteHandleCallback") -> {
                    if (result != null) invalidLibraryResponse()
                    expect("(")
                    if (string() != batch) invalidLibraryResponse()
                    expect(",")
                    if (string() != call) invalidLibraryResponse()
                    expect(",")
                    result = value(0)
                    expect(")"); expect(";")
                }
                source.startsWith("dwr.engine._remoteHandleException", position) ||
                    source.startsWith("dwr.engine._remoteHandleBatchException", position) ||
                    source.startsWith("dwr.engine._handleBatchException", position) ->
                    throw UniSdkException(UniSdkErrorCode.LIBRARY_REQUEST_FAILED)
                else -> {
                    val target = variables[identifier()] ?: invalidLibraryResponse()
                    val key = if (consume(".")) identifier() else {
                        expect("[")
                        val k = if (peek() == '\'' || peek() == '"') string() else number()
                        expect("]"); k
                    }
                    expect("=")
                    val child = value(0)
                    when (target) {
                        is Obj -> target.fields[key] = child
                        is Arr -> {
                            val index = key.toIntOrNull()?.takeIf { it in 0..20000 } ?: invalidLibraryResponse()
                            target.fields[index] = child
                        }
                        else -> invalidLibraryResponse()
                    }
                    expect(";")
                }
            }
        }
        return resolve(result ?: invalidLibraryResponse(), 0)
    }

    /** Reads the primitive arguments of a known inline handler, without executing its callback. */
    fun arguments(count: Int): List<JsonElement> = buildList {
        repeat(count) { index ->
            if (index > 0) expect(",")
            add(resolve(value(0), 0))
        }
    }

    fun literal(): JsonElement {
        val result = resolve(value(0), 0)
        whitespace()
        if (position != source.length) invalidLibraryResponse()
        return result
    }

    private fun value(depth: Int): Node {
        if (depth > 64 || ++nodes > 40000) invalidLibraryResponse()
        whitespace()
        return when (peek()) {
            '\'', '"' -> Atom(JsonPrimitive(string()))
            '{' -> {
                expect("{")
                val result = Obj()
                if (!consume("}")) {
                    do {
                        val key = if (peek() == '\'' || peek() == '"') string() else identifier()
                        expect(":")
                        if (result.fields.put(key, value(depth + 1)) != null) invalidLibraryResponse()
                    } while (consume(","))
                    expect("}")
                }
                result
            }
            '[' -> {
                expect("[")
                val result = Arr()
                if (!consume("]")) {
                    var i = 0
                    do { result.fields[i++] = value(depth + 1) } while (consume(","))
                    expect("]")
                }
                result
            }
            '-', in '0'..'9' -> Atom(Json.parseToJsonElement(number()))
            else -> when (val name = identifier()) {
                "true" -> Atom(JsonPrimitive(true))
                "false" -> Atom(JsonPrimitive(false))
                "null" -> Atom(JsonNull)
                else -> if (name.matches(DWR_VAR_NAME_REGEX)) Ref(name) else invalidLibraryResponse()
            }
        }
    }

    private fun resolve(node: Node, depth: Int): JsonElement {
        if (depth > 64 || ++nodes > 80000) invalidLibraryResponse()
        return when (node) {
            is Atom -> node.value
            is Ref -> resolve(variables[node.name] ?: invalidLibraryResponse(), depth + 1)
            is Obj -> JsonObject(node.fields.mapValues { resolve(it.value, depth + 1) })
            is Arr -> {
                if (node.fields.keys.sorted() != (0 until node.fields.size).toList()) invalidLibraryResponse()
                JsonArray((0 until node.fields.size).map { resolve(node.fields.getValue(it), depth + 1) })
            }
        }
    }

    private fun string(): String {
        whitespace()
        val quote = peek()
        if (quote != '\'' && quote != '"') invalidLibraryResponse()
        position++
        return buildString {
            while (position < source.length) {
                val c = source[position++]
                if (c == quote) return@buildString
                if (c == '\\') {
                    if (position == source.length) invalidLibraryResponse()
                    append(when (val escape = source[position++]) {
                        '\\', '\'', '"', '/' -> escape
                        'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'; 'b' -> '\b'; 'f' -> '\u000C'
                        'u' -> {
                            if (position + 4 > source.length) invalidLibraryResponse()
                            source.substring(position, position + 4).toIntOrNull(16)?.toChar()
                                ?.also { position += 4 } ?: invalidLibraryResponse()
                        }
                        else -> invalidLibraryResponse()
                    })
                } else {
                    if (c < ' ') invalidLibraryResponse()
                    append(c)
                }
            }
            invalidLibraryResponse()
        }
    }

    private fun identifier(): String {
        whitespace()
        val start = position
        while (position < source.length && (source[position].isLetterOrDigit() || source[position] == '_' || source[position] == '$')) position++
        if (start == position) invalidLibraryResponse()
        return source.substring(start, position)
    }

    private fun number(): String {
        whitespace()
        val match = DWR_NUMBER_REGEX.find(source, position)
            ?.takeIf { it.range.first == position } ?: invalidLibraryResponse()
        position += match.value.length
        return match.value
    }

    private fun whitespace() {
        while (position < source.length) {
            when {
                source[position].isWhitespace() -> position++
                source.startsWith("//", position) -> position = source.indexOf('\n', position).let { if (it < 0) source.length else it + 1 }
                else -> return
            }
        }
    }
    private fun peek(): Char { whitespace(); return source.getOrNull(position) ?: '\u0000' }
    private fun consume(token: String): Boolean {
        whitespace()
        if (!source.startsWith(token, position)) return false
        position += token.length
        return true
    }
    private fun expect(token: String) { if (!consume(token)) invalidLibraryResponse() }
}

internal fun libraryDwrBody(service: String, method: String, args: List<JsonElement>, batch: Int, scriptId: String): String {
    val lines = linkedMapOf("callCount" to "1", "page" to "/SebinaOpac/.do?sysb=universita".encodeURLParameter(),
        "httpSessionId" to "", "scriptSessionId" to scriptId, "c0-scriptName" to service,
        "c0-methodName" to method, "c0-id" to "0", "batchId" to batch.toString())
    var child = 0
    fun encode(element: JsonElement): String = when (element) {
        JsonNull -> "null:null"
        is JsonPrimitive -> when {
            element.isString -> "string:" + element.content.encodeURLParameter()
            element.booleanOrNull != null -> "boolean:" + element.content
            else -> "number:" + element.content
        }
        is JsonObject -> "Object_Object:{" + element.entries.joinToString(", ") { (key, value) ->
            val name = "c0-e${++child}"
            lines[name] = encode(value)
            key.encodeURLParameter() + ":reference:" + name
        } + "}"
        is JsonArray -> "Array:[" + element.joinToString(",") { value ->
            val name = "c0-e${++child}"
            lines[name] = encode(value)
            "reference:$name"
        } + "]"
    }
    args.forEachIndexed { index, element -> lines["c0-param$index"] = encode(element) }
    return lines.entries.joinToString("\n", postfix = "\n") { (key, value) -> "$key=$value" }
}

internal fun JsonElement.textOrNull(): String? = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
internal fun JsonObject.string(key: String): String = this[key]?.textOrNull() ?: invalidLibraryResponse()
internal fun JsonElement.dto(allowLoginForm: Boolean = false): JsonObject {
    val dto = this as? JsonObject ?: invalidLibraryResponse()
    val json = dto["json"]?.textOrNull()?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    if (dto["secureCheck"] == JsonPrimitive(false) || (!allowLoginForm && json?.get("action") == JsonPrimitive("loginAction")))
        throw UniSdkException(UniSdkErrorCode.LIBRARY_SESSION_EXPIRED)
    if (dto["error"]?.let { it != JsonNull && it != JsonPrimitive("") } == true ||
        dto["exception"]?.let { it != JsonNull && it != JsonPrimitive("null") && it != JsonPrimitive("") } == true)
        throw UniSdkException(UniSdkErrorCode.LIBRARY_REQUEST_FAILED)
    (dto["message"] as? JsonObject)?.let {
        if ((it["level"] as? JsonPrimitive)?.intOrNull == 2)
            throw UniSdkException(UniSdkErrorCode.LIBRARY_BOOKING_REJECTED)
    }
    return dto
}
