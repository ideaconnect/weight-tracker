package tech.idct.weighttracker.data.export

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate
import java.util.Locale

/** The exported file: one row a day, in the unit the app shows. */
class CsvExportTest {

    private val phone = Locale.getDefault()

    @After
    fun putTheLanguageBack() = Locale.setDefault(phone)

    private val entries = listOf(
        WeightEntry(LocalDate.parse("2026-08-26"), 92.4f, EntrySource.HEALTH_CONNECT),
        WeightEntry(LocalDate.parse("2026-08-27"), 92f, EntrySource.MANUAL),
    )

    @Test
    fun `a decimal comma would part the columns`() {
        for (language in listOf("en-US", "pl-PL", "de-DE", "ar-EG")) {
            Locale.setDefault(Locale.forLanguageTag(language))
            assertEquals(
                language,
                "date,kg,source\n2026-08-26,92.4,HEALTH_CONNECT\n2026-08-27,92.0,MANUAL\n",
                CsvExport.text(entries, WeightUnit.KG),
            )
            assertEquals(
                language,
                "date,lb,source\n2026-08-26,203.7,HEALTH_CONNECT\n2026-08-27,202.8,MANUAL\n",
                CsvExport.text(entries, WeightUnit.LB),
            )
            assertEquals("weight-tracker-2026-08-27.csv", CsvExport.filename(LocalDate.parse("2026-08-27")))
        }
    }

    @Test
    fun `nothing logged is a file with only the names of the columns`() {
        assertEquals("date,kg,source\n", CsvExport.text(emptyList(), WeightUnit.KG))
    }
}
