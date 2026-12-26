package com.example.nopeupi.installer

import android.content.Context
import com.android.apksig.ApkSigner
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Patches the bundled forwarder-template.apk with the target package name and label,
 * aligns STORED entries on 4-byte boundaries, and signs the APK on-device.
 */
object ApkBuilder {

    private const val TEMPLATE_ASSET = "forwarder-template.apk"
    private const val TEMPLATE_PACKAGE = "com.example.nopeupi.forwarder"
    private const val TEMPLATE_LABEL = "NopeUPI Forwarder"
    private const val KEYSTORE_FILE = "nopeupi_signing.p12"
    private const val KEY_ALIAS = "nopeupi"
    private val KEYSTORE_PASSWORD = "nopeupi-local".toCharArray()

    fun buildSignedApk(context: Context, targetPackage: String, targetLabel: String): File {
        val workDir = File(context.cacheDir, "apk_build").apply { mkdirs() }
        val unsignedApk = File(workDir, "unsigned.apk")
        val signedApk = File(workDir, "signed.apk")
        unsignedApk.delete()
        signedApk.delete()

        val replacements = buildMap {
            put(TEMPLATE_PACKAGE, targetPackage)
            if (targetLabel.isNotBlank()) {
                put(TEMPLATE_LABEL, targetLabel)
            }
        }

        context.assets.open(TEMPLATE_ASSET).use { assetStream ->
            ZipInputStream(assetStream).use { zis ->
                CountingOutputStream(FileOutputStream(unsignedApk)).use { cos ->
                    ZipOutputStream(cos).use { zos ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val name = entry.name
                            if (!entry.isDirectory && !isSignatureEntry(name)) {
                                val rawBytes = zis.readBytes()
                                val entryBytes = if (name == "AndroidManifest.xml") {
                                    AxmlPatcher.patch(rawBytes, replacements)
                                } else {
                                    rawBytes
                                }

                                val outEntry = ZipEntry(name)
                                if (entry.method == ZipEntry.STORED) {
                                    outEntry.method = ZipEntry.STORED
                                    outEntry.size = entryBytes.size.toLong()
                                    outEntry.compressedSize = entryBytes.size.toLong()
                                    outEntry.crc = CRC32().apply { update(entryBytes) }.value

                                    val nameBytesLen = name.toByteArray(StandardCharsets.UTF_8).size
                                    val dataStart = cos.bytesWritten + 30L + nameBytesLen
                                    val padding = ((4 - (dataStart % 4)) % 4).toInt()
                                    if (padding > 0) {
                                        outEntry.extra = ByteArray(padding)
                                    }
                                } else {
                                    outEntry.method = ZipEntry.DEFLATED
                                }

                                zos.putNextEntry(outEntry)
                                zos.write(entryBytes)
                                zos.closeEntry()
                            }
                            entry = zis.nextEntry
                        }
                    }
                }
            }
        }

        val (privateKey, cert) = loadOrCreateSigningKey(context)
        val signerConfig = ApkSigner.SignerConfig.Builder(
            KEY_ALIAS,
            privateKey,
            listOf(cert)
        ).build()

        ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(unsignedApk)
            .setOutputApk(signedApk)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setMinSdkVersion(24)
            .build()
            .sign()

        unsignedApk.delete()
        return signedApk
    }

    private fun isSignatureEntry(name: String): Boolean {
        if (!name.startsWith("META-INF/")) return false
        return name == "META-INF/MANIFEST.MF" ||
            name.endsWith(".SF") ||
            name.endsWith(".RSA") ||
            name.endsWith(".DSA") ||
            name.endsWith(".EC")
    }

    private fun loadOrCreateSigningKey(context: Context): Pair<PrivateKey, X509Certificate> {
        val ksFile = File(context.filesDir, KEYSTORE_FILE)
        val ks = KeyStore.getInstance("PKCS12")

        if (ksFile.exists()) {
            ksFile.inputStream().use { ks.load(it, KEYSTORE_PASSWORD) }
            val key = ks.getKey(KEY_ALIAS, KEYSTORE_PASSWORD) as PrivateKey
            val cert = ks.getCertificate(KEY_ALIAS) as X509Certificate
            return key to cert
        }

        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val keyPair = kpg.generateKeyPair()
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 86_400_000L)
        val notAfter = Date(now + 3650L * 86_400_000L)
        val subject = X500Name("CN=NopeUPI Local")

        val certBuilder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger(64, SecureRandom()),
            notBefore,
            notAfter,
            subject,
            keyPair.public
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        val cert = JcaX509CertificateConverter().getCertificate(certBuilder.build(signer))

        ks.load(null, null)
        ks.setKeyEntry(KEY_ALIAS, keyPair.private, KEYSTORE_PASSWORD, arrayOf(cert))
        ksFile.outputStream().use { ks.store(it, KEYSTORE_PASSWORD) }

        return keyPair.private to cert
    }

    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            bytesWritten += len
        }

        override fun flush() = delegate.flush()
        override fun close() = delegate.close()
    }
}
