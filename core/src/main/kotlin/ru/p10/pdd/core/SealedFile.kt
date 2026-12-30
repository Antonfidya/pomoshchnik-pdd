package ru.p10.pdd.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class NotSealedFile : IOException("Это не файл переноса «Помощника ПДД»")
class WrongPassword : IOException("Пароль не подходит или файл повреждён")
class DamagedFile : IOException("Файл повреждён или скопирован не полностью")

/**
 * A stream closed with a password. It is cut into pieces of AES-GCM, so a file with many photos never lies in memory whole.
 * The number of the piece and the mark of the last one are part of the nonce: pieces cannot be moved, removed or cut off.
 */
object SealedFile {
    private val magic = "P10PDD1\n".toByteArray()
    private const val SALT = 16
    private const val PIECE = 256 * 1024
    private const val TAG = 16
    private const val ITERATIONS = 600_000
    private const val MAX_ITERATIONS = 5_000_000

    fun seal(output: OutputStream, password: String): OutputStream = seal(output, password, ITERATIONS)

    internal fun seal(output: OutputStream, password: String, iterations: Int): OutputStream {
        val salt = ByteArray(SALT).also(SecureRandom()::nextBytes)
        val header = ByteBuffer.allocate(magic.size + SALT + 4).put(magic).put(salt).putInt(iterations).array()
        output.write(header)
        return Sealing(DataOutputStream(output), key(password, salt, iterations), header)
    }

    /** Fails at once if the password is wrong. */
    fun open(input: InputStream, password: String): InputStream {
        val header = ByteArray(magic.size + SALT + 4)
        val source = DataInputStream(input)
        try {
            source.readFully(header)
        } catch (_: EOFException) {
            throw NotSealedFile()
        }
        if (!header.copyOf(magic.size).contentEquals(magic)) throw NotSealedFile()
        val iterations = ByteBuffer.wrap(header, magic.size + SALT, 4).int
        if (iterations !in 1..MAX_ITERATIONS) throw DamagedFile()
        return Opening(source, key(password, header.copyOfRange(magic.size, magic.size + SALT), iterations), header)
    }

    private fun key(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, header: ByteArray, number: Long, last: Boolean): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG * 8, ByteBuffer.allocate(12).putLong(number).putInt(if (last) 1 else 0).array()))
            updateAAD(header)
        }

    private class Sealing(private val output: DataOutputStream, private val key: SecretKeySpec, private val header: ByteArray) : OutputStream() {
        private val piece = ByteArray(PIECE)
        private var filled = 0
        private var number = 0L
        private var closed = false

        override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

        override fun write(source: ByteArray, offset: Int, length: Int) {
            var from = offset
            while (from < offset + length) {
                if (filled == PIECE) flushPiece(last = false)
                val part = minOf(PIECE - filled, offset + length - from)
                source.copyInto(piece, filled, from, from + part)
                filled += part
                from += part
            }
        }

        private fun flushPiece(last: Boolean) {
            val sealed = cipher(Cipher.ENCRYPT_MODE, key, header, number++, last).doFinal(piece, 0, filled)
            output.writeBoolean(last)
            output.writeInt(sealed.size)
            output.write(sealed)
            filled = 0
        }

        override fun close() {
            if (closed) return
            closed = true
            output.use { flushPiece(last = true) }
        }
    }

    private class Opening(private val input: DataInputStream, private val key: SecretKeySpec, private val header: ByteArray) : InputStream() {
        private var piece = ByteArray(0)
        private var position = 0
        private var number = 0L
        private var last = false

        init {
            next()
        }

        private fun next() {
            try {
                last = input.readBoolean()
                val size = input.readInt()
                if (size !in TAG..PIECE + TAG) throw DamagedFile()
                val sealed = ByteArray(size).also(input::readFully)
                piece = cipher(Cipher.DECRYPT_MODE, key, header, number, last).doFinal(sealed)
                position = 0
            } catch (_: EOFException) {
                throw DamagedFile()
            } catch (_: GeneralSecurityException) {
                throw if (number == 0L) WrongPassword() else DamagedFile()
            }
            number++
        }

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            while (position == piece.size) {
                if (last) return -1
                next()
            }
            val part = minOf(length, piece.size - position)
            piece.copyInto(target, offset, position, position + part)
            position += part
            return part
        }

        override fun close() = input.close()
    }
}
