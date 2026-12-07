package toolkit.ui.host

import java.io.EOFException
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path

/**
 * RealtimeKit (rtkit), the system service through which a Linux desktop raises an ordinary program's threads, which
 * the program may not do itself (desktop sound servers raise theirs through it): asked over the system's D-Bus with a
 * client of its own here, as plain Java speaks the protocol (the D-Bus specification's wire format) over the bus's Unix
 * socket. RealtimeKit raises only threads of the asking process, at most as far as its MinNiceLevel (-15 by default),
 * and marks each it raises to reset on fork, so the threads a raised thread starts run at normal.
 */
internal object RealtimeKit {
    /** The kernel's id of the calling thread (its tid), as /proc/thread-self names it ("pid/task/tid"). */
    fun thisThread(): Long = Files.readSymbolicLink(Path.of("/proc/thread-self")).fileName.toString().toLong()

    /** The nice level of the calling thread (0 normal, below 0 ahead of normal): the stat's 19th field. */
    fun niceOfThisThread(): Int {
        val stat = Files.readString(Path.of("/proc/thread-self/stat"))
        // The fields after the name, which ends at the last ')', start with the third (the state).
        return stat.substring(stat.lastIndexOf(')') + 2).split(' ')[19 - 3].toInt()
    }

    /**
     * Has RealtimeKit set the thread [thread] (a tid of this process) to the nice level [nice]; throws [IOException]
     * where there is no system bus or no RealtimeKit on it, or it refused.
     */
    fun raise(thread: Long, nice: Int) {
        SocketChannel.open(StandardProtocolFamily.UNIX).use { channel ->
            channel.connect(UnixDomainSocketAddress.of(systemBus()))
            authenticate(channel)
            call(channel, 1, Call("/org/freedesktop/DBus", "org.freedesktop.DBus", "Hello", "org.freedesktop.DBus"))
            call(
                channel, 2,
                Call(PATH, NAME, "MakeThreadHighPriority", NAME, "ti") { putLong(thread); putInt(nice) },
            )
        }
    }

    private const val NAME = "org.freedesktop.RealtimeKit1"
    private const val PATH = "/org/freedesktop/RealtimeKit1"

    /** The system bus's socket: where DBUS_SYSTEM_BUS_ADDRESS names one by path, else where the specification puts it. */
    private fun systemBus(): Path {
        val address = System.getenv("DBUS_SYSTEM_BUS_ADDRESS").orEmpty()
        val path = address.split(';').firstNotNullOfOrNull { entry ->
            if (!entry.startsWith("unix:")) null
            else entry.removePrefix("unix:").split(',').firstOrNull { it.startsWith("path=") }?.removePrefix("path=")
        }
        return Path.of(path ?: "/var/run/dbus/system_bus_socket")
    }

    /** Authenticates as this process's user (EXTERNAL: the bus reads the socket's credentials, the uid given matches). */
    private fun authenticate(channel: SocketChannel) {
        val uid = Files.readAllLines(Path.of("/proc/self/status")).first { it.startsWith("Uid:") }.split('\t', ' ').filter { it.isNotEmpty() }[1]
        val hex = uid.toByteArray().joinToString("") { "%02x".format(it) }
        write(channel, "\u0000AUTH EXTERNAL $hex\r\n".toByteArray())
        val answer = readLine(channel)
        if (!answer.startsWith("OK ")) throw IOException("the system bus refused this user: $answer")
        write(channel, "BEGIN\r\n".toByteArray())
    }

    /** A method call to [destination]'s [member] on [path], with a body of D-Bus [signature] that [body] writes. */
    private class Call(
        val path: String, val face: String, val member: String, val destination: String,
        val signature: String = "", val body: ByteBuffer.() -> Unit = {},
    )

    /** Sends [call] as message [serial] and waits for its answer, passing over the signals the bus sends meanwhile. */
    private fun call(channel: SocketChannel, serial: Int, call: Call) {
        val body = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply(call.body).flip()
        val message = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        message.put('l'.code.toByte()).put(METHOD_CALL).put(0).put(1).putInt(body.remaining()).putInt(serial)
        val fieldsLength = message.position()
        message.putInt(0)
        val fields = message.position()
        field(message, 1, 'o') { string(it, call.path) }
        field(message, 2, 's') { string(it, call.face) }
        field(message, 3, 's') { string(it, call.member) }
        field(message, 6, 's') { string(it, call.destination) }
        if (call.signature.isNotEmpty()) field(message, 8, 'g') { signature(it, call.signature) }
        message.putInt(fieldsLength, message.position() - fields)
        align(message, 8)
        message.put(body).flip()
        write(channel, message)
        while (true) {
            val answer = read(channel)
            if (answer.replyTo != serial) continue
            if (answer.type == ERROR) throw IOException("${call.member}: ${answer.error}")
            return
        }
    }

    private fun field(message: ByteBuffer, code: Int, type: Char, value: (ByteBuffer) -> Unit) {
        align(message, 8)
        message.put(code.toByte())
        signature(message, type.toString())
        value(message)
    }

    private fun string(message: ByteBuffer, value: String) {
        align(message, 4)
        val bytes = value.toByteArray()
        message.putInt(bytes.size).put(bytes).put(0)
    }

    private fun signature(message: ByteBuffer, value: String) {
        message.put(value.length.toByte()).put(value.toByteArray()).put(0)
    }

    private fun align(message: ByteBuffer, to: Int) {
        while (message.position() % to != 0) message.put(0)
    }

    /** A message from the bus: its [type], the serial it answers ([replyTo], 0 for none) and, for an error, its name. */
    private class Answer(val type: Int, val replyTo: Int, val error: String)

    private fun read(channel: SocketChannel): Answer {
        val fixed = readFully(channel, 16)
        fixed.order(if (fixed.get(0) == 'B'.code.toByte()) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
        val type = fixed.get(1).toInt()
        val bodyLength = fixed.getInt(4)
        val fieldsLength = fixed.getInt(12)
        val padded = (fieldsLength + 7) / 8 * 8
        val rest = readFully(channel, padded + bodyLength).order(fixed.order())
        var replyTo = 0
        var error = ""
        // Offsets here are the message's, less the 16 bytes of the fixed part (a multiple of 8, so alignment holds).
        var at = 0
        while (at < fieldsLength) {
            at = (at + 7) / 8 * 8
            val code = rest.get(at).toInt()
            val signatureLength = rest.get(at + 1).toInt()
            val kind = rest.get(at + 2).toInt().toChar()
            at += 3 + signatureLength
            when (kind) {
                'u', 'i' -> {
                    at = (at + 3) / 4 * 4
                    if (code == 5) replyTo = rest.getInt(at)
                    at += 4
                }
                's', 'o' -> {
                    at = (at + 3) / 4 * 4
                    val length = rest.getInt(at)
                    if (code == 4) error = String(ByteArray(length) { rest.get(at + 4 + it) })
                    at += 4 + length + 1
                }
                'g' -> at += 1 + rest.get(at).toInt() + 1
                else -> throw IOException("a header field of type $kind from the bus")
            }
        }
        if (type == ERROR && bodyLength >= 4) {
            val text = rest.getInt(padded)
            if (text in 1..bodyLength - 4) error += ": " + String(ByteArray(text) { rest.get(padded + 4 + it) })
        }
        return Answer(type, replyTo, error)
    }

    private const val METHOD_CALL: Byte = 1
    private const val ERROR = 3

    private fun readFully(channel: SocketChannel, count: Int): ByteBuffer {
        val buffer = ByteBuffer.allocate(count)
        while (buffer.hasRemaining()) if (channel.read(buffer) < 0) throw EOFException("the system bus closed")
        return buffer.flip()
    }

    private fun readLine(channel: SocketChannel): String {
        val line = StringBuilder()
        val one = ByteBuffer.allocate(1)
        while (!line.endsWith("\r\n")) {
            one.clear()
            if (channel.read(one) < 0) throw EOFException("the system bus closed")
            line.append(one.get(0).toInt().toChar())
            if (line.length > 4096) throw IOException("the system bus answered at length")
        }
        return line.removeSuffix("\r\n").toString()
    }

    private fun write(channel: SocketChannel, bytes: ByteArray) = write(channel, ByteBuffer.wrap(bytes))

    private fun write(channel: SocketChannel, buffer: ByteBuffer) {
        while (buffer.hasRemaining()) channel.write(buffer)
    }
}
