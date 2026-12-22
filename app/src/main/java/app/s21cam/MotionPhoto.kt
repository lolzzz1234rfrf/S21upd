package app.s21cam

import java.io.ByteArrayOutputStream

/**
 * Monta uma "Motion Photo" no formato do Google: JPEG com XMP + MP4 colado no final.
 * Abre animada no Google Fotos (a Galeria da Samsung pode ou não animar).
 */
object MotionPhoto {
    fun build(jpeg: ByteArray, mp4: ByteArray, presentationUs: Long): ByteArray {
        val bom = '\uFEFF'
        val xmp = """<?xpacket begin="$bom" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="S21Cam">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
    xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
    xmlns:Container="http://ns.google.com/photos/1.0/container/"
    xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
    GCamera:MotionPhoto="1"
    GCamera:MotionPhotoVersion="1"
    GCamera:MotionPhotoPresentationTimestampUs="$presentationUs">
   <Container:Directory>
    <rdf:Seq>
     <rdf:li rdf:parseType="Resource">
      <Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/>
     </rdf:li>
     <rdf:li rdf:parseType="Resource">
      <Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="${mp4.size}" Item:Padding="0"/>
     </rdf:li>
    </rdf:Seq>
   </Container:Directory>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
<?xpacket end="w"?>"""

        val header = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)
        val body = xmp.toByteArray(Charsets.UTF_8)
        val len = 2 + header.size + body.size

        val out = ByteArrayOutputStream(jpeg.size + mp4.size + len + 4)
        out.write(jpeg, 0, 2)                 // SOI (FF D8)
        out.write(0xFF); out.write(0xE1)      // APP1
        out.write(len shr 8); out.write(len and 0xFF)
        out.write(header); out.write(body)
        out.write(jpeg, 2, jpeg.size - 2)     // resto do JPEG
        out.write(mp4)                        // vídeo no final do arquivo
        return out.toByteArray()
    }
}
