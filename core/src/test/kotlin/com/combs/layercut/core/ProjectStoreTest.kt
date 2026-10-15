package com.combs.layercut.core

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectStoreTest {
    private val root: File = Files.createTempDirectory("layercut-store").toFile()
    private val store = ProjectStore(root)

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun project(id: String, name: String = "P", updated: Long = 1L): Project {
        val clip = Clip("c", "content://c", ClipType.IMAGE, 0, 0, 2_000, null)
        return Timeline.addClip(Project.empty().copy(id = id, name = name, updatedAtMs = updated), "v0", clip)
    }

    @Test
    fun saveThenLoadRoundTrips() {
        val p = project("abc-1", "Trip")
        store.save(p)
        assertEquals(p, store.load("abc-1"))
    }

    @Test
    fun loadMissingReturnsNull() = assertNull(store.load("nope"))

    @Test
    fun saveReplacesPreviousVersionAndLeavesNoTempFile() {
        store.save(project("p", "One"))
        store.save(project("p", "Two"))
        assertEquals("Two", store.load("p")?.name)
        assertFalse(File(root, "p/project.json.tmp").exists())
    }

    @Test
    fun listIsNewestFirstWithSummaries() {
        store.save(project("old", "Old", updated = 10))
        store.save(project("new", "New", updated = 20))
        val list = store.list()
        assertEquals(listOf("new", "old"), list.map { it.id })
        assertEquals(2_000L, list.first().durationMs)
        assertEquals("New", list.first().name)
    }

    @Test
    fun listSkipsDamagedProjectsAndReportsThem() {
        store.save(project("good"))
        File(root, "bad").mkdirs()
        File(root, "bad/project.json").writeText("{ broken")
        val skipped = mutableListOf<String>()
        assertEquals(listOf("good"), store.list { skipped += it }.map { it.id })
        assertEquals(listOf("bad"), skipped)
    }

    @Test
    fun deleteRemovesProjectAndItsMedia() {
        store.save(project("p"))
        File(store.mediaDir("p"), "still.png").writeText("x")
        assertTrue(store.delete("p"))
        assertFalse(File(root, "p").exists())
        assertFalse(store.delete("p"))
    }

    @Test
    fun idsThatCouldEscapeTheRootAreRefused() {
        assertFailsWith<IllegalArgumentException> { store.load("../etc") }
        assertFailsWith<IllegalArgumentException> { store.save(project("a/b")) }
        assertFailsWith<IllegalArgumentException> { store.delete("") }
    }

    @Test
    fun mediaDirIsCreatedInsideTheProject() {
        val dir = store.mediaDir("p")
        assertTrue(dir.isDirectory)
        assertEquals(File(root, "p/media").canonicalPath, dir.canonicalPath)
    }

    @Test
    fun summaryCarriesTheFirstPictureAsCover() {
        val video = Clip("v", "file:///v.mp4", ClipType.VIDEO, 5_000, 1_000, 3_000, 9_000)
        val early = Clip("i", "file:///i.png", ClipType.IMAGE, 0, 0, 2_000, null)
        val base = Project.empty().copy(id = "cover", updatedAtMs = 1L)
        store.save(Timeline.addClip(Timeline.addClip(base, "v0", video, atMs = 4_000L), "v0", early, atMs = 0L))
        val cover = store.list().single().cover
        assertEquals(ProjectSummary.Cover("file:///i.png", isVideo = false, atMs = 0L), cover)
    }

    @Test
    fun summaryHasNoCoverForAnEmptyProject() {
        store.save(Project.empty().copy(id = "blank", updatedAtMs = 1L))
        assertNull(store.list().single().cover)
    }
}
