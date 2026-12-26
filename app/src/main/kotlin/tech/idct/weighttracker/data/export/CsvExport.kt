package tech.idct.weighttracker.data.export

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/** Section 7 Settings: the history as a file. */
object CsvExport {

    fun filename(today: LocalDate): String = "weight-tracker-$today.csv"

    /** The figures as the app shows them, with a point whatever the phone's language: a comma parts columns. */
    fun text(entries: List<WeightEntry>, unit: WeightUnit): String = buildString {
        appendLine("date,${unit.label},source")
        entries.forEach { appendLine("${it.date},${Units.format(it.kg, unit)},${it.source.name}") }
    }

    /**
     * Whether all of [text] was written. `t` empties the file first: without it a shorter
     * history saved over a longer one leaves the old one's last rows at the end.
     */
    suspend fun write(context: Context, uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "no stream for the file" }
                .use { it.write(text.toByteArray()) }
        }.onFailure { Log.w("CsvExport", "The export was not written", it) }.isSuccess
    }
}
