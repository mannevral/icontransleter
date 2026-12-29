package com.beforov.zthconverter.logic

import com.android.apksig.ApkSigner
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.math.BigInteger
import java.security.*
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.*

/**
 * Signs APKs using Google's official apksig engine with full V1, V2, and V3 signature schemes.
 * Compatible with Android 11, 12, 13, 14, 15, 16, 17+ (which mandate APK Signature Scheme v2+).
 */
object ApkSignerHelper {

    fun signApk(inputApk: File, outputApk: File) {
        val (keyPair, cert) = generateKeyAndCert()

        val signerConfig = ApkSigner.SignerConfig.Builder(
            "ZTH_KEY",
            keyPair.private,
            listOf(cert)
        ).build()

        val apkSigner = ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(inputApk)
            .setOutputApk(outputApk)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()

        apkSigner.sign()
    }

    private fun generateKeyAndCert(): Pair<KeyPair, X509Certificate> {
        val keyGen = KeyPairGenerator.getInstance("RSA")
        keyGen.initialize(2048, SecureRandom())
        val keyPair = keyGen.generateKeyPair()

        val notBefore = Date(System.currentTimeMillis() - 24 * 3600 * 1000)
        val notAfter = Date(System.currentTimeMillis() + 30L * 365 * 24 * 3600 * 1000)
        val serialNumber = BigInteger(64, SecureRandom()).abs()

        val rsaWithSha256Oid = derOid("1.2.840.113549.1.1.11")
        val sigAlg = derSequence(rsaWithSha256Oid, derNull())

        val subject = derSequence(
            derSet(
                derSequence(
                    derOid("2.5.4.3"),
                    derUtf8String("ZthIconPack")
                )
            )
        )

        val validity = derSequence(
            derUtcTime(notBefore),
            derUtcTime(notAfter)
        )

        val tbsCertificate = derSequence(
            derTagged(0, derInteger(BigInteger.valueOf(2))),
            derInteger(serialNumber),
            sigAlg,
            subject,
            validity,
            subject,
            keyPair.public.encoded
        )

        val sig = Signature.getInstance("SHA256withRSA")
        sig.initSign(keyPair.private)
        sig.update(tbsCertificate)
        val signatureVal = sig.sign()

        val certBytes = derSequence(
            tbsCertificate,
            sigAlg,
            derBitString(signatureVal)
        )

        val cf = CertificateFactory.getInstance("X.509")
        val cert = cf.generateCertificate(certBytes.inputStream()) as X509Certificate
        return Pair(keyPair, cert)
    }

    private fun derSequence(vararg elements: ByteArray): ByteArray = derWrap(0x30, *elements)
    private fun derSet(vararg elements: ByteArray): ByteArray = derWrap(0x31, *elements)
    private fun derTagged(tag: Int, content: ByteArray): ByteArray = derWrap(0xA0 or tag, content)

    private fun derWrap(tag: Int, vararg elements: ByteArray): ByteArray {
        val len = elements.sumOf { it.size }
        val baos = ByteArrayOutputStream()
        baos.write(tag)
        writeDerLength(baos, len)
        for (el in elements) baos.write(el)
        return baos.toByteArray()
    }

    private fun writeDerLength(out: OutputStream, length: Int) {
        if (length < 128) {
            out.write(length)
        } else {
            val bytes = mutableListOf<Int>()
            var l = length
            while (l > 0) {
                bytes.add(l and 0xFF)
                l = l ushr 8
            }
            out.write(0x80 or bytes.size)
            for (i in bytes.indices.reversed()) {
                out.write(bytes[i])
            }
        }
    }

    private fun derInteger(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        val baos = ByteArrayOutputStream()
        baos.write(0x02)
        writeDerLength(baos, bytes.size)
        baos.write(bytes)
        return baos.toByteArray()
    }

    private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)

    private fun derBitString(bytes: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        baos.write(0x03)
        writeDerLength(baos, bytes.size + 1)
        baos.write(0x00)
        baos.write(bytes)
        return baos.toByteArray()
    }

    private fun derUtf8String(str: String): ByteArray {
        val bytes = str.toByteArray(Charsets.UTF_8)
        val baos = ByteArrayOutputStream()
        baos.write(0x0C)
        writeDerLength(baos, bytes.size)
        baos.write(bytes)
        return baos.toByteArray()
    }

    private fun derUtcTime(date: Date): ByteArray {
        val sdf = java.text.SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        val bytes = sdf.format(date).toByteArray(Charsets.US_ASCII)
        val baos = ByteArrayOutputStream()
        baos.write(0x17)
        writeDerLength(baos, bytes.size)
        baos.write(bytes)
        return baos.toByteArray()
    }

    private fun derOid(oidStr: String): ByteArray {
        val parts = oidStr.split('.').map { it.toInt() }
        val baos = ByteArrayOutputStream()
        baos.write(parts[0] * 40 + parts[1])
        for (i in 2 until parts.size) {
            var v = parts[i]
            val stack = mutableListOf<Int>()
            stack.add(v and 0x7F)
            v = v ushr 7
            while (v > 0) {
                stack.add((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            for (idx in stack.indices.reversed()) {
                baos.write(stack[idx])
            }
        }
        val encodedOid = baos.toByteArray()
        val result = ByteArrayOutputStream()
        result.write(0x06)
        writeDerLength(result, encodedOid.size)
        result.write(encodedOid)
        return result.toByteArray()
    }
}
