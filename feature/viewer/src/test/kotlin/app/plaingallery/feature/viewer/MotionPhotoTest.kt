package app.plaingallery.feature.viewer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionPhotoTest {
    private fun xmp(description: String, body: String = "") = """
        <x:xmpmeta xmlns:x="adobe:ns:meta/">
          <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
            <rdf:Description rdf:about=""
                xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                xmlns:Camera="http://ns.google.com/photos/1.0/camera/"
                xmlns:Container="http://ns.google.com/photos/1.0/container/"
                xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
                $description>
              $body
            </rdf:Description>
          </rdf:RDF>
        </x:xmpmeta>
    """.trimIndent()

    private fun directory(vararg items: String) = """
        <Container:Directory>
          <rdf:Seq>
            ${items.joinToString("\n") { """<rdf:li rdf:parseType="Resource">$it</rdf:li>""" }}
          </rdf:Seq>
        </Container:Directory>
    """.trimIndent()

    private val primary = """<Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/>"""

    @Test
    fun `Motion Photo 1_0 video item runs to the end of the file`() {
        val xml = xmp(
            """Camera:MotionPhoto="1" Camera:MotionPhotoVersion="1" Camera:MotionPhotoPresentationTimestampUs="1234"""",
            directory(primary, """<Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="2000" Item:Padding="0"/>"""),
        )
        assertEquals(EmbeddedVideo(start = 3000, length = 2000), MotionPhoto.parse(xml, fileLength = 5000))
    }

    @Test
    fun `items after the video are skipped, items before it are not counted`() {
        val gainMap = """<Container:Item Item:Mime="image/jpeg" Item:Semantic="GainMap" Item:Length="300"/>"""
        val video = """<Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="2000"/>"""
        val before = xmp("""GCamera:MotionPhoto="1"""", directory(primary, gainMap, video))
        assertEquals(EmbeddedVideo(3000, 2000), MotionPhoto.parse(before, 5000))
        val after = xmp("""GCamera:MotionPhoto="1"""", directory(primary, video, gainMap))
        assertEquals(EmbeddedVideo(2700, 2000), MotionPhoto.parse(after, 5000))
    }

    @Test
    fun `values written as child elements`() {
        val xml = xmp(
            "",
            """
            <Camera:MotionPhoto>1</Camera:MotionPhoto>
            <Container:Directory><rdf:Seq>
              <rdf:li rdf:parseType="Resource"><Container:Item><Item:Mime>image/jpeg</Item:Mime><Item:Semantic>Primary</Item:Semantic></Container:Item></rdf:li>
              <rdf:li rdf:parseType="Resource"><Container:Item><Item:Mime>video/mp4</Item:Mime><Item:Semantic>MotionPhoto</Item:Semantic><Item:Length>1500</Item:Length></Container:Item></rdf:li>
            </rdf:Seq></Container:Directory>
            """.trimIndent(),
        )
        assertEquals(EmbeddedVideo(8500, 1500), MotionPhoto.parse(xml, 10_000))
    }

    @Test
    fun `MicroVideo offset counts from the end of the file`() {
        val xml = xmp("""GCamera:MicroVideo="1" GCamera:MicroVideoVersion="1" GCamera:MicroVideoOffset="4096" GCamera:MicroVideoPresentationTimestampUs="0"""")
        assertEquals(EmbeddedVideo(start = 6000, length = 4096), MotionPhoto.parse(xml, fileLength = 10_096))
    }

    @Test
    fun `MotionPhotoVideoOffset without a directory`() {
        val xml = xmp("""GCamera:MotionPhoto="1" GCamera:MotionPhotoVideoOffset='700'""")
        assertEquals(EmbeddedVideo(300, 700), MotionPhoto.parse(xml, 1000))
    }

    @Test
    fun `not a motion photo`() {
        assertNull(MotionPhoto.parse(xmp("""Camera:MotionPhoto="0" Camera:MicroVideoOffset="100""""), 1000))
        assertNull(MotionPhoto.parse(xmp("""GCamera:MicroVideo="0" GCamera:MicroVideoOffset="100""""), 1000))
        // An Ultra HDR photo also has a container directory, but no motion flag.
        assertNull(MotionPhoto.parse(xmp("", directory(primary, """<Container:Item Item:Mime="image/jpeg" Item:Semantic="GainMap" Item:Length="300"/>""")), 1000))
        assertNull(MotionPhoto.parse("", 1000))
    }

    @Test
    fun `offsets that do not fit the file are rejected`() {
        assertNull(MotionPhoto.parse(xmp("""GCamera:MicroVideo="1" GCamera:MicroVideoOffset="1000""""), 1000))
        assertNull(MotionPhoto.parse(xmp("""GCamera:MicroVideo="1" GCamera:MicroVideoOffset="0""""), 1000))
        assertNull(MotionPhoto.parse(xmp("""GCamera:MicroVideo="1" GCamera:MicroVideoOffset="abc""""), 1000))
        val tooLong = xmp("""Camera:MotionPhoto="1"""", directory(primary, """<Container:Item Item:Mime="video/mp4" Item:Length="5000"/>"""))
        assertNull(MotionPhoto.parse(tooLong, 1000))
    }

    @Test
    fun `MP4 header check`() {
        assertTrue(MotionPhoto.isMp4(byteArrayOf(0, 0, 0, 0x18) + "ftypmp42".toByteArray()))
        assertFalse(MotionPhoto.isMp4("ÿØÿáabcd".toByteArray(Charsets.ISO_8859_1)))
        assertFalse(MotionPhoto.isMp4(ByteArray(4)))
    }

    @Test
    fun `reads XMP from the JPEG APP1 segment and finds the video in the file`() {
        val xml = xmp("""GCamera:MicroVideo="1" GCamera:MicroVideoOffset="12"""")
        val video = byteArrayOf(0, 0, 0, 12) + "ftypisom".toByteArray()
        val file = jpeg(segment(0xE0, "JFIF\u0000".toByteArray()), segment(0xE1, "Exif\u0000\u0000".toByteArray()), xmpSegment(xml)) + video

        val read = JpegXmp.read(ByteArrayInputStream(file))
        assertEquals(xml, read)
        val range = MotionPhoto.parse(read!!, file.size.toLong())!!
        assertArrayEquals(video, file.copyOfRange(range.start.toInt(), (range.start + range.length).toInt()))
        assertTrue(MotionPhoto.isMp4(file.copyOfRange(range.start.toInt(), range.start.toInt() + 8)))
    }

    @Test
    fun `no XMP before the image data, or not a JPEG`() {
        assertNull(JpegXmp.read(ByteArrayInputStream(jpeg(segment(0xE0, "JFIF\u0000".toByteArray())))))
        assertNull(JpegXmp.read(ByteArrayInputStream("\u0089PNG\r\n".toByteArray(Charsets.ISO_8859_1))))
        assertNull(JpegXmp.read(ByteArrayInputStream(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0x10))))
    }

    private fun segment(marker: Int, payload: ByteArray): ByteArray {
        val length = payload.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (length shr 8).toByte(), length.toByte()) + payload
    }

    private fun xmpSegment(xml: String) = segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + xml.toByteArray())

    /** SOI, the given segments, then the start of scan and some image data. */
    private fun jpeg(vararg segments: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        segments.forEach { write(it) }
        write(segment(0xDA, ByteArray(10)))
        write(ByteArray(100) { 0x55 })
        write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
    }.toByteArray()
}
