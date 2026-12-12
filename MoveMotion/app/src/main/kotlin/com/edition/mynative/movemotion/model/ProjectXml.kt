package com.edition.mynative.movemotion

import android.util.Xml
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Exporta as configurações do projeto em XML. */
object ProjectXml {

    fun write(out: OutputStream, p: Project) {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }

        val s = Xml.newSerializer()
        s.setOutput(out, "UTF-8")
        try {
            s.setFeature("http://xmlpull.org/v1/doc/features.html#indent-output", true)
        } catch (_: Exception) {
            // indentação é opcional
        }
        s.startDocument("UTF-8", true)

        s.startTag(null, "project")
        s.attribute(null, "name", p.name)
        s.attribute(null, "version", "1")

        s.startTag(null, "composition")
        s.attribute(null, "width", p.width.toString())
        s.attribute(null, "height", p.height.toString())
        s.attribute(null, "fps", p.fps.toString())
        s.attribute(null, "defaultLayerSeconds", p.layerSeconds.toString())
        s.attribute(null, "background", String.format("#%06X", p.background and 0xFFFFFF))
        s.endTag(null, "composition")

        s.startTag(null, "layers")
        s.endTag(null, "layers")

        s.startTag(null, "meta")
        s.attribute(null, "createdAt", iso.format(Date(p.createdAt)))
        s.attribute(null, "updatedAt", iso.format(Date(p.updatedAt)))
        s.endTag(null, "meta")

        s.endTag(null, "project")
        s.endDocument()
        s.flush()
    }
}
