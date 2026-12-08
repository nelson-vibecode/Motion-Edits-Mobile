package com.edition.mynative.movemotion

import android.os.Bundle
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.edition.mynative.movemotion.databinding.ActivityProjectsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Lista de projetos salvos: tocar abre; os 3 pontinhos exportam ou excluem. */
class ProjectsActivity : AppCompatActivity() {

    private var _binding: ActivityProjectsBinding? = null
    private val binding: ActivityProjectsBinding
        get() = checkNotNull(_binding) { "Activity has been destroyed" }

    private lateinit var adapter: ProjectAdapter
    private var pendingXml: Project? = null

    private val createXml = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/xml")
    ) { uri ->
        val project = pendingXml
        pendingXml = null
        if (uri != null && project != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { ProjectXml.write(it, project) }
                    ?: error("sem saída")
                toast(R.string.xml_exported)
            } catch (e: Exception) {
                toast(R.string.export_failed)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        _binding = ActivityProjectsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = ProjectAdapter(
            onOpen = { startActivity(ProjectActivity.newIntent(this, it.id)) },
            onMore = { anchor, project -> showMenu(anchor, project) }
        )
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val projects = ProjectStore.all(this)
        adapter.submitList(projects)
        binding.txtEmpty.visibility = if (projects.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showMenu(anchor: View, project: Project) {
        PopupMenu(this, anchor).apply {
            menu.add(0, MENU_MP4, 0, R.string.menu_export_mp4)
            menu.add(0, MENU_GIF, 1, R.string.menu_export_gif)
            menu.add(0, MENU_XML, 2, R.string.menu_export_xml)
            menu.add(0, MENU_DELETE, 3, R.string.menu_delete)
            setOnMenuItemClickListener {
                when (it.itemId) {
                    MENU_MP4 -> {
                        val act = this@ProjectsActivity
                        Mp4Exporter.runWithDialog(act, project, ProjectStore.loadLayers(act, project.id))
                    }
                    MENU_GIF -> toast(R.string.export_gif_soon)
                    MENU_XML -> exportXml(project)
                    MENU_DELETE -> confirmDelete(project)
                }
                true
            }
            show()
        }
    }

    private fun exportXml(project: Project) {
        pendingXml = project
        val safe = project.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "projeto" }
        createXml.launch("$safe.xml")
    }

    private fun confirmDelete(project: Project) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_title)
            .setMessage(getString(R.string.delete_message, project.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.menu_delete) { _, _ ->
                ProjectStore.delete(this, project.id)
                refresh()
            }
            .show()
    }

    private fun toast(resId: Int) = Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        super.onDestroy()
        _binding?.list?.adapter = null
        _binding = null
    }

    private companion object {
        const val MENU_MP4 = 1
        const val MENU_GIF = 2
        const val MENU_XML = 3
        const val MENU_DELETE = 4
    }
}
