package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Janela da "Animação 3D" (botão 3D da tela inicial): renderiza uma cena 2.5D, camadas em profundidades diferentes que
 * se movem em velocidades diferentes quando a câmera anda (paralaxe). Esta é a base: a cena é de demonstração, e a
 * entrada (imagens/camadas) e a saída (vídeo ou objeto no projeto) ainda vão ser definidas.
 * Arraste o dedo para mexer a câmera; "Balanço" liga o movimento automático.
 */
class Render25DActivity : AppCompatActivity() {

    private lateinit var scene: Parallax25View

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scene = Parallax25View(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0612"))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            insets
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B0614"))
            setPadding(dp(6), 0, dp(8), 0)
        }
        bar.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            setBackgroundResource(android.R.color.transparent)
            contentDescription = "Voltar"
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(48)))
        bar.addView(TextView(this).apply {
            text = "Animação 3D · 2.5D"
            setTextColor(Color.WHITE)
            textSize = 16f
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        root.addView(scene, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0614"))
            setPadding(dp(10), dp(6), dp(10), dp(8))
        }
        bottom.addView(TextView(this).apply {
            text = "Arraste para mexer a câmera. As camadas mais perto andam mais que as de longe."
            setTextColor(Color.parseColor("#B9B0C9"))
            textSize = 12f
        })
        val sway = Button(this).apply {
            fun paint() {
                val d = GradientDrawable()
                d.cornerRadius = dp(12).toFloat()
                d.setColor(Color.parseColor(if (scene.sway) "#5B2E96" else "#1A1030"))
                d.setStroke(dp(if (scene.sway) 2 else 1), Color.parseColor(if (scene.sway) "#D63FF0" else "#3B1766"))
                background = d
                text = if (scene.sway) "Balanço: ligado" else "Balanço: desligado"
                setTextColor(Color.WHITE)
                isAllCaps = false
                stateListAnimator = null
            }
            paint()
            setOnClickListener {
                scene.sway = !scene.sway
                paint()
            }
        }
        bottom.addView(sway, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(6) })
        root.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
    }
}

/** Cena 2.5D de demonstração: cada camada tem uma profundidade (0 = longe, 1 = perto) que decide o quanto ela se move. */
class Parallax25View(context: Context) : View(context) {

    var sway = true
        set(v) {
            field = v
            if (v) postInvalidateOnAnimation()
        }

    private var camX = 0f
    private var camY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var t0 = System.nanoTime()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private class Layer(val depth: Float, val build: (Int, Int) -> Path, val color: Int)

    private var layers: List<Layer> = emptyList()

    private fun hills(w: Int, h: Int, base: Float, amp: Float, freq: Float, phase: Float): Path {
        val p = Path()
        p.moveTo(-w * 0.3f, h * 1.3f)
        var x = -w * 0.3f
        while (x <= w * 1.3f) {
            p.lineTo(x, h * (base - amp * (0.5f + 0.5f * sin(x / w * freq * 2f * PI.toFloat() + phase))))
            x += w / 40f
        }
        p.lineTo(w * 1.3f, h * 1.3f)
        p.close()
        return p
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layers = listOf(
            Layer(0.18f, { a, b -> hills(a, b, 0.62f, 0.22f, 1.2f, 0.4f) }, 0xFF3B2A6B.toInt()),
            Layer(0.38f, { a, b -> hills(a, b, 0.72f, 0.16f, 1.8f, 2.0f) }, 0xFF2C2054.toInt()),
            Layer(0.62f, { a, b -> hills(a, b, 0.82f, 0.12f, 2.6f, 4.1f) }, 0xFF1E1540.toInt()),
            Layer(0.95f, { a, b -> hills(a, b, 0.98f, 0.10f, 3.3f, 1.3f) }, 0xFF100A26.toInt())
        )
    }

    override fun onDraw(c: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val sx: Float
        val sy: Float
        if (sway) {
            val t = (System.nanoTime() - t0) / 1e9f
            sx = camX + 0.55f * sin(t * 0.9f)
            sy = camY + 0.25f * sin(t * 0.6f + 1f)
        } else {
            sx = camX
            sy = camY
        }
        val range = min(w, h) * 0.12f
        // céu (o mais longe, quase não mexe)
        paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF140A3A.toInt(), 0xFFB04BD6.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        // sol e estrelas
        drawAt(c, 0.05f, sx, sy, range) {
            paint.color = 0xFFFFD0F5.toInt()
            c.drawCircle(w * 0.72f, h * 0.28f, min(w, h) * 0.09f, paint)
            paint.color = 0x88FFFFFF.toInt()
            for (i in 0 until 24) {
                c.drawCircle(((i * 97) % 100) / 100f * w, ((i * 53) % 45) / 100f * h, 1.6f + (i % 3), paint)
            }
        }
        // camadas de morros
        for (l in layers) {
            drawAt(c, l.depth, sx, sy, range) {
                paint.color = l.color
                c.drawPath(l.build(w, h), paint)
            }
            // um "personagem" no meio da profundidade
            if (l.depth == 0.38f) {
                drawAt(c, 0.5f, sx, sy, range) {
                    paint.color = 0xFFFFD24D.toInt()
                    c.drawCircle(w * 0.35f, h * 0.62f, min(w, h) * 0.06f, paint)
                    paint.color = 0xFF2A1060.toInt()
                    c.drawCircle(w * 0.335f, h * 0.605f, min(w, h) * 0.01f, paint)
                }
            }
        }
        if (sway) postInvalidateOnAnimation()
    }

    /** Desenha com o deslocamento da profundidade [depth]: perto anda mais, longe quase fica parado. */
    private inline fun drawAt(c: Canvas, depth: Float, sx: Float, sy: Float, range: Float, body: () -> Unit) {
        c.save()
        val z = 1f + 0.06f * depth
        c.translate(width / 2f - sx * range * depth, height / 2f - sy * range * depth)
        c.scale(z, z)
        c.translate(-width / 2f, -height / 2f)
        body()
        c.restore()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = e.x
                lastY = e.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val k = 2f / max(1, min(width, height))
                camX = (camX - (e.x - lastX) * k).coerceIn(-1.5f, 1.5f)
                camY = (camY - (e.y - lastY) * k).coerceIn(-1.5f, 1.5f)
                lastX = e.x
                lastY = e.y
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
