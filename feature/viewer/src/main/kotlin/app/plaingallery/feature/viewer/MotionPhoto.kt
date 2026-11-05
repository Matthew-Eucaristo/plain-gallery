package app.plaingallery.feature.viewer

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

/** The video inside a motion photo: [length] bytes starting [start] bytes into the file. */
internal data class EmbeddedVideo(val start: Long, val length: Long)

/**
 * Google motion photos: a JPEG with an MP4 appended, described in its XMP. Two variants exist:
 * - Motion Photo 1.0: `Camera:MotionPhoto="1"` and a `Container:Directory` whose items (primary image
 *   first) have `Item:Length`; the video item's data runs to the end of the file, followed only by the
 *   items listed after it.
 * - MicroVideo (older Pixels and others): `MicroVideo="1"` with `MicroVideoOffset`, the video's
 *   distance from the end of the file (some writers use `MotionPhotoVideoOffset` the same way).
 * Both `Camera:` and `GCamera:` prefixes occur, values as attributes or elements. Mirrors Media3's
 * reading of the format, so what is offered here is what Media3 can play.
 */
internal object MotionPhoto {
    fun parse(xmp: String, fileLength: Long): EmbeddedVideo? {
        val isMotion = value(xmp, CAMERA, "MotionPhoto") == "1"
        val isMicro = value(xmp, CAMERA, "MicroVideo") == "1"
        if (!isMotion && !isMicro) return null
        val video = (if (isMotion) fromDirectory(xmp, fileLength) else null)
            ?: offsetFromEnd(value(xmp, CAMERA, "MotionPhotoVideoOffset"), fileLength)
            ?: offsetFromEnd(value(xmp, CAMERA, "MicroVideoOffset"), fileLength)
            ?: if (isMicro) fromDirectory(xmp, fileLength) else null
        return video
    }

    /** Whether [header] (the first 8 bytes of the embedded video) starts an MP4/QuickTime file. */
    fun isMp4(header: ByteArray): Boolean =
        header.size >= 8 && header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()

    private class Item(val mime: String?, val semantic: String?, val length: Long)

    private fun fromDirectory(xmp: String, fileLength: Long): EmbeddedVideo? {
        val directory = DIRECTORY.find(xmp)?.groupValues?.get(1) ?: return null
        // One rdf:li per item, the primary image first; attributes or child elements.
        val items = directory.split(LIST_ITEM).drop(1).map { item ->
            Item(
                mime = value(item, ITEM, "Mime"),
                semantic = value(item, ITEM, "Semantic"),
                length = value(item, ITEM, "Length")?.toLongOrNull() ?: 0,
            )
        }
        val index = items.indices.drop(1).firstOrNull { i ->
            items[i].semantic == "MotionPhoto" || items[i].mime == "video/mp4" || items[i].mime == "video/quicktime"
        } ?: return null
        val length = items[index].length
        // Items after the primary are stored back to back at the end of the file, in order.
        val fromEnd = items.subList(index, items.size).sumOf { it.length }
        return range(start = fileLength - fromEnd, length = length, fileLength = fileLength)
    }

    private fun offsetFromEnd(offset: String?, fileLength: Long): EmbeddedVideo? {
        val fromEnd = offset?.toLongOrNull() ?: return null
        return range(start = fileLength - fromEnd, length = fromEnd, fileLength = fileLength)
    }

    private fun range(start: Long, length: Long, fileLength: Long): EmbeddedVideo? =
        if (length > 0 && start > 0 && start + length <= fileLength) EmbeddedVideo(start, length) else null

    /** `prefix:name="v"` (or single quotes) or `<prefix:name>v</prefix:name>`, for any of [prefixes]. */
    private fun value(xml: String, prefixes: String, name: String): String? {
        val attribute = Regex("""\b(?:$prefixes):$name\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(xml)
        if (attribute != null) return attribute.groupValues[1].ifEmpty { attribute.groupValues[2] }.trim()
        return Regex("""<(?:$prefixes):$name>([^<]*)<""").find(xml)?.groupValues?.get(1)?.trim()
    }

    private const val CAMERA = "Camera|GCamera"
    private const val ITEM = "Item|GContainerItem"
    private val DIRECTORY = Regex("""<(?:Container|GContainer):Directory\b[^>]*>(.*?)</(?:Container|GContainer):Directory>""", RegexOption.DOT_MATCHES_ALL)
    private val LIST_ITEM = Regex("""<rdf:li\b""")
}

/** Reads the XMP packet of a JPEG: the APP1 segment marked with the XMP namespace, before the image data. */
internal object JpegXmp {
    private val XMP_HEADER = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)

    fun read(input: InputStream): String? {
        val data = DataInputStream(input)
        try {
            if (data.readUnsignedByte() != 0xFF || data.readUnsignedByte() != SOI) return null
            while (true) {
                if (data.readUnsignedByte() != 0xFF) return null
                var marker = data.readUnsignedByte()
                while (marker == 0xFF) marker = data.readUnsignedByte() // fill bytes
                if (marker == SOS || marker == EOI) return null
                if (marker == TEM || marker in RST) continue // no length
                val length = data.readUnsignedShort() - 2
                if (length < 0) return null
                val payload = ByteArray(length)
                data.readFully(payload)
                if (marker == APP1 && payload.startsWith(XMP_HEADER)) {
                    return String(payload, XMP_HEADER.size, payload.size - XMP_HEADER.size, Charsets.UTF_8)
                }
            }
        } catch (_: EOFException) {
            return null
        }
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    private const val SOI = 0xD8
    private const val SOS = 0xDA
    private const val EOI = 0xD9
    private const val APP1 = 0xE1
    private const val TEM = 0x01
    private val RST = 0xD0..0xD7
}
