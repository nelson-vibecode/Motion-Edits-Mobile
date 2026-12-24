package com.edition.mynative.movemotion

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.edition.mynative.movemotion.databinding.ActivityEditorBinding

class EditorActivity : AppCompatActivity() {

    private var _binding: ActivityEditorBinding? = null
    private val binding: ActivityEditorBinding
        get() = checkNotNull(_binding) { "Activity has been destroyed" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        _binding = ActivityEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        supportFragmentManager.setFragmentResultListener(
            NewProjectSheet.RESULT_KEY, this
        ) { _, result ->
            val project = ProjectStore.create(
                ctx = this,
                name = uniqueName(result.getString("name").orEmpty()),
                width = result.getInt("width"),
                height = result.getInt("height"),
                fps = result.getInt("fps"),
                layerSeconds = result.getInt("layerSeconds"),
                background = result.getInt("background")
            )
            startActivity(ProjectActivity.newIntent(this, project.id))
        }

        com.edition.mynative.movemotion.engine.FxSettings.load(this)
        binding.btn3d.setOnClickListener {
            android.widget.Toast.makeText(this, "Animação 3D: em breve", android.widget.Toast.LENGTH_SHORT).show()
        }
        binding.btnInfo.setOnClickListener {
            startActivity(android.content.Intent(this, InfoActivity::class.java))
        }
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnProjects.setOnClickListener {
            startActivity(Intent(this, ProjectsActivity::class.java))
        }

        binding.btnAdd.setOnClickListener {
            if (supportFragmentManager.findFragmentByTag(NewProjectSheet.TAG) == null) {
                NewProjectSheet().show(supportFragmentManager, NewProjectSheet.TAG)
            }
        }
    }

    /** "Novo projeto" vira "Novo projeto 1", "Novo projeto 2"... */
    private fun uniqueName(name: String): String {
        val default = getString(R.string.new_project)
        if (name != default) return name
        val prefs = getSharedPreferences("projects", MODE_PRIVATE)
        val n = prefs.getInt("counter", 0) + 1
        prefs.edit().putInt("counter", n).apply()
        return "$default $n"
    }

    override fun onDestroy() {
        super.onDestroy()
        _binding = null
    }
}
