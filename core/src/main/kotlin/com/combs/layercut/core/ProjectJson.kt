package com.combs.layercut.core

import kotlinx.serialization.json.Json

/** Raised when a saved project cannot be read. The message is safe to log and does not include file contents. */
class ProjectFormatException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** Reads and writes projects as JSON. Unknown keys are ignored so older apps can open newer files. */
object ProjectJson {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(project: Project): String = json.encodeToString(Project.serializer(), project)

    /** @throws ProjectFormatException when the text is not a valid project. */
    fun decode(text: String): Project {
        val project = try {
            json.decodeFromString(Project.serializer(), text)
        } catch (e: IllegalArgumentException) {
            throw ProjectFormatException("Project file is not valid.", e)
        }
        if (project.schemaVersion > Project.SCHEMA_VERSION) {
            throw ProjectFormatException("Project was saved by a newer version of the app.")
        }
        return project
    }
}
