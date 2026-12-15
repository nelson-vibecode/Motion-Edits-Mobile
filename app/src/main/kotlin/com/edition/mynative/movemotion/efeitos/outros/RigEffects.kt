package com.edition.mynative.movemotion

/**
 * Rig: transforma o objeto num boneco articulado. O usuário recorta as partes do corpo, posiciona as juntas e
 * arrasta o boneco no preview; cada junta é uma propriedade (ângulo) que pode ter keyframes. A deformação roda
 * na GPU (ver GlDrawer: cada parte é desenhada com a própria matriz). Sem as partes recortadas, não faz nada.
 */
abstract class RigEffectBase(override val id: String, private val template: Int) : EffectDef {
    override val rigTemplate get() = template
    override val timeVarying get() = false

    override val params: List<ParamSpec> by lazy {
        val l = ArrayList<ParamSpec>()
        l.add(ParamSpec("Mover X", -300f, 300f, 0f, 0.1f, 1, "%", pairedWithNext = true))
        l.add(ParamSpec("Mover Y", -300f, 300f, 0f, 0.1f, 1, "%"))
        l.add(ParamSpec("Girar tudo", -360f, 360f, 0f, 0.1f, 1, "°"))
        l.add(ParamSpec("Tamanho", 5f, 400f, 100f, 0.1f, 1, "%"))
        val parts = RigTemplates.parts(template)
        // por parte: girar, mover X/Y, escala — ficam escondidos; são editados direto no preview
        for (k in 1 until parts.size) {
            val n = parts[k].name
            l.add(ParamSpec("$n · girar", -360f, 360f, 0f, 0.1f, 1, "°", hidden = true))
            l.add(ParamSpec("$n · mover X", -300f, 300f, 0f, 0.1f, 1, "%", hidden = true))
            l.add(ParamSpec("$n · mover Y", -300f, 300f, 0f, 0.1f, 1, "%", hidden = true))
            l.add(ParamSpec("$n · escala", 1f, 400f, 100f, 0.1f, 1, "%", hidden = true))
        }
        l
    }

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()
}

object RigHumanEffect : RigEffectBase("rig_human", 0)

object RigStickEffect : RigEffectBase("rig_stick", 1)
