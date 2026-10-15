package com.combs.layercut.core

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** What the project list shows. Cheap to build from a saved project. */
data class ProjectSummary(
    val id: String,
    val name: String,
    val updatedAtMs: Long,
    val durationMs: Long,
    /** The first picture in the project, used as its cover. Null when the project has no picture yet. */
    val cover: Cover? = null,
) {
    /** A still to show for a project: [uri] is the media file, and [isVideo] says to grab a frame from it. */
    data class Cover(val uri: String, val isVideo: Boolean, val atMs: Long)
}

/** The earliest picture clip on the visual tracks, or null when there is none. */
fun Project.coverOrNull(): ProjectSummary.Cover? = tracks
    .filter { it.kind == TrackKind.VISUAL }
    .flatMap { it.clips }
    .filter { it.type == ClipType.VIDEO || it.type == ClipType.IMAGE }
    .minByOrNull { it.timelineStartMs }
    ?.let { ProjectSummary.Cover(it.uri, it.type == ClipType.VIDEO, it.sourceInMs) }

/**
 * Saves projects as `<root>/<id>/project.json`. Media the project owns (freeze frames, voiceovers)
 * lives in `<root>/<id>/media`. Writes are atomic so a crash mid-save keeps the last good file.
 */
class ProjectStore(private val root: File) {
    /** Newest first. Unreadable projects are skipped and reported through [onSkipped]. */
    fun list(onSkipped: (String) -> Unit = {}): List<ProjectSummary> {
        val dirs = root.listFiles { file -> file.isDirectory && ID_PATTERN.matches(file.name) } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            try {
                val project = load(dir.name) ?: return@mapNotNull null
                ProjectSummary(project.id, project.name, project.updatedAtMs, project.durationMs, project.coverOrNull())
            } catch (e: ProjectFormatException) {
                onSkipped(dir.name)
                null
            }
        }.sortedByDescending { it.updatedAtMs }
    }

    /** Null when the project does not exist. @throws ProjectFormatException when the file is damaged. */
    fun load(id: String): Project? {
        val file = projectFile(id)
        if (!file.isFile) return null
        return ProjectJson.decode(file.readText(Charsets.UTF_8))
    }

    /** @throws IOException when the file cannot be written. */
    fun save(project: Project) {
        val dir = projectDir(project.id)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create project folder.")
        val target = File(dir, PROJECT_FILE)
        val temp = File(dir, "$PROJECT_FILE.tmp")
        temp.writeText(ProjectJson.encode(project), Charsets.UTF_8)
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** Removes the project and everything it owns. Returns false when it did not exist. */
    fun delete(id: String): Boolean {
        val dir = projectDir(id)
        return dir.isDirectory && dir.deleteRecursively()
    }

    /** Folder for media the project owns. Created on demand. */
    fun mediaDir(id: String): File {
        val dir = File(projectDir(id), MEDIA_DIR)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create media folder.")
        return dir
    }

    private fun projectFile(id: String) = File(projectDir(id), PROJECT_FILE)

    /** Ids become folder names, so anything that is not a plain token is refused. */
    private fun projectDir(id: String): File {
        require(ID_PATTERN.matches(id)) { "Invalid project id." }
        return File(root, id)
    }

    companion object {
        const val PROJECT_FILE = "project.json"
        const val MEDIA_DIR = "media"
        private val ID_PATTERN = Regex("[A-Za-z0-9-]{1,64}")
    }
}
