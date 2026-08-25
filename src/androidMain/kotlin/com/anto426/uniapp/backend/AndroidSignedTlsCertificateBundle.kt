package com.anto426.uniapp.backend

import android.content.Context
import android.util.Log
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.X509EncodedKeySpec
import java.time.Instant
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

object AndroidAppContextHolder {
    @Volatile
    var applicationContext: Context? = null

    fun init(context: Context) {
        applicationContext = context.applicationContext
    }
}

internal data class AndroidTlsTrustMaterial(
    val sslSocketFactory: SSLSocketFactory,
    val trustManager: X509TrustManager,
)

fun startAndroidTlsCertificateBundleMonitoring() {
    AndroidSignedTlsCertificateBundle.startMonitoring()
}

internal object AndroidSignedTlsCertificateBundle {
    private const val TAG = "UniAppTlsBundle"
    private const val DEFAULT_BASE_URL =
        "https://raw.githubusercontent.com/Anto426-Project/UniappbundledTLScertificates/main/"
    private const val BASE_URL_FIELD = "UNIAPP_TLS_CERT_BUNDLE_BASE_URL"
    private const val PUBLIC_KEY_RESOURCE_NAME = "tls_bundle_signing_public_key"
    private const val SEED_BUNDLE_RESOURCE_NAME = "trusted_ca_seed_bundle"
    private const val SEED_MANIFEST_RESOURCE_NAME = "trusted_ca_seed_manifest"
    private const val MANIFEST_FILE_NAME = "trusted_ca_bundle_manifest.json"
    private const val SIGNATURE_ALGORITHM = "SHA384withECDSA"
    private const val CACHE_DIR_NAME = "tls-certificates"
    private const val CACHED_BUNDLE_FILE_NAME = "trusted_ca_bundle.pem"
    private const val CACHED_MANIFEST_FILE_NAME = "trusted_ca_bundle_manifest.json"
    private const val PREFS_NAME = "uniapp_tls_certificate_bundle"
    private const val PREF_LAST_REFRESH_ATTEMPT = "last_refresh_attempt_millis"
    private const val PREF_LAST_REFRESH_SUCCESS = "last_refresh_success_millis"
    private const val MIN_REFRESH_INTERVAL_MILLIS = 6L * 60L * 60L * 1000L
    private val monitorRunning = AtomicBoolean(false)
    private val packagedSeedRejected = AtomicBoolean(false)
    private val missingValidBundleLogged = AtomicBoolean(false)
    private val cacheGeneration = AtomicLong(0L)
    private val refreshAttemptLock = Any()

    fun startMonitoring() {
        val context = AndroidAppContextHolder.applicationContext ?: return
        startMonitoring(context.applicationContext, force = false)
    }

    fun createTrustMaterial(): AndroidTlsTrustMaterial {
        val context = AndroidAppContextHolder.applicationContext
            ?: run {
                logE(TAG, "Android context unavailable; backend TLS will fail closed.", null)
                return emptyTrustMaterial()
            }
        startMonitoring(context.applicationContext, force = false)
        val trustManager = RuntimeSignedBundleTrustManager(context.applicationContext)
        return AndroidTlsTrustMaterial(
            sslSocketFactory = sslSocketFactoryFor(trustManager),
            trustManager = trustManager,
        )
    }

    private class RuntimeSignedBundleTrustManager(
        private val context: Context,
    ) : X509TrustManager {
        @Volatile
        private var loadedTrustManager: LoadedTrustManager? = null

        override fun checkClientTrusted(
            chain: Array<out X509Certificate>?,
            authType: String?,
        ) = Unit

        override fun checkServerTrusted(
            chain: Array<out X509Certificate>?,
            authType: String?,
        ) {
            val delegate =
                currentTrustManager()
                    ?: throw CertificateException("No valid signed UniApp TLS bundle is available.")
            delegate.checkServerTrusted(chain, authType)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> =
            loadedTrustManager
                ?.takeIf { it.isFresh(cacheGeneration.get()) }
                ?.trustManager
                ?.acceptedIssuers
                ?: emptyArray()

        private fun currentTrustManager(): X509TrustManager? {
            loadedTrustManager
                ?.takeIf { it.isFresh(cacheGeneration.get()) }
                ?.let { return it.trustManager }

            synchronized(this) {
                loadedTrustManager
                    ?.takeIf { it.isFresh(cacheGeneration.get()) }
                    ?.let { return it.trustManager }

                val refreshed = loadSignedTrustManager(context)
                loadedTrustManager = refreshed
                return refreshed?.trustManager
            }
        }
    }

    private data class LoadedTrustManager(
        val trustManager: X509TrustManager,
        val expiresAt: Instant,
        val cacheGeneration: Long,
    ) {
        fun isFresh(currentCacheGeneration: Long): Boolean =
            expiresAt.isAfter(Instant.now()) && cacheGeneration == currentCacheGeneration
    }

    private fun loadSignedTrustManager(context: Context): LoadedTrustManager? {
        val signedBundle =
            loadCachedBundleIfValid(context)
                ?: loadBundledSeedIfValid(context, persistToCache = true)
                ?: fetchAndCacheSignedBundleIfDue(context)

        if (signedBundle == null) {
            if (missingValidBundleLogged.compareAndSet(false, true)) {
                logE(TAG, "No valid signed TLS certificate bundle available; backend TLS will fail closed.")
            }
            return null
        }

        return runCatching {
            LoadedTrustManager(
                trustManager = trustManagerFromPem(signedBundle.bundleText),
                expiresAt = signedBundle.expiresAt,
                cacheGeneration = cacheGeneration.get(),
            )
        }
            .getOrElse { error ->
                logE(TAG, "Failed to build TLS trust store from signed bundle.", error)
                null
            }
    }

    private fun loadCachedBundleIfValid(context: Context): SignedBundle? {
        val cacheDir = cacheDir(context)
        val manifestFile = File(cacheDir, CACHED_MANIFEST_FILE_NAME)
        val bundleFile = File(cacheDir, CACHED_BUNDLE_FILE_NAME)
        if (!manifestFile.isFile || !bundleFile.isFile) {
            return null
        }

        val manifestText = manifestFile.readText(Charsets.UTF_8)
        val bundleText = bundleFile.readText(Charsets.UTF_8)
        val manifest = parseManifest(manifestText) ?: return null
        if (!isManifestTrusted(context, manifest, bundleText)) {
            return null
        }
        return SignedBundle(bundleText = bundleText, expiresAt = manifest.expiresInstant())
    }

    private fun loadBundledSeedIfValid(
        context: Context,
        persistToCache: Boolean,
    ): SignedBundle? {
        if (packagedSeedRejected.get()) {
            return null
        }
        val manifestText =
            readRawResourceText(context, SEED_MANIFEST_RESOURCE_NAME)
                ?: return null
        val bundleText =
            readRawResourceText(context, SEED_BUNDLE_RESOURCE_NAME)
                ?: return null
        val manifest = parseManifest(manifestText) ?: return null
        if (!isManifestTrusted(context, manifest, bundleText)) {
            if (packagedSeedRejected.compareAndSet(false, true)) {
                logE(TAG, "Rejected packaged TLS seed bundle: invalid signature, hash, or expiry.")
            }
            return null
        }
        if (persistToCache) {
            writeBundleCache(context, manifestText, bundleText)
        }
        return SignedBundle(bundleText = bundleText, expiresAt = manifest.expiresInstant())
    }

    private fun fetchAndCacheSignedBundle(context: Context): SignedBundle? {
        val baseUrl = tlsBundleBaseUrl()
        val manifestText =
            fetchText(joinUrl(baseUrl, MANIFEST_FILE_NAME))
                ?: return null
        val manifest = parseManifest(manifestText) ?: return null

        if (!isManifestSignatureValid(context, manifest)) {
            logE(TAG, "Rejected remote TLS bundle manifest: invalid signature.")
            return null
        }
        if (manifest.isExpired()) {
            logE(TAG, "Rejected remote TLS bundle manifest: expired.")
            return null
        }

        val bundleUrl = joinUrl(baseUrl, manifest.safeBundlePath() ?: return null)
        val bundleText = fetchText(bundleUrl) ?: return null
        if (!manifest.hasBundleHash(bundleText)) {
            logE(TAG, "Rejected remote TLS bundle: hash mismatch.")
            return null
        }

        writeBundleCache(context, manifestText, bundleText)
        markRefreshSuccess(context)
        return SignedBundle(bundleText = bundleText, expiresAt = manifest.expiresInstant())
    }

    private fun fetchAndCacheSignedBundleIfDue(
        context: Context,
        force: Boolean = false,
    ): SignedBundle? {
        synchronized(refreshAttemptLock) {
            if (!force && !shouldAttemptRefresh(context)) {
                return null
            }
            markRefreshAttempt(context)
        }
        return fetchAndCacheSignedBundle(context)
    }

    private fun startMonitoring(context: Context, force: Boolean) {
        if (!force && !shouldAttemptRefresh(context)) {
            return
        }
        if (!monitorRunning.compareAndSet(false, true)) {
            return
        }
        Thread(
            {
                try {
                    if (loadCachedBundleIfValid(context) == null) {
                        loadBundledSeedIfValid(context, persistToCache = true)
                    }
                    fetchAndCacheSignedBundleIfDue(context, force = true)
                } catch (error: Throwable) {
                    logW(TAG, "TLS bundle background refresh failed.", error)
                } finally {
                    monitorRunning.set(false)
                }
            },
            "UniAppTlsBundleRefresh",
        ).apply {
            isDaemon = true
            start()
        }
    }

    private fun shouldAttemptRefresh(context: Context): Boolean {
        val lastAttempt =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(PREF_LAST_REFRESH_ATTEMPT, 0L)
        return System.currentTimeMillis() - lastAttempt >= MIN_REFRESH_INTERVAL_MILLIS
    }

    private fun markRefreshAttempt(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(PREF_LAST_REFRESH_ATTEMPT, System.currentTimeMillis())
            .apply()
    }

    private fun markRefreshSuccess(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(PREF_LAST_REFRESH_SUCCESS, System.currentTimeMillis())
            .apply()
    }

    private fun writeBundleCache(
        context: Context,
        manifestText: String,
        bundleText: String,
    ) {
        val cacheDir = cacheDir(context)
        File(cacheDir, CACHED_MANIFEST_FILE_NAME).writeText(manifestText, Charsets.UTF_8)
        File(cacheDir, CACHED_BUNDLE_FILE_NAME).writeText(bundleText, Charsets.UTF_8)
        missingValidBundleLogged.set(false)
        packagedSeedRejected.set(false)
        cacheGeneration.incrementAndGet()
    }

    private fun isManifestTrusted(
        context: Context,
        manifest: SignedTlsBundleManifest,
        bundleText: String,
    ): Boolean {
        if (!isManifestSignatureValid(context, manifest)) {
            return false
        }
        if (manifest.isExpired()) {
            return false
        }
        return manifest.hasBundleHash(bundleText)
    }

    private fun isManifestSignatureValid(
        context: Context,
        manifest: SignedTlsBundleManifest,
    ): Boolean {
        if (manifest.schemaVersion != 1) {
            return false
        }
        if (manifest.certificateCount <= 0) {
            return false
        }
        if (manifest.signatureAlgorithm != SIGNATURE_ALGORITHM) {
            return false
        }

        val publicKey = loadSigningPublicKey(context) ?: return false
        val signatureBytes =
            runCatching { Base64.getDecoder().decode(manifest.signature) }
                .getOrNull()
                ?: return false

        return runCatching {
            Signature.getInstance(SIGNATURE_ALGORITHM).run {
                initVerify(publicKey)
                update(manifest.canonicalPayload().toByteArray(StandardCharsets.UTF_8))
                verify(signatureBytes)
            }
        }.getOrDefault(false)
    }

    private fun loadSigningPublicKey(context: Context): PublicKey? {
        val pem = readRawResourceText(context, PUBLIC_KEY_RESOURCE_NAME)
        if (pem == null) {
            logE(TAG, "TLS bundle signing public key resource is missing.")
            return null
        }
        val encoded =
            pem.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("-----") }
                .joinToString(separator = "")
        val bytes =
            runCatching { Base64.getDecoder().decode(encoded) }
                .getOrNull()
                ?: return null
        return runCatching {
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
        }.getOrNull()
    }

    private data class SignedBundle(
        val bundleText: String,
        val expiresAt: Instant,
    )

    private fun trustManagerFromPem(pem: String): X509TrustManager {
        val certificateFactory = CertificateFactory.getInstance("X.509")
        val certificates =
            CERTIFICATE_PATTERN.findAll(pem)
                .map { match ->
                    certificateFactory.generateCertificate(
                        ByteArrayInputStream(match.value.toByteArray(StandardCharsets.UTF_8)),
                    ) as X509Certificate
                }
                .toList()
        if (certificates.isEmpty()) {
            throw CertificateException("Signed UniApp TLS bundle has no certificates.")
        }

        val keyStore =
            KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                certificates.forEachIndexed { index, certificate ->
                    setCertificateEntry("uniapp-tls-$index", certificate)
                }
            }
        val trustManager = trustManagerFor(keyStore)
        return trustManager
    }

    private fun emptyTrustMaterial(): AndroidTlsTrustMaterial {
        val keyStore =
            KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
            }
        val trustManager = trustManagerFor(keyStore)
        return AndroidTlsTrustMaterial(
            sslSocketFactory = sslSocketFactoryFor(trustManager),
            trustManager = trustManager,
        )
    }

    private fun trustManagerFor(keyStore: KeyStore): X509TrustManager {
        val factory =
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(keyStore)
            }
        return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private fun sslSocketFactoryFor(trustManager: X509TrustManager): SSLSocketFactory {
        val sslContext =
            SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
            }
        return sslContext.socketFactory
    }

    private fun fetchText(url: String): String? {
        val request = Request.Builder().url(url).get().build()
        return runCatching {
            signatureOnlyDownloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    logE(TAG, "Failed to download TLS bundle asset: HTTP ${response.code}")
                    return null
                }
                response.body.string()
            }
        }
            .onFailure { error ->
                logE(TAG, "Failed to download TLS bundle asset.", error)
            }
            .getOrNull()
    }

    private fun parseManifest(text: String): SignedTlsBundleManifest? {
        return runCatching {
            val json = JSONObject(text)
            val hostsJson = json.optJSONArray("hosts")
            val hosts =
                if (hostsJson == null) {
                    emptyList()
                } else {
                    List(hostsJson.length()) { index -> hostsJson.getString(index) }
                }
            SignedTlsBundleManifest(
                schemaVersion = json.getInt("schemaVersion"),
                bundlePath = json.getString("bundlePath"),
                metadataPath = json.getString("metadataPath"),
                bundleSha256 = json.getString("bundleSha256"),
                metadataSha256 = json.getString("metadataSha256"),
                certificateCount = json.getInt("certificateCount"),
                generatedAt = json.getString("generatedAt"),
                expiresAt = json.getString("expiresAt"),
                keyId = json.getString("keyId"),
                signatureAlgorithm = json.getString("signatureAlgorithm"),
                hosts = hosts,
                signature = json.getString("signature"),
            )
        }
            .onFailure { error -> logE(TAG, "Invalid TLS bundle manifest.", error) }
            .getOrNull()
    }

    private fun cacheDir(context: Context): File =
        File(context.noBackupFilesDir, CACHE_DIR_NAME).apply {
            mkdirs()
        }

    private fun tlsBundleBaseUrl(): String =
        (readBuildConfigString(BASE_URL_FIELD) ?: DEFAULT_BASE_URL)
            .trim()
            .ifBlank { DEFAULT_BASE_URL }
            .let { url -> if (url.endsWith("/")) url else "$url/" }

    private fun readBuildConfigString(fieldName: String): String? {
        val candidates =
            listOf(
                "com.anto426.uniapp.BuildConfig",
                "com.anto426.uniapp.android.BuildConfig",
            )
        for (className in candidates) {
            val value =
                runCatching {
                    val clazz = Class.forName(className)
                    val field = clazz.getField(fieldName)
                    field.get(null) as? String
                }
                    .getOrNull()
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
            if (value != null) {
                return value
            }
        }
        return null
    }

    private fun readRawResourceText(context: Context, resourceName: String): String? {
        val resourceId =
            context.resources.getIdentifier(
                resourceName,
                "raw",
                context.packageName,
            )
        if (resourceId == 0) {
            return null
        }
        return context.resources.openRawResource(resourceId).bufferedReader().use { reader ->
            reader.readText()
        }
    }

    private fun joinUrl(baseUrl: String, path: String): String =
        baseUrl + path.trimStart('/')

    private val signatureOnlyDownloadClient: OkHttpClient by lazy {
        val trustManager = TrustEverythingManager
        val sslContext =
            SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
            }
        OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(HostnameVerifier { _, _ -> true })
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private object TrustEverythingManager : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private data class SignedTlsBundleManifest(
        val schemaVersion: Int,
        val bundlePath: String,
        val metadataPath: String,
        val bundleSha256: String,
        val metadataSha256: String,
        val certificateCount: Int,
        val generatedAt: String,
        val expiresAt: String,
        val keyId: String,
        val signatureAlgorithm: String,
        val hosts: List<String>,
        val signature: String,
    ) {
        fun canonicalPayload(): String =
            buildString {
                append("UniApp TLS certificate bundle manifest v1\n")
                append("schemaVersion=$schemaVersion\n")
                append("bundlePath=$bundlePath\n")
                append("metadataPath=$metadataPath\n")
                append("bundleSha256=$bundleSha256\n")
                append("metadataSha256=$metadataSha256\n")
                append("certificateCount=$certificateCount\n")
                append("generatedAt=$generatedAt\n")
                append("expiresAt=$expiresAt\n")
                append("keyId=$keyId\n")
                append("signatureAlgorithm=$signatureAlgorithm\n")
                append("hosts=${hosts.joinToString(",")}\n")
            }

        fun isExpired(): Boolean =
            runCatching { !expiresInstant().isAfter(Instant.now()) }
                .getOrDefault(true)

        fun expiresInstant(): Instant = Instant.parse(expiresAt)

        fun hasBundleHash(bundleText: String): Boolean =
            bundleSha256.equals(sha256Hex(bundleText), ignoreCase = true)

        fun safeBundlePath(): String? {
            val candidate = bundlePath.trim()
            if (candidate.isBlank() || candidate.startsWith("/") || candidate.contains("..")) {
                return null
            }
            if (!SAFE_REMOTE_PATH.matches(candidate)) {
                return null
            }
            return candidate
        }
    }

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(StandardCharsets.UTF_8))
            .joinToString(separator = "") { byte ->
                "%02x".format(Locale.US, byte.toInt() and 0xFF)
            }

    private val CERTIFICATE_PATTERN =
        Regex(
            "-----BEGIN CERTIFICATE-----\\s+.*?-----END CERTIFICATE-----",
            RegexOption.DOT_MATCHES_ALL,
        )
    private val SAFE_REMOTE_PATH = Regex("[A-Za-z0-9._/-]+")

    private fun logE(tag: String, message: String, throwable: Throwable? = null) {
        try {
            if (throwable != null) {
                Log.e(tag, message, throwable)
            } else {
                Log.e(tag, message)
            }
        } catch (e: Throwable) {
            if (throwable != null) {
                println("[$tag] ERROR: $message - ${throwable.message}")
                throwable.printStackTrace()
            } else {
                println("[$tag] ERROR: $message")
            }
        }
    }

    private fun logW(tag: String, message: String, throwable: Throwable? = null) {
        try {
            if (throwable != null) {
                Log.w(tag, message, throwable)
            } else {
                Log.w(tag, message)
            }
        } catch (e: Throwable) {
            if (throwable != null) {
                println("[$tag] WARN: $message - ${throwable.message}")
                throwable.printStackTrace()
            } else {
                println("[$tag] WARN: $message")
            }
        }
    }
}
