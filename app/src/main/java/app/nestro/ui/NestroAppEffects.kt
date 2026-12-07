package app.nestro.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import app.nestro.data.UserMemoryEntity

/** Loads project-scoped automatic memories only while the memory page is active. */
@Composable
internal fun MemoryPageLoadEffect(
    page: String,
    activeProjectId: String,
    loadMemories: suspend (String) -> List<UserMemoryEntity>,
    onMemoriesLoaded: (List<UserMemoryEntity>) -> Unit,
    onResetEdits: () -> Unit
) {
    LaunchedEffect(page, activeProjectId) {
        if (page == "memory") {
            onMemoriesLoaded(loadMemories(activeProjectId))
            onResetEdits()
        }
    }
}
