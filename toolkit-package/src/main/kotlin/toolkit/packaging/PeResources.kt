package toolkit.packaging

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

/** The resources a Windows program carries named by number, by type, id and language, as its resource directory lists them. */
internal object PeResources {
    /** A resource as [of] lists it: where its bytes are in the program, [offset] and [size]. */
    class Resource(val type: Int, val id: Int, val language: Int, val offset: Int = 0, val size: Int = 0) {
        /** Its bytes in [program], the program it was listed from. */
        fun bytes(program: ByteArray): ByteArray = program.copyOfRange(offset, offset + size)
    }

    /** A resource to write: its type, id, language and bytes. */
    class Data(val type: Int, val id: Int, val language: Int, val bytes: ByteArray)

    /**
     * Rewrites [exe]'s resources: [remove] go, then [put] are written, in place of any of the same type, id and language;
     * every other resource stays as it was, named ones too. The toolkit writes the program itself, the same on every
     * system, so a Windows game is named and given its icon wherever it is exported: the resources go into a section of
     * their own at the program's end (the one they are in already, where that is the last), and the resource directory
     * names it. A signature the program carried no longer holds and goes; the header's checksum is made again.
     */
    fun write(exe: Path, remove: List<Resource> = emptyList(), put: List<Data>) {
        // A jpackage launcher is read-only, and its copy with it: written here, it is the app's own.
        exe.toFile().setWritable(true)
        Files.write(exe, rewritten(Files.readAllBytes(exe), remove, put))
    }

    /** A resource's name or its type's: a number, or a string. */
    private data class Name(val id: Int, val text: String?) : Comparable<Name> {
        // Named entries come first, in order of their names, then numbered ones in order, as the format asks.
        override fun compareTo(other: Name): Int = when {
            text != null && other.text != null -> text.compareTo(other.text)
            text != null -> -1
            other.text != null -> 1
            else -> Integer.compareUnsigned(id, other.id)
        }
    }

    private class Entry(val type: Name, val name: Name, val language: Int, val codePage: Int, val bytes: ByteArray)

    /** [program] with its resources rewritten as [write] says. */
    internal fun rewritten(program: ByteArray, remove: List<Resource>, put: List<Data>): ByteArray {
        val image = Image(program)
        val entries = image.resources().filterNot { entry ->
            entry.type.text == null && entry.name.text == null &&
                (remove.any { it.type == entry.type.id && it.id == entry.name.id && it.language == entry.language } ||
                    put.any { it.type == entry.type.id && it.id == entry.name.id && it.language == entry.language })
        } + put.map { Entry(Name(it.type, null), Name(it.id, null), it.language, 0, it.bytes) }
        return image.withResources(entries)
    }

    /** A Windows program's headers, as the resource writing reads and changes them. */
    private class Image(val program: ByteArray) {
        val b: ByteBuffer = ByteBuffer.wrap(program).order(ByteOrder.LITTLE_ENDIAN)
        val pe = b.getInt(0x3c)
        val sections = b.getShort(pe + 6).toInt() and 0xFFFF
        val optionalSize = b.getShort(pe + 20).toInt() and 0xFFFF
        val optional = pe + 24
        val wide = b.getShort(optional).toInt() == 0x20b
        val directories = optional + if (wide) 112 else 96
        val sectionTable = optional + optionalSize
        val sectionAlignment = b.getInt(optional + 32)
        val fileAlignment = b.getInt(optional + 36)

        init {
            require(program.size > 0x40 && program[0] == 'M'.code.toByte() && program[1] == 'Z'.code.toByte() && b.getInt(pe) == 0x4550) { "not a Windows program" }
        }

        fun section(i: Int) = sectionTable + 40 * i
        fun virtualSize(i: Int) = b.getInt(section(i) + 8)
        fun address(i: Int) = b.getInt(section(i) + 12)
        fun rawSize(i: Int) = b.getInt(section(i) + 16)
        fun rawAt(i: Int) = b.getInt(section(i) + 20)

        fun offsetOf(rva: Int): Int {
            for (i in 0 until sections) {
                val size = maxOf(virtualSize(i), rawSize(i))
                if (rva >= address(i) && rva < address(i) + size) return rva - address(i) + rawAt(i)
            }
            error("no section holds $rva")
        }

        /** Every resource it carries, named or numbered. */
        fun resources(): List<Entry> {
            val at = b.getInt(directories + 2 * 8)
            if (at == 0) return emptyList()
            val base = offsetOf(at)
            fun name(raw: Int): Name = if (raw < 0) {
                val text = base + (raw and 0x7FFFFFFF)
                val length = b.getShort(text).toInt() and 0xFFFF
                Name(0, String(program, text + 2, 2 * length, Charsets.UTF_16LE))
            } else Name(raw, null)
            val found = ArrayList<Entry>()
            fun walk(table: Int, path: List<Name>) {
                val count = (b.getShort(table + 12).toInt() and 0xFFFF) + (b.getShort(table + 14).toInt() and 0xFFFF)
                for (i in 0 until count) {
                    val key = name(b.getInt(table + 16 + 8 * i))
                    val entry = b.getInt(table + 16 + 8 * i + 4)
                    if (entry < 0) walk(base + (entry and 0x7FFFFFFF), path + key)
                    else if (path.size == 2) {
                        val data = base + entry
                        val offset = offsetOf(b.getInt(data))
                        found += Entry(path[0], path[1], key.id, b.getInt(data + 8), program.copyOfRange(offset, offset + b.getInt(data + 4)))
                    }
                }
            }
            walk(base, emptyList())
            return found
        }

        /** The program with [entries] as its resources. */
        fun withResources(entries: List<Entry>): ByteArray {
            val at = b.getInt(directories + 2 * 8)
            val last = (0 until sections).maxBy { address(it) }
            // The resources' own section, where it is the last, is written over; else one is added after the last.
            val inPlace = at != 0 && address(last) == at
            val index = if (inPlace) last else sections
            val previousEnd = if (inPlace) {
                rawAt(last)
            } else {
                require(section(sections + 1) <= (0 until sections).minOf { rawAt(it) }) { "the program's headers have no room for another section" }
                align((0 until sections).maxOf { rawAt(it) + rawSize(it) }, fileAlignment)
            }
            val address = if (inPlace) at else align(address(last) + virtualSize(last), sectionAlignment)
            val tree = tree(entries, address)
            val rawSize = align(tree.size, fileAlignment)
            // What followed the sections: a signature, which no longer holds, goes; anything else is kept after them.
            val sectionsEnd = (0 until sections).maxOf { rawAt(it) + rawSize(it) }
            val certificate = b.getInt(directories + 4 * 8)
            val overlay = if (certificate != 0 && certificate >= sectionsEnd) program.copyOfRange(sectionsEnd, certificate) else program.copyOfRange(minOf(sectionsEnd, program.size), program.size)
            val keep = if (inPlace) rawAt(last) else sectionsEnd
            val out = ByteArray(previousEnd + rawSize + overlay.size)
            System.arraycopy(program, 0, out, 0, minOf(keep, program.size))
            System.arraycopy(tree, 0, out, previousEnd, tree.size)
            System.arraycopy(overlay, 0, out, previousEnd + rawSize, overlay.size)
            val o = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
            val header = section(index)
            if (!inPlace) {
                // The resources' old section stays where it is, as moving what follows it would move the program's
                // relocations, renamed so no tool takes it for theirs.
                (0 until sections).firstOrNull { at != 0 && address(it) == at }?.let { old ->
                    ".rsrcold".toByteArray().copyInto(out, section(old))
                }
                ".rsrc".toByteArray().copyOf(8).forEachIndexed { i, byte -> out[header + i] = byte }
                o.putShort(pe + 6, (sections + 1).toShort())
                // Initialized data, read only.
                o.putInt(header + 36, 0x40000040)
            }
            o.putInt(header + 8, tree.size)
            o.putInt(header + 12, address)
            o.putInt(header + 16, rawSize)
            o.putInt(header + 20, previousEnd)
            o.putInt(directories + 2 * 8, address)
            o.putInt(directories + 2 * 8 + 4, tree.size)
            o.putInt(directories + 4 * 8, 0)
            o.putInt(directories + 4 * 8 + 4, 0)
            o.putInt(optional + 56, align(address + tree.size, sectionAlignment))
            // The checksum, as the system makes it: the 16-bit sum of the file with the checksum's own field as zero, plus its length.
            o.putInt(optional + 64, 0)
            var sum = 0L
            for (i in 0 until out.size / 2) {
                sum += (out[2 * i].toInt() and 0xFF) or ((out[2 * i + 1].toInt() and 0xFF) shl 8)
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
            if (out.size % 2 == 1) {
                sum += out.last().toInt() and 0xFF
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
            o.putInt(optional + 64, ((sum and 0xFFFF) + out.size).toInt())
            return out
        }

        /** [entries] as a resource section at [address]: its directories, then their names, then the data's entries and bytes. */
        private fun tree(entries: List<Entry>, address: Int): ByteArray {
            val types = entries.groupBy { it.type }.toSortedMap()
            // The directories' sizes, to place what follows them.
            var directorySize = 16 + 8 * types.size
            for ((_, ofType) in types) {
                val names = ofType.groupBy { it.name }
                directorySize += 16 + 8 * names.size
                for ((_, ofName) in names) directorySize += 16 + 8 * ofName.size
            }
            val strings = ByteArrayOutputStream()
            val stringAt = HashMap<String, Int>()
            for (entry in entries) for (name in listOf(entry.type, entry.name)) {
                val text = name.text ?: continue
                stringAt.getOrPut(text) {
                    val at = directorySize + strings.size()
                    strings.write(byteArrayOf(text.length.toByte(), (text.length shr 8).toByte()))
                    strings.write(text.toByteArray(Charsets.UTF_16LE))
                    at
                }
            }
            val dataEntriesAt = align(directorySize + strings.size(), 4)
            val leaves = types.values.flatMap { ofType -> ofType.groupBy { it.name }.toSortedMap().values.flatMap { it.sortedBy { e -> e.language } } }
            var bytesAt = align(dataEntriesAt + 16 * leaves.size, 8)
            val bytesOf = HashMap<Entry, Int>()
            for (leaf in leaves) {
                bytesOf[leaf] = bytesAt
                bytesAt = align(bytesAt + leaf.bytes.size, 8)
            }
            val out = ByteBuffer.allocate(bytesAt).order(ByteOrder.LITTLE_ENDIAN)
            fun key(name: Name): Int = name.text?.let { stringAt.getValue(it) or Int.MIN_VALUE } ?: name.id
            fun table(at: Int, keys: List<Name>): Int {
                out.putShort(at + 12, keys.count { it.text != null }.toShort())
                out.putShort(at + 14, keys.count { it.text == null }.toShort())
                return at + 16
            }
            var next = 16 + 8 * types.size
            var leaf = 0
            val typeRows = table(0, types.keys.toList())
            types.entries.forEachIndexed { t, (type, ofType) ->
                val names = ofType.groupBy { it.name }.toSortedMap()
                val nameTable = next
                next += 16 + 8 * names.size
                out.putInt(typeRows + 8 * t, key(type))
                out.putInt(typeRows + 8 * t + 4, nameTable or Int.MIN_VALUE)
                val nameRows = table(nameTable, names.keys.toList())
                names.entries.forEachIndexed { n, (name, ofName) ->
                    val languages = ofName.sortedBy { it.language }
                    val languageTable = next
                    next += 16 + 8 * languages.size
                    out.putInt(nameRows + 8 * n, key(name))
                    out.putInt(nameRows + 8 * n + 4, languageTable or Int.MIN_VALUE)
                    val languageRows = table(languageTable, languages.map { Name(it.language, null) })
                    languages.forEachIndexed { l, entry ->
                        val data = dataEntriesAt + 16 * leaf++
                        out.putInt(languageRows + 8 * l, entry.language)
                        out.putInt(languageRows + 8 * l + 4, data)
                        out.putInt(data, address + bytesOf.getValue(entry))
                        out.putInt(data + 4, entry.bytes.size)
                        out.putInt(data + 8, entry.codePage)
                        out.put(bytesOf.getValue(entry), entry.bytes)
                    }
                }
            }
            check(next == directorySize)
            val stringBytes = strings.toByteArray()
            out.put(directorySize, stringBytes)
            return out.array()
        }

        private fun align(value: Int, to: Int) = (value + to - 1) / to * to
    }

    fun of(program: ByteArray): List<Resource> {
        val b = ByteBuffer.wrap(program).order(ByteOrder.LITTLE_ENDIAN)
        val pe = b.getInt(0x3c)
        val sections = b.getShort(pe + 6).toInt()
        val optionalSize = b.getShort(pe + 20).toInt()
        val optional = pe + 24
        val directories = optional + if (b.getShort(optional).toInt() == 0x20b) 112 else 96
        val resourcesAt = b.getInt(directories + 2 * 8)
        if (resourcesAt == 0) return emptyList()
        fun offsetOf(rva: Int): Int {
            for (i in 0 until sections) {
                val at = optional + optionalSize + 40 * i
                val size = maxOf(b.getInt(at + 8), b.getInt(at + 16))
                val address = b.getInt(at + 12)
                if (rva >= address && rva < address + size) return rva - address + b.getInt(at + 20)
            }
            error("no section holds $rva")
        }
        val base = offsetOf(resourcesAt)
        val found = ArrayList<Resource>()
        fun walk(at: Int, path: List<Int>) {
            val count = (b.getShort(at + 12).toInt() and 0xFFFF) + (b.getShort(at + 14).toInt() and 0xFFFF)
            for (i in 0 until count) {
                val name = b.getInt(at + 16 + 8 * i)
                val entry = b.getInt(at + 16 + 8 * i + 4)
                // One named by a string is no launcher's icon nor group: those are numbered.
                if (name < 0) continue
                if (entry < 0) walk(base + (entry and 0x7FFFFFFF), path + name)
                else if (path.size == 2) {
                    // A data entry: the bytes' address in the loaded program, and their size.
                    val data = base + entry
                    found += Resource(path[0], path[1], name, offsetOf(b.getInt(data)), b.getInt(data + 4))
                }
            }
        }
        walk(base, emptyList())
        return found
    }
}
