package com.anto426.uniapp.backend

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies
import okhttp3.Dns
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

internal actual fun createDefaultBackendHttpClient(): HttpClient =
    HttpClient(OkHttp) {
        val tlsTrustMaterial = AndroidSignedTlsCertificateBundle.createTrustMaterial()
        expectSuccess = false
        install(HttpTimeout) {
            requestTimeoutMillis = 25_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 25_000
        }
        install(HttpCookies) { storage = AcceptAllCookiesStorage() }
        engine {
            config {
                dns(AppDnsResolver())
                sslSocketFactory(
                    tlsTrustMaterial.sslSocketFactory,
                    tlsTrustMaterial.trustManager,
                )
            }
        }
    }

private class AppDnsResolver(
    private val servers: List<InetAddress> = APP_DNS_SERVERS,
    private val timeoutMillis: Int = 1_500,
    private val customResolutionBudgetMillis: Long = 700L,
    private val cacheTtlMillis: Long = 120_000L,
) : Dns {
    private data class CacheEntry(
        val expiresAtMillis: Long,
        val addresses: List<InetAddress>,
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    override fun lookup(hostname: String): List<InetAddress> {
        val normalizedHost = hostname.trim().trimEnd('.').lowercase(Locale.US)
        if (normalizedHost.isBlank()) {
            throw UnknownHostException("Hostname is blank.")
        }

        val now = System.currentTimeMillis()
        cache[normalizedHost]?.takeIf { it.expiresAtMillis > now }?.let { cached ->
            return cached.addresses
        }

        var customResolutionFailure: Throwable? = null
        val resolved =
            try {
                resolveHost(
                    hostname = normalizedHost,
                    depth = 0,
                    deadlineMillis = now + customResolutionBudgetMillis,
                )
            } catch (error: Throwable) {
                customResolutionFailure = error
                emptyList()
            }

        if (resolved.isNotEmpty()) {
            cache[normalizedHost] =
                CacheEntry(
                    expiresAtMillis = now + cacheTtlMillis,
                    addresses = resolved,
                )
            return resolved
        }

        val fallbackResolved =
            runCatching { Dns.SYSTEM.lookup(normalizedHost) }
                .getOrElse { fallbackError ->
                    throw UnknownHostException(
                        "No DNS records found for $hostname"
                    )
                        .apply {
                            initCause(customResolutionFailure ?: fallbackError)
                        }
                }
                .distinctBy { it.hostAddress }
        if (fallbackResolved.isEmpty()) {
            throw UnknownHostException("No DNS records found for $hostname")
        }

        cache[normalizedHost] =
            CacheEntry(
                expiresAtMillis = now + cacheTtlMillis,
                addresses = fallbackResolved,
            )
        return fallbackResolved
    }

    private fun resolveHost(
        hostname: String,
        depth: Int,
        deadlineMillis: Long,
    ): List<InetAddress> {
        if (depth > MAX_CNAME_DEPTH) {
            throw UnknownHostException("Too many CNAME redirects for $hostname")
        }
        if (remainingTimeoutMillis(deadlineMillis) <= 0) {
            return emptyList()
        }

        val aResult = queryRecordType(hostname, DNS_TYPE_A, deadlineMillis)
        val aaaaResult = queryRecordType(hostname, DNS_TYPE_AAAA, deadlineMillis)
        val resolved =
            (aResult.addresses + aaaaResult.addresses).distinctBy { it.hostAddress }

        if (resolved.isNotEmpty()) {
            return resolved
        }

        if (aResult.nxDomain || aaaaResult.nxDomain) {
            throw UnknownHostException("Host not found: $hostname")
        }

        val canonical =
            sequenceOf(aResult.canonicalName, aaaaResult.canonicalName)
                .filterNotNull()
                .firstOrNull()
                ?.trimEnd('.')

        if (!canonical.isNullOrBlank() && !canonical.equals(hostname, ignoreCase = true)) {
            return resolveHost(
                hostname = canonical,
                depth = depth + 1,
                deadlineMillis = deadlineMillis,
            )
        }

        return emptyList()
    }

    private fun queryRecordType(
        hostname: String,
        recordType: Int,
        deadlineMillis: Long,
    ): QueryResult {
        var firstCanonicalName: String? = null
        var sawNxDomain = false

        servers.forEach { server ->
            if (remainingTimeoutMillis(deadlineMillis) <= 0) {
                return@forEach
            }
            val result =
                runCatching {
                    queryServer(
                        server = server,
                        hostname = hostname,
                        recordType = recordType,
                        deadlineMillis = deadlineMillis,
                    )
                }
                    .getOrNull()
                    ?: return@forEach

            if (result.nxDomain) {
                sawNxDomain = true
                return@forEach
            }

            if (result.addresses.isNotEmpty()) {
                return result
            }

            if (firstCanonicalName == null) {
                firstCanonicalName = result.canonicalName
            }
        }

        return QueryResult(
            addresses = emptyList(),
            canonicalName = firstCanonicalName,
            nxDomain = sawNxDomain,
        )
    }

    private fun queryServer(
        server: InetAddress,
        hostname: String,
        recordType: Int,
        deadlineMillis: Long,
    ): QueryResult {
        val transactionId = Random.nextInt(0, 0x10000)
        val query = buildDnsQuery(hostname, recordType, transactionId)
        val udpTimeout = remainingTimeoutMillis(deadlineMillis)
        if (udpTimeout <= 0) {
            return QueryResult.EMPTY
        }

        val udpResult =
            runCatching {
                queryServerUdp(
                    server = server,
                    hostname = hostname,
                    transactionId = transactionId,
                    query = query,
                    queryTimeoutMillis = udpTimeout,
                )
            }
                .getOrNull()
        if (udpResult != null &&
            (udpResult.addresses.isNotEmpty() ||
                    udpResult.canonicalName != null ||
                    udpResult.nxDomain)
        ) {
            return udpResult
        }

        val tcpTimeout = remainingTimeoutMillis(deadlineMillis)
        if (tcpTimeout <= 0) {
            return QueryResult.EMPTY
        }

        return queryServerTcp(
            server = server,
            hostname = hostname,
            transactionId = transactionId,
            query = query,
            queryTimeoutMillis = tcpTimeout,
        )
    }

    private fun queryServerUdp(
        server: InetAddress,
        hostname: String,
        transactionId: Int,
        query: ByteArray,
        queryTimeoutMillis: Int,
    ): QueryResult {
        DatagramSocket().use { socket ->
            socket.soTimeout = queryTimeoutMillis
            socket.send(DatagramPacket(query, query.size, server, DNS_PORT))

            val responseBuffer = ByteArray(2048)
            val response = DatagramPacket(responseBuffer, responseBuffer.size)
            socket.receive(response)

            return parseDnsResponse(
                hostname = hostname,
                expectedTransactionId = transactionId,
                payload = response.data.copyOf(response.length),
            )
        }
    }

    private fun queryServerTcp(
        server: InetAddress,
        hostname: String,
        transactionId: Int,
        query: ByteArray,
        queryTimeoutMillis: Int,
    ): QueryResult {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(server, DNS_PORT), queryTimeoutMillis)
            socket.soTimeout = queryTimeoutMillis

            val output = socket.getOutputStream()
            writeUnsignedShort(output, query.size)
            output.write(query)
            output.flush()

            val input = socket.getInputStream()
            val lengthPrefix = readExactly(input, 2)
            val payloadLength =
                ((lengthPrefix[0].toInt() and 0xFF) shl 8) or
                        (lengthPrefix[1].toInt() and 0xFF)
            if (payloadLength <= 0) {
                return QueryResult.EMPTY
            }
            val payload = readExactly(input, payloadLength)
            return parseDnsResponse(
                hostname = hostname,
                expectedTransactionId = transactionId,
                payload = payload,
            )
        }
    }

    private fun buildDnsQuery(hostname: String, recordType: Int, transactionId: Int): ByteArray {
        val output = ByteArrayOutputStream()
        writeUnsignedShort(output, transactionId)
        writeUnsignedShort(output, 0x0100)
        writeUnsignedShort(output, 1)
        writeUnsignedShort(output, 0)
        writeUnsignedShort(output, 0)
        writeUnsignedShort(output, 0)

        hostname.split('.').forEach { label ->
            if (label.isBlank() || label.length > 63) {
                throw UnknownHostException("Invalid hostname: $hostname")
            }
            val labelBytes = label.toByteArray(Charsets.UTF_8)
            output.write(labelBytes.size)
            output.write(labelBytes)
        }
        output.write(0)
        writeUnsignedShort(output, recordType)
        writeUnsignedShort(output, DNS_CLASS_IN)

        return output.toByteArray()
    }

    private fun parseDnsResponse(
        hostname: String,
        expectedTransactionId: Int,
        payload: ByteArray,
    ): QueryResult {
        if (payload.size < DNS_HEADER_SIZE) {
            return QueryResult.EMPTY
        }

        val transactionId = readUnsignedShort(payload, 0)
        if (transactionId != expectedTransactionId) {
            return QueryResult.EMPTY
        }

        val flags = readUnsignedShort(payload, 2)
        if ((flags and 0x8000) == 0) {
            return QueryResult.EMPTY
        }

        when (flags and 0x000F) {
            DNS_RCODE_NO_ERROR -> Unit
            DNS_RCODE_NXDOMAIN -> {
                return QueryResult(
                    addresses = emptyList(),
                    canonicalName = null,
                    nxDomain = true,
                )
            }

            else -> return QueryResult.EMPTY
        }

        val questionCount = readUnsignedShort(payload, 4)
        val answerCount = readUnsignedShort(payload, 6)
        var offset = DNS_HEADER_SIZE

        repeat(questionCount) {
            offset = skipDnsName(payload, offset)
            if (offset + 4 > payload.size) {
                return QueryResult.EMPTY
            }
            offset += 4
        }

        val addresses = mutableListOf<InetAddress>()
        var canonicalName: String? = null

        repeat(answerCount) {
            offset = skipDnsName(payload, offset)
            if (offset + 10 > payload.size) {
                return QueryResult.EMPTY
            }

            val type = readUnsignedShort(payload, offset)
            val clazz = readUnsignedShort(payload, offset + 2)
            val rdLength = readUnsignedShort(payload, offset + 8)
            offset += 10

            if (offset + rdLength > payload.size) {
                return QueryResult.EMPTY
            }

            if (clazz == DNS_CLASS_IN) {
                when (type) {
                    DNS_TYPE_A ->
                        if (rdLength == 4) {
                            addresses +=
                                InetAddress.getByAddress(
                                    hostname,
                                    payload.copyOfRange(
                                        offset,
                                        offset + 4,
                                    ),
                                )
                        }

                    DNS_TYPE_AAAA ->
                        if (rdLength == 16) {
                            addresses +=
                                InetAddress.getByAddress(
                                    hostname,
                                    payload.copyOfRange(
                                        offset,
                                        offset + 16,
                                    ),
                                )
                        }

                    DNS_TYPE_CNAME ->
                        canonicalName =
                            decodeDnsName(payload, offset).first

                    else -> Unit
                }
            }

            offset += rdLength
        }

        return QueryResult(
            addresses = addresses.distinctBy { it.hostAddress },
            canonicalName = canonicalName,
            nxDomain = false,
        )
    }

    private fun writeUnsignedShort(output: ByteArrayOutputStream, value: Int) {
        output.write((value ushr 8) and 0xFF)
        output.write(value and 0xFF)
    }

    private fun writeUnsignedShort(output: java.io.OutputStream, value: Int) {
        output.write((value ushr 8) and 0xFF)
        output.write(value and 0xFF)
    }

    private fun readUnsignedShort(payload: ByteArray, offset: Int): Int {
        if (offset + 1 >= payload.size) {
            return 0
        }
        return ((payload[offset].toInt() and 0xFF) shl 8) or
                (payload[offset + 1].toInt() and 0xFF)
    }

    private fun skipDnsName(payload: ByteArray, offset: Int): Int {
        return decodeDnsName(payload, offset).second
    }

    private fun decodeDnsName(payload: ByteArray, offset: Int): Pair<String, Int> {
        var cursor = offset
        var consumed = 0
        var jumped = false
        var jumps = 0
        val labels = mutableListOf<String>()

        while (cursor < payload.size && jumps <= MAX_NAME_JUMPS) {
            val length = payload[cursor].toInt() and 0xFF
            when {
                length == 0 -> {
                    if (!jumped) {
                        consumed += 1
                    }
                    return labels.joinToString(".") to (offset + consumed)
                }

                (length and 0xC0) == 0xC0 -> {
                    if (cursor + 1 >= payload.size) {
                        return labels.joinToString(".") to payload.size
                    }
                    val pointer =
                        ((length and 0x3F) shl 8) or
                                (payload[cursor + 1].toInt() and 0xFF)
                    if (!jumped) {
                        consumed += 2
                    }
                    cursor = pointer
                    jumped = true
                    jumps += 1
                }

                else -> {
                    val labelStart = cursor + 1
                    val labelEnd = labelStart + length
                    if (labelEnd > payload.size) {
                        return labels.joinToString(".") to payload.size
                    }
                    labels += String(payload, labelStart, length, Charsets.UTF_8)
                    cursor = labelEnd
                    if (!jumped) {
                        consumed += length + 1
                    }
                }
            }
        }

        return labels.joinToString(".") to payload.size
    }

    private fun readExactly(input: InputStream, size: Int): ByteArray {
        val buffer = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val read = input.read(buffer, offset, size - offset)
            if (read < 0) {
                throw EOFException("Unexpected EOF while reading DNS response.")
            }
            offset += read
        }
        return buffer
    }

    private fun remainingTimeoutMillis(deadlineMillis: Long): Int {
        val remaining = deadlineMillis - System.currentTimeMillis()
        if (remaining <= 0L) {
            return 0
        }
        return minOf(timeoutMillis.toLong(), remaining).toInt()
    }
}

private data class QueryResult(
    val addresses: List<InetAddress>,
    val canonicalName: String?,
    val nxDomain: Boolean,
) {
    companion object {
        val EMPTY = QueryResult(addresses = emptyList(), canonicalName = null, nxDomain = false)
    }
}

private const val DNS_PORT = 53
private const val DNS_HEADER_SIZE = 12
private const val DNS_CLASS_IN = 1
private const val DNS_TYPE_A = 1
private const val DNS_TYPE_CNAME = 5
private const val DNS_TYPE_AAAA = 28
private const val DNS_RCODE_NO_ERROR = 0
private const val DNS_RCODE_NXDOMAIN = 3
private const val MAX_CNAME_DEPTH = 5
private const val MAX_NAME_JUMPS = 16

private val APP_DNS_SERVERS =
    listOf(
        ipv4Address(1, 1, 1, 1),
        ipv4Address(1, 0, 0, 1),
        ipv4Address(8, 8, 8, 8),
        ipv4Address(8, 8, 4, 4),
    )

private fun ipv4Address(a: Int, b: Int, c: Int, d: Int): InetAddress =
    InetAddress.getByAddress(
        byteArrayOf(
            a.toByte(),
            b.toByte(),
            c.toByte(),
            d.toByte(),
        ),
    )
