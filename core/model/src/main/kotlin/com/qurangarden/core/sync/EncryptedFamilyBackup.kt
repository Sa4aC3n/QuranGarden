package com.qurangarden.core.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Portable family backup. A separate passphrase unlocks it on another device; never the parent PIN. */
object EncryptedFamilyBackup {
    const val MAX_FILE_BYTES = FamilySnapshotCodec.MAX_PLAINTEXT_BYTES + 128
    private const val MAGIC = 0x51474531 // QGE1
    private const val ITERATIONS = 210_000
    private const val VERSION = 1
    private val random = SecureRandom()

    fun encrypt(snapshot: FamilySnapshot, passphrase: CharArray): ByteArray {
        checkPassphrase(passphrase)
        val payload = FamilySnapshotCodec.encode(snapshot)
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val header = header(salt, iv)
        val keyBytes = derive(passphrase, salt)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(header)
            return header + cipher.doFinal(payload)
        } finally { payload.fill(0); keyBytes.fill(0) }
    }

    /** Authentication succeeds before parsing. Wrong password, tampering and truncated files fail closed. */
    fun decrypt(encrypted: ByteArray, passphrase: CharArray): FamilySnapshot {
        checkPassphrase(passphrase)
        require(encrypted.size in 64..MAX_FILE_BYTES) { "Invalid encrypted backup size." }
        DataInputStream(ByteArrayInputStream(encrypted)).use { input ->
            require(input.readInt() == MAGIC && input.readInt() == VERSION) { "Unsupported encrypted backup." }
            require(input.readInt() == ITERATIONS) { "Unsupported backup KDF parameters." }
            val salt = ByteArray(16); input.readFully(salt)
            val iv = ByteArray(12); input.readFully(iv)
            val keyBytes = derive(passphrase, salt)
            val header = header(salt, iv)
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
                cipher.updateAAD(header)
                val payload = cipher.doFinal(encrypted, header.size, encrypted.size - header.size)
                return try { FamilySnapshotCodec.decode(payload) } finally { payload.fill(0) }
            } finally { keyBytes.fill(0) }
        }
    }

    fun checkPassphrase(value: CharArray) {
        require(value.size in 12..256 && value.any { !it.isWhitespace() }) {
            "Use a separate backup passphrase of 12 to 256 characters."
        }
    }
    private fun derive(passphrase: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, ITERATIONS, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
    private fun header(salt: ByteArray, iv: ByteArray): ByteArray = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).use {
            it.writeInt(MAGIC); it.writeInt(VERSION); it.writeInt(ITERATIONS); it.write(salt); it.write(iv)
        }
    }.toByteArray()
}
