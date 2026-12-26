package com.ipdial.data.teletalk

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/**
 * Provides TLS compatibility and missing intermediate CA resolution for `teletalk.com.bd`.
 *
 * Teletalk's server serves only its leaf certificate without sending its intermediate CA
 * (`Sectigo Public Server Authentication CA DV R36`), causing Android's default Conscrypt
 * TrustManager to fail with `CertPathValidatorException: Trust anchor for certification path not found`.
 *
 * This helper completes the chain using bundled Sectigo intermediate / USERTrust cross-signed
 * certificates (plus dynamic AIA `CA Issuers` fallback) and delegates full cryptographic,
 * validity, and root-anchor verification to the platform's default [X509TrustManager].
 */
object TeletalkTlsSupport {

    private val SECTIGO_DV_R36_PEM = """
        -----BEGIN CERTIFICATE-----
        MIIGTDCCBDSgAwIBAgIQOXpmzCdWNi4NqofKbqvjsTANBgkqhkiG9w0BAQwFADBf
        MQswCQYDVQQGEwJHQjEYMBYGA1UEChMPU2VjdGlnbyBMaW1pdGVkMTYwNAYDVQQD
        Ey1TZWN0aWdvIFB1YmxpYyBTZXJ2ZXIgQXV0aGVudGljYXRpb24gUm9vdCBSNDYw
        HhcNMjEwMzIyMDAwMDAwWhcNMzYwMzIxMjM1OTU5WjBgMQswCQYDVQQGEwJHQjEY
        MBYGA1UEChMPU2VjdGlnbyBMaW1pdGVkMTcwNQYDVQQDEy5TZWN0aWdvIFB1Ymxp
        YyBTZXJ2ZXIgQXV0aGVudGljYXRpb24gQ0EgRFYgUjM2MIIBojANBgkqhkiG9w0B
        AQEFAAOCAY8AMIIBigKCAYEAljZf2HIz7+SPUPQCQObZYcrxLTHYdf1ZtMRe7Ye
        qRPSwygz16qJ9cAWtWNTcuICc++p8Dct7zNGxCpqmEtqifO7NvuB5dEVexXn9RF
        FH12Hm+NtPRQgXIFjx6MSJcNWuVO3XGE57L1mHlcQYj+g4hny90aFh2SCZCDEVk
        AjaEMMfYPKuCjHuuF+bzHFb/9gV8P9+ekcHENF2nR1efGWSKwnfG5RawlkaQDpR
        tZTmM64TIsv/r7cyFO4nSjs1jLdXYdz5q3a4L0NoabZfbdxVb+CUEHfB0bpulZQ
        tH1Rv38e/lIdP7OTTIlZh6OYL6NhxP8So0/sht/4J9mqIGxRFc0/pC8suja+wcI
        Una0HBpXKfXTKpzgis+zmXDL06ASJf5E4A2/m+Hp6b84sfPAwQ766rI65mh50S0
        Di9E3Pn2WcaJc+PILsBmYpgtmgWTR9eV9otfKRUBfzHUHcVgarub/XluEpRlTtZ
        udU5xbFNxx/DgMrXLUAPaI60fZ6wA+PTAgMBAAGjggGBMIIBfTAfBgNVHSMEGDAW
        gBRWc1hklfmSGrASKgRieaFAFYghSTAdBgNVHQ4EFgQUaMASFhgOr872h6YyV6NG
        UV3LBycwDgYDVR0PAQH/BAQDAgGGMBIGA1UdEwEB/wQIMAYBAf8CAQAwHQYDVR0l
        BBYwFAYIKwYBBQUHAwEGCCsGAQUFBwMCMBsGA1UdIAQUMBIwBgYEVR0gADAIBgZn
        gQwBAgEwVAYDVR0fBE0wSzBJoEegRYZDaHR0cDovL2NybC5zZWN0aWdvLmNvbS9T
        ZWN0aWdvUHVibGljU2VydmVyQXV0aGVudGljYXRpb25Sb290UjQ2LmNybDCBhAYI
        KwYBBQUHAQEEeDB2ME8GCCsGAQUFBzAChkNodHRwOi8vY3J0LnNlY3RpZ28uY29t
        L1NlY3RpZ29QdWJsaWNTZXJ2ZXJBdXRoZW50aWNhdGlvblJvb3RSNDYucDdjMCMG
        CCsGAQUFBzABhhdodHRwOi8vb2NzcC5zZWN0aWdvLmNvbTANBgkqhkiG9w0BAQwF
        AAOCAgEAYtOC9Fy+TqECFw40IospI92kLGgoSZGPOSQXMBqmsGWZUQ7rux7cj1d
        u6d9rD6C8ze1B2eQjkrGkIL/OF1s7vSmgYVafsRoZd/IHUrkoQvX8FZwUsmPu7a
        mgBfaY3g+dq1x0jNGKb6I6Bzdl6LgMD9qxp+3i7GQOnd9J8LFSietY6Z4jUBzVo
        Ooz8iAU84OFh2HhAuiPw1ai0VnY38RTI+8kepGWVfGxfBWzwH9uIjeooIeaosVF
        vE8cmYUB4TSH5dUyD0jHct2+8ceKEtIoFU/FfHq/mDaVnvcDCZXtIgitdMFQdMZ
        aVehmObyhRdDD4NQCs0gaI9AAgFj4L9QtkARzhQLNyRf87Kln+YU0lgCGr9HLg3
        rGO8q+Y4ppLsOdunQZ6ZxPNGIfOApbPVf5hCe58EZwiWdHIMn9lPP6+F404y8NN
        ugbQixBber+x536WrZhFZLjEkhp7fFXf9r32rNPfb74X/U90Bdy4lzp3+X1ukh1
        BuMxA/EEhDoTOS3l7ABvc7BYSQubQ2490OcdkIzUh3ZwDrakMVrbaTxUM2p24N6
        dB+ns2zptWCva6jzWr8IWKIMxzxLPv5Kt3ePKcUdvkBU/smqujSczTzzSjIoR5Q
        qQA6lN1ZRSnuHIWCvhJEltkYnTAH41QJ6SAWO66GrrUESwN/cgZzL4JLEqz1Y=
        -----END CERTIFICATE-----
    """.trimIndent()

    private val SECTIGO_ROOT_R46_CROSS_USERTRUST_PEM = """
        -----BEGIN CERTIFICATE-----
        MIIGlTCCBH2gAwIBAgIRANJ/u8HeNZ5SFq1hSVhgmcQwDQYJKoZIhvcNAQEMBQAw
        gYgxCzAJBgNVBAYTAlVTMRMwEQYDVQQIEwpOZXcgSmVyc2V5MRQwEgYDVQQHEwtK
        ZXJzZXkgQ2l0eTEeMBwGA1UEChMVVGhlIFVTRVJUUlVTVCBOZXR3b3JrMS4wLAYD
        VQQDEyVVU0VSVHJ1c3QgUlNBIENlcnRpZmljYXRpb24gQXV0aG9yaXR5MB4XDTIx
        MDMyMjAwMDAwMFoXDTM4MDExODIzNTk1OVowXzELMAkGA1UEBhMCR0IxGDAWBgNV
        BAoTD1NlY3RpZ28gTGltaXRlZDE2MDQGA1UEAxMtU2VjdGlnbyBQdWJsaWMgU2Vy
        dmVyIEF1dGhlbnRpY2F0aW9uIFJvb3QgUjQ2MIICIjANBgkqhkiG9w0BAQEFAAOC
        Ag8AMIICCgKCAgEAk77VNlJ12AEjoBxHQknuY7a3If3EldVIKyZ8FFMQ2nn9K7ct
        pNQs+uoy3UnCub0PSD17WphUr55dMXRPB/xQId2kz2hPGxJjbSWZTCqZ80gwYfq
        BfB6nCErcPiscHxhMcao1jK34bug7StnllALWiYQTqm3ITzPMUJY3kjPcX4jnn1
        TZSPCYQ9Zm/Z8XOEPFAVEL1+MjDxRdWxTnS77d9MjaAzfR1jmhIVEwg7Bt1zBOll
        uR8HAkq79FgWRDDb0hOi886Z4NyyC1QifM2m+b7mQwkDnNk2WBITG1I1AzNyLjOO
        34MTDMRf5i+dFdMnlCh99qzFYZQE3Oqrv5tXZJlPEn+JGlg+UGs2MOgNzgElWAp
        jtmtDmHLcjw0NEU6eQNTQ72XVdyxTscR1ad4tX7gWGMzE2AkDRbt9cUddzYBEifw
        MEoiLTpHMqnsfFWt3tJTFnlIBWohAIp+jiUaZpJBo/NH3kUFxIMg3reH7GX7vmXe
        CikyESS6X0mBaZYcpt5E9gRX67FOGI0aLKGMI74kGGeMmz1BzbNokxu7Io27fLmm
        RVEcMN8vJw5wLTha/eDJSNX2RKA5UnwdQ/vjescm1QotCE8/HwK/+97a3X/ix2g
        GQWr+vgrgULoOLq7+6r9PeDzyt9Ol5cp7fMYVumllqy9w5CYsuD5otSmR0N8bc8
        CAwEAAaOCASAwggEcMB8GA1UdIwQYMBaAFFN5v1qqK0rPVIDh2JvAnfKyA2bLMB0G
        A1UdDgQWBBRWc1hklfmSGrASKgRieaFAFYghSTAOBgNVHQ8BAf8EBAMCAYYwDwYD
        VR0TAQH/BAUwAwEB/zAdBgNVHSUEFjAUBggrBgEFBQcDAQYIKwYBBQUHAwIwEQYD
        VR0gBAowCDAGBgRVHSAAMFAGA1UdHwRJMEcwRaBDoEGGP2h0dHA6Ly9jcmwudXNl
        cnRydXN0LmNvbS9VU0VSVHJ1c3RSU0FDZXJ0aWZpY2F0aW9uQXV0aG9yaXR5LmNy
        bDA1BggrBgEFBQcBAQQpMCcwJQYIKwYBBQUHMAGGGWh0dHA6Ly9vY3NwLnVzZXJ0
        cnVzdC5jb20wDQYJKoZIhvcNAQEMBQADggIBADpvBIlq7bMU0cFDT/9P9+BsgCkR
        gQs0S6Bf7vJSlWMHwby0VGvxCS0hrbi0K2BINZbEbsVsgpQq04431yyoVn3Hldo
        rgq24RldRDOOipEZDTFB9wC9HYt1thHF00XeG2C8KC1plwoEzKAIhPvefI/C3cT
        0CfTXJuFjUbKIgSwjNjw6YHtLgoy/hd5+JLUlLco/gzFX/qWbT7tEquOMYpsNKW
        Zj8TLqPq6zMiG4Na6feEZte6YPXGrMWlTWN341vDedc+yxQqSug79HJUQcOZs7K
        yDWztmaeQxsPE49UV/8XwrfZtZaYyrs4FpD94Z4Q8dzXGL8+qEJjxgcza7W6PRO
        aClubavd1VKPm8+aCW77u7SxpR2TFGL6kPdxsKyFijpcunR5V79sUyROfNdzjrA
        cFWZXK8sbb9FlnwuVG677JLv+ZVTX5AxLvW5OB4zt5uS+zB62wJ/Wv+jXGAttSA
        cJec4iFgCWHRvdi/jJoSzRLa3nEzx6pFIzclSCnh0u1xCeLcUBypSiPga8W+6Pk
        uoyQq8U9qs9EoxG5NvrvlyshwUS9yvcZRGw7Ljlx4jJH/BhIPR8kIBCQj1vna9T
        ziZOrw1Of8hDUbHKFG9Pm8Dp2vbjz/2JH39qvxshPKVllGfq+5klPm7yZRUYTiC
        MAbqwNdL/nsqF2Rnnyp58XRStJ
        -----END CERTIFICATE-----
    """.trimIndent()

    private val aiaCache = ConcurrentHashMap<String, List<X509Certificate>>()

    private val bundledIntermediates: List<X509Certificate> by lazy {
        val cf = CertificateFactory.getInstance("X.509")
        listOf(SECTIGO_DV_R36_PEM, SECTIGO_ROOT_R46_CROSS_USERTRUST_PEM).mapNotNull { pem ->
            runCatching {
                cf.generateCertificate(ByteArrayInputStream(pem.toByteArray(Charsets.UTF_8))) as X509Certificate
            }.getOrNull()
        }
    }

    private val platformTrustManager: X509TrustManager by lazy {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    internal val trustManager: X509ExtendedTrustManager by lazy {
        val delegate = platformTrustManager
        object : X509ExtendedTrustManager() {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
                delegate.checkClientTrusted(chain, authType)
            }

            override fun checkClientTrusted(
                chain: Array<out X509Certificate>,
                authType: String,
                socket: Socket
            ) {
                if (delegate is X509ExtendedTrustManager) {
                    delegate.checkClientTrusted(chain, authType, socket)
                } else {
                    delegate.checkClientTrusted(chain, authType)
                }
            }

            override fun checkClientTrusted(
                chain: Array<out X509Certificate>,
                authType: String,
                engine: SSLEngine
            ) {
                if (delegate is X509ExtendedTrustManager) {
                    delegate.checkClientTrusted(chain, authType, engine)
                } else {
                    delegate.checkClientTrusted(chain, authType)
                }
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
                validateWithFallback(chain) { effectiveChain ->
                    delegate.checkServerTrusted(effectiveChain, authType)
                }
            }

            override fun checkServerTrusted(
                chain: Array<out X509Certificate>,
                authType: String,
                socket: Socket
            ) {
                validateWithFallback(chain) { effectiveChain ->
                    if (delegate is X509ExtendedTrustManager) {
                        delegate.checkServerTrusted(effectiveChain, authType, socket)
                    } else {
                        delegate.checkServerTrusted(effectiveChain, authType)
                    }
                }
            }

            override fun checkServerTrusted(
                chain: Array<out X509Certificate>,
                authType: String,
                engine: SSLEngine
            ) {
                validateWithFallback(chain) { effectiveChain ->
                    if (delegate is X509ExtendedTrustManager) {
                        delegate.checkServerTrusted(effectiveChain, authType, engine)
                    } else {
                        delegate.checkServerTrusted(effectiveChain, authType)
                    }
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers
        }
    }

    val sslSocketFactory: SSLSocketFactory by lazy {
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf(trustManager), null)
        val delegate = sslContext.socketFactory
        object : SSLSocketFactory() {
            override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
            override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

            @Throws(IOException::class)
            override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
                enableTlsCompat(delegate.createSocket(s, host, port, autoClose))

            @Throws(IOException::class)
            override fun createSocket(host: String, port: Int): Socket =
                enableTlsCompat(delegate.createSocket(host, port))

            @Throws(IOException::class)
            override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
                enableTlsCompat(delegate.createSocket(host, port, localHost, localPort))

            @Throws(IOException::class)
            override fun createSocket(host: InetAddress, port: Int): Socket =
                enableTlsCompat(delegate.createSocket(host, port))

            @Throws(IOException::class)
            override fun createSocket(
                address: InetAddress,
                port: Int,
                localAddress: InetAddress,
                localPort: Int
            ): Socket = enableTlsCompat(delegate.createSocket(address, port, localAddress, localPort))

            private fun enableTlsCompat(socket: Socket): Socket {
                if (socket is SSLSocket) {
                    val modernProtocols = socket.supportedProtocols.filter {
                        it.equals("TLSv1.3", ignoreCase = true) ||
                            it.equals("TLSv1.2", ignoreCase = true)
                    }
                    if (modernProtocols.isNotEmpty()) {
                        socket.enabledProtocols = modernProtocols.toTypedArray()
                    }
                    val safeCiphers = filterStrongCipherSuites(socket.supportedCipherSuites)
                    if (safeCiphers.isNotEmpty()) {
                        socket.enabledCipherSuites = safeCiphers
                    }
                }
                return socket
            }
        }
    }

    private inline fun validateWithFallback(
        chain: Array<out X509Certificate>,
        validator: (Array<X509Certificate>) -> Unit
    ) {
        val original = chain.map { it }.toTypedArray()
        try {
            validator(original)
            return
        } catch (initialError: CertificateException) {
            val bundledChain = augmentChain(original, allowNetworkAia = false)
            if (bundledChain.size > original.size) {
                try {
                    validator(bundledChain)
                    return
                } catch (_: CertificateException) {
                    // Fall through to dynamic AIA fetch if needed
                }
            }

            val aiaChain = augmentChain(original, allowNetworkAia = true)
            if (aiaChain.size > original.size) {
                validator(aiaChain)
                return
            }

            throw initialError
        }
    }

    internal fun augmentChain(
        chain: Array<out X509Certificate>,
        allowNetworkAia: Boolean = false
    ): Array<X509Certificate> {
        if (chain.isEmpty()) return emptyArray()
        val result = ArrayList<X509Certificate>(chain.size + 4)
        val seenEncoded = HashSet<String>()

        fun addIfNew(cert: X509Certificate): Boolean {
            val key = cert.serialNumber.toString() + "|" + cert.subjectX500Principal.name
            if (seenEncoded.add(key)) {
                result.add(cert)
                return true
            }
            return false
        }

        chain.forEach { addIfNew(it) }

        var tail = result.last()
        for (depth in 0 until 4) {
            if (tail.subjectX500Principal == tail.issuerX500Principal) break

            val bundledIssuer = bundledIntermediates.firstOrNull { candidate ->
                candidate.subjectX500Principal == tail.issuerX500Principal
            }
            if (bundledIssuer != null && addIfNew(bundledIssuer)) {
                tail = bundledIssuer
                continue
            }

            if (!allowNetworkAia) break

            val fetched = fetchAiaIssuers(tail)
            val matching = fetched.firstOrNull { candidate ->
                candidate.subjectX500Principal == tail.issuerX500Principal
            } ?: fetched.firstOrNull()
            if (matching != null && addIfNew(matching)) {
                fetched.forEach { if (it !== matching) addIfNew(it) }
                tail = result.last()
                continue
            }
            break
        }

        return result.toTypedArray()
    }

    internal fun filterStrongCipherSuites(supported: Array<String>): Array<String> {
        val weakTokens = listOf("NULL", "EXPORT", "ANON", "RC4", "DES", "MD5", "ADH", "AECDH", "PSK", "SRP", "SSL_")
        return supported.filter { suite ->
            val upper = suite.uppercase()
            weakTokens.none { upper.contains(it) }
        }.toTypedArray()
    }

    internal fun readBytesUpTo(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val buffer = ByteArray(4096)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun fetchAiaBytes(startUrl: String, maxBytes: Int = 64 * 1024, maxRedirects: Int = 2): ByteArray? {
        var currentUrl = startUrl
        repeat(maxRedirects + 1) {
            val parsed = runCatching { URL(currentUrl) }.getOrNull() ?: return null
            if (parsed.protocol != "https" && parsed.protocol != "http") return null
            val conn = (parsed.openConnection() as? HttpURLConnection) ?: return null
            conn.connectTimeout = 5_000
            conn.readTimeout = 5_000
            conn.instanceFollowRedirects = false
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")?.trim().orEmpty()
                    if (location.isEmpty()) return null
                    currentUrl = runCatching { URL(parsed, location).toString() }.getOrNull() ?: return null
                    return@repeat
                }
                return if (code in 200..299) {
                    val contentLength = conn.contentLengthLong
                    if (contentLength > maxBytes) return null
                    conn.inputStream.use { readBytesUpTo(it, maxBytes) }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun fetchAiaIssuers(cert: X509Certificate): List<X509Certificate> {
        val uris = extractAiaUrls(cert).take(3)
        if (uris.isEmpty()) return emptyList()
        val found = ArrayList<X509Certificate>()
        val cf = CertificateFactory.getInstance("X.509")
        for (uri in uris) {
            val cached = aiaCache[uri]
            if (cached != null) {
                found.addAll(cached)
                continue
            }
            val loaded = runCatching {
                val bytes = fetchAiaBytes(uri) ?: return@runCatching emptyList()
                cf.generateCertificates(ByteArrayInputStream(bytes))
                    .filterIsInstance<X509Certificate>()
            }.getOrNull().orEmpty()
            if (loaded.isNotEmpty()) {
                aiaCache[uri] = loaded
                found.addAll(loaded)
            }
        }
        return found
    }

    private fun extractAiaUrls(cert: X509Certificate): List<String> {
        val extBytes = cert.getExtensionValue("1.3.6.1.5.5.7.1.1") ?: return emptyList()
        val text = String(extBytes, Charsets.ISO_8859_1)
        val regex = Regex("https?://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]+")
        return regex.findAll(text)
            .map { it.value.trim() }
            .filter { !it.contains("ocsp", ignoreCase = true) }
            .distinct()
            .toList()
    }
}
