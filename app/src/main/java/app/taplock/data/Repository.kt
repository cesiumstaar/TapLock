package app.taplock.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Single source of truth, kept in memory and persisted as JSON in app-private storage.
 * The UI and the blocking service run in the same process and share this object.
 */
object Repository {
    private const val TAG = "TapLockRepo"
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private var file: File? = null
    private val _state = MutableStateFlow(AppData())
    val state: StateFlow<AppData> = _state.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "taplock.json")
        file = f
        if (f.exists()) {
            try {
                _state.value = json.decodeFromString(AppData.serializer(), f.readText())
            } catch (e: Exception) {
                Log.e(TAG, "Could not read saved data; keeping a backup", e)
                f.copyTo(File(context.filesDir, "taplock.corrupt.json"), overwrite = true)
            }
        }
    }

    /** Atomically transforms the state and persists it if it changed. */
    @Synchronized
    fun update(transform: (AppData) -> AppData): AppData {
        val old = _state.value
        val new = transform(old)
        if (new != old) {
            _state.value = new
            save(new)
        }
        return new
    }

    private fun save(data: AppData) {
        val f = file ?: return
        try {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(json.encodeToString(AppData.serializer(), data))
            if (!tmp.renameTo(f)) {
                f.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Could not save data", e)
        }
    }
}
