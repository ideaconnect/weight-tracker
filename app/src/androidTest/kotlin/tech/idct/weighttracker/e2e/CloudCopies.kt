package tech.idct.weighttracker.e2e

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Backups another phone wrote, as they lie on the server. */
object CloudCopies {

    private val today: LocalDate get() = LocalDate.now()

    fun entry(date: LocalDate, kg: Double, source: String = "MANUAL"): JSONObject =
        JSONObject().put("date", "$date").put("kg", kg).put("source", source)

    private fun copy(entries: List<JSONObject>, deletedDays: List<LocalDate>, plan: JSONObject) = JSONObject()
        .put("version", 2)
        .put("entries", JSONArray(entries))
        .put("tombstones", JSONArray(deletedDays.map(LocalDate::toString)))
        .put("plan", plan)
        .put("uploadId", "the-old-phone")

    /** Written before the unit was kept. */
    fun inKilograms(): JSONObject = copy(
        entries = (0L..20L).map { entry(today.minusDays(20 - it), 82.5 - it * 0.1) },
        deletedDays = emptyList(),
        plan = JSONObject()
            .put("startDate", "${today.minusDays(20)}").put("startKg", 82.5).put("targetKg", 78.0)
            .put("mode", "BY_DATE").put("targetDate", "${today.plusDays(40)}"),
    )

    /** 312.4 lb today, two days deleted, and a plan at a pace: every field a copy can have. */
    fun inPounds(): JSONObject = copy(
        entries = listOf(
            entry(today.minusDays(9), 143.1530, "HEALTH_CONNECT").put("hcRecordId", "record-9").put("recordedAt", 1_787_000_000_000),
            entry(today.minusDays(1), 141.7922),
            entry(today, 141.7016),
        ),
        deletedDays = listOf(today.minusDays(3), today.minusDays(2)),
        plan = JSONObject()
            .put("startDate", "${today.minusDays(9)}").put("startKg", 143.1530).put("targetKg", 129.2738)
            .put("mode", "AT_PACE").put("targetDate", "${today.plusDays(145)}").put("ratePerWeek", 0.68),
    ).put("celebratedPlanKey", "an-earlier-plan").put("unit", "LB")
}
