package app.declutter.data.photos

import app.declutter.domain.model.PhotoReport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PhotoState(
    val isAnalyzing: Boolean = false,
    val done: Int = 0,
    /** 0 while photos are still being listed. */
    val total: Int = 0,
    val report: PhotoReport? = null,
)

/** Runs photo analysis in the application scope, so it continues when the user leaves the screen. */
class PhotoRepository(
    private val analyzer: PhotoAnalyzer,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _state = MutableStateFlow(PhotoState())
    val state: StateFlow<PhotoState> = _state.asStateFlow()

    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(dispatcher) {
            _state.update { it.copy(isAnalyzing = true, done = 0, total = 0) }
            try {
                val photos = analyzer.findPhotos()
                _state.update { it.copy(total = photos.size) }
                val report = analyzer.analyze(
                    photos,
                    isCancelled = { !isActive },
                    onProgress = { done, total -> _state.update { it.copy(done = done, total = total) } },
                )
                if (isActive) _state.update { it.copy(report = report) }
            } finally {
                _state.update { it.copy(isAnalyzing = false) }
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** Drops photos that were moved to the trash; groups left with one photo disappear. */
    fun forget(paths: Collection<String>) {
        if (paths.isEmpty()) return
        val gone = paths.toHashSet()
        _state.update { s ->
            s.copy(
                report = s.report?.let { r ->
                    r.copy(
                        similar = r.similar.map { g -> g.filter { it.path !in gone } }.filter { it.size > 1 },
                        blurry = r.blurry.filter { it.path !in gone },
                    )
                },
            )
        }
    }
}
