package dev.kindly.assistant.data

import android.content.Context
import dev.kindly.assistant.core.RunListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

data class StepRecord(val what: String, val result: String, val verdict: String = "")

data class RunRecord(
    val id: Long,
    val startedAt: Long,
    val request: String,
    val dryRun: Boolean,
    val steps: List<StepRecord> = emptyList(),
    /** Null while the run is still going. */
    val outcome: String? = null,
    /** How long the whole task took, and how much of that was waiting for the model. */
    val totalMillis: Long = 0,
    val modelMillis: Long = 0,
)

/**
 * Everything the assistant was asked and did, newest last. Kept only on this phone, in the app's
 * private storage, and shared by the service (which writes) and the screens (which read).
 */
object ActivityLog : RunListener {
    private const val MAX_RUNS = 100

    private val _runs = MutableStateFlow<List<RunRecord>>(emptyList())
    val runs: StateFlow<List<RunRecord>> = _runs.asStateFlow()

    private val disk = Executors.newSingleThreadExecutor()
    private var file: File? = null
    private var currentId: Long? = null

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val target = File(context.applicationContext.filesDir, "activity.json")
        file = target
        disk.execute {
            val saved = load(target)
            // Anything recorded while loading is newer, so it goes after what was saved.
            _runs.update { (saved + it).takeLast(MAX_RUNS) }
        }
    }

    override fun onStarted(request: String, dryRun: Boolean) {
        val now = System.currentTimeMillis()
        currentId = now
        _runs.update { (it + RunRecord(id = now, startedAt = now, request = request, dryRun = dryRun)).takeLast(MAX_RUNS) }
    }

    override fun onStep(what: String, result: String, verdict: String) =
        edit { it.copy(steps = it.steps + StepRecord(what, result, verdict)) }

    override fun onModelTime(millis: Long) = edit { it.copy(modelMillis = it.modelMillis + millis) }

    override fun onFinished(message: String) {
        edit { it.copy(outcome = message, totalMillis = System.currentTimeMillis() - it.startedAt) }
        currentId = null
        save()
    }

    fun clear() {
        currentId = null
        _runs.value = emptyList()
        save()
    }

    private fun edit(change: (RunRecord) -> RunRecord) {
        val id = currentId ?: return
        _runs.update { list -> list.map { if (it.id == id) change(it) else it } }
    }

    private fun save() {
        val target = file ?: return
        val snapshot = _runs.value
        disk.execute { runCatching { target.writeText(encode(snapshot)) } }
    }

    private fun encode(runs: List<RunRecord>): String {
        val array = JSONArray()
        runs.forEach { run ->
            val steps = JSONArray()
            run.steps.forEach { steps.put(JSONObject().put("what", it.what).put("result", it.result).put("verdict", it.verdict)) }
            array.put(
                JSONObject()
                    .put("id", run.id)
                    .put("startedAt", run.startedAt)
                    .put("request", run.request)
                    .put("dryRun", run.dryRun)
                    .put("steps", steps)
                    .put("outcome", run.outcome ?: JSONObject.NULL)
                    .put("totalMillis", run.totalMillis)
                    .put("modelMillis", run.modelMillis)
            )
        }
        return array.toString()
    }

    private fun load(source: File): List<RunRecord> = runCatching {
        if (!source.exists()) return emptyList()
        val array = JSONArray(source.readText())
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val steps = o.optJSONArray("steps") ?: JSONArray()
            RunRecord(
                id = o.getLong("id"),
                startedAt = o.getLong("startedAt"),
                request = o.getString("request"),
                dryRun = o.optBoolean("dryRun", false),
                steps = (0 until steps.length()).map { j ->
                    val s = steps.getJSONObject(j)
                    StepRecord(s.getString("what"), s.getString("result"), s.optString("verdict", ""))
                },
                // A run that was cut off, for example by the phone restarting, is shown as stopped.
                outcome = if (o.isNull("outcome")) "Stopped." else o.getString("outcome"),
                totalMillis = o.optLong("totalMillis", 0),
                modelMillis = o.optLong("modelMillis", 0),
            )
        }
    }.getOrDefault(emptyList())
}
