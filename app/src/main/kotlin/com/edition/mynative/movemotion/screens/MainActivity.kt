package com.edition.mynative.movemotion

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.appcompat.app.AppCompatActivity
import com.edition.mynative.movemotion.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private var _binding: ActivityMainBinding? = null
    private val binding: ActivityMainBinding
        get() = checkNotNull(_binding) { "Activity has been destroyed" }

    private var introAnimator: AnimatorSet? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        _binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnStart.setOnClickListener {
            startActivity(Intent(this, EditorActivity::class.java))
            finish()
        }

        playIntro()
    }

    /** Intro de exatamente 4 segundos; ao terminar, mostra o botão Iniciar. */
    private fun playIntro() {
        val d = resources.displayMetrics.density
        val slide = 160f * d

        binding.txtMove.translationX = -slide
        binding.txtMotion.translationX = slide
        binding.progressBar.pivotX = 0f

        val moveIn = ObjectAnimator.ofFloat(binding.txtMove, View.TRANSLATION_X, -slide, 0f)
        val moveFade = ObjectAnimator.ofFloat(binding.txtMove, View.ALPHA, 0f, 1f)
        val motionIn = ObjectAnimator.ofFloat(binding.txtMotion, View.TRANSLATION_X, slide, 0f)
        val motionFade = ObjectAnimator.ofFloat(binding.txtMotion, View.ALPHA, 0f, 1f)
        val titleSet = AnimatorSet().apply {
            playTogether(moveIn, moveFade, motionIn, motionFade)
            duration = 1400
            interpolator = DecelerateInterpolator(2f)
        }

        val tagline = ObjectAnimator.ofFloat(binding.txtTagline, View.ALPHA, 0f, 1f).apply {
            startDelay = 1400
            duration = 800
        }

        // Barra de progresso cobre os 4s inteiros
        val progress = ObjectAnimator.ofFloat(binding.progressBar, View.SCALE_X, 0f, 1f).apply {
            duration = 4000
            interpolator = LinearInterpolator()
        }

        introAnimator = AnimatorSet().apply {
            playTogether(titleSet, tagline, progress)
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) showStartButton()
                }
            })
            start()
        }
    }

    private fun showStartButton() {
        val b = _binding ?: return
        b.btnStart.apply {
            visibility = View.VISIBLE
            isEnabled = true
            translationY = 40f * resources.displayMetrics.density
            animate().alpha(1f).translationY(0f).setDuration(500).start()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        introAnimator?.cancel()
        introAnimator = null
        _binding = null
    }

    external fun stringFromJNI(): String

    companion object {
        // Used to load the 'myapplication' library on application startup.
        init {
            System.loadLibrary("myapplication")
        }
    }
}
