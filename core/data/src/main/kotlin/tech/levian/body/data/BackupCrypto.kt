package tech.levian.body.data

import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.*
import javax.crypto.spec.*
import tech.levian.body.model.BackupFailure

internal class InvalidBackup(val failure: BackupFailure = BackupFailure.CORRUPT) : Exception()
internal fun checkBackup(valid: Boolean) { if (!valid) throw InvalidBackup() }

internal fun sha256() = MessageDigest.getInstance("SHA-256")
internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

/**
 * Version 1 envelope: magic, salt (16), nonce (12), password check (16), header checksum (32),
 * then ordered AES-256-GCM records. Each authenticates the header as AAD and has a 128-bit tag.
 * The checksum identifies accidental header corruption before reporting a password mismatch.
 */
internal object BackupCrypto {
    private const val blockSize = 64 * 1024
    private val magic = "BSBAK001".toByteArray(Charsets.US_ASCII)
    private val random = SecureRandom()

    private fun derive(password: CharArray, salt: ByteArray): ByteArray {
        if (password.isEmpty()) throw InvalidBackup(BackupFailure.EMPTY_PASSWORD)
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    private fun subKey(master: ByteArray, label: String): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(master, "HmacSHA256"))
        doFinal(label.toByteArray(Charsets.US_ASCII))
    }

    fun encrypt(zip: File, target: OutputStream, password: CharArray) {
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val master = derive(password, salt)
        try {
            val prefix = magic + salt + nonce + subKey(master, "bsbak-v1-check").copyOf(16)
            val header = prefix + sha256().digest(prefix)
            target.write(header)
            zip.inputStream().use { input ->
                val block = ByteArray(blockSize + 1)
                var index = 0L
                do {
                    val n = input.fillBlock(block, blockSize)
                    val last = n < blockSize
                    block[n] = if (last) 2 else 1
                    target.write(cipher(Cipher.ENCRYPT_MODE, master, nonce, header, index++).doFinal(block, 0, n + 1))
                } while (!last)
                block.fill(0)
            }
        } finally { master.fill(0) }
    }

    fun decrypt(source: InputStream, zip: File, password: CharArray) {
        val input = DataInputStream(source)
        val prefix = ByteArray(52)
        input.readFully(prefix)
        val digest = ByteArray(32)
        input.readFully(digest)
        checkBackup(prefix.copyOfRange(0, 8).contentEquals(magic) && digest.contentEquals(sha256().digest(prefix)))
        val master = derive(password, prefix.copyOfRange(8, 24))
        try {
            if (!MessageDigest.isEqual(prefix.copyOfRange(36, 52), subKey(master, "bsbak-v1-check").copyOf(16)))
                throw InvalidBackup(BackupFailure.WRONG_PASSWORD)
            val nonce = prefix.copyOfRange(24, 36)
            val header = prefix + digest
            zip.outputStream().use { out ->
                val block = ByteArray(blockSize + 1 + 16)
                var index = 0L
                do {
                    val n = input.fillBlock(block, block.size)
                    checkBackup(n >= 17)
                    val plain = cipher(Cipher.DECRYPT_MODE, master, nonce, header, index++).doFinal(block, 0, n)
                    val last = n < block.size
                    checkBackup(plain.last().toInt() == if (last) 2 else 1)
                    out.write(plain, 0, plain.lastIndex)
                    plain.fill(0)
                } while (!last)
            }
        } catch (_: BadPaddingException) { throw InvalidBackup() }
        catch (_: IllegalBlockSizeException) { throw InvalidBackup() }
        finally { master.fill(0) }
    }

    private fun cipher(mode: Int, master: ByteArray, baseNonce: ByteArray, header: ByteArray, index: Long): Cipher {
        // RFC 8188 record nonce derivation and final-record delimiter keep provider buffers bounded.
        val nonce = baseNonce.copyOf()
        for (i in 0 until Long.SIZE_BYTES) {
            val offset = nonce.lastIndex - i
            nonce[offset] = (nonce[offset].toInt() xor (index ushr (8 * i)).toInt()).toByte()
        }
        val key = subKey(master, "bsbak-v1-encryption")
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
                updateAAD(header)
            }
        } finally { key.fill(0) }
    }

    private fun InputStream.fillBlock(buffer: ByteArray, length: Int): Int {
        var used = 0
        while (used < length) {
            val n = read(buffer, used, length - used)
            if (n < 0) break
            used += n
        }
        return used
    }
}
