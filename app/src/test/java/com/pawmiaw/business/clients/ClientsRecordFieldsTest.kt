package com.pawmiaw.business.clients

import com.pawmiaw.business.API
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A record's fields in the chart (its history and the brief's sources) read as on the record
 * page, never as they are saved. Tests load no tables, so the words here are the English ones.
 */
class ClientsRecordFieldsTest {
    private fun json(text: String) = API.json.parseToJsonElement(text) as JsonObject

    private fun rows(text: String) = ClientsTimelineView.fieldRows(json(text), day = { "day $it" }, dayTime = { "time $it" })

    private fun source(text: String) = ClientsBriefFields.rows(json(text), title = null).associate { it.label to it.value }

    @Test
    fun aSavedChoiceReadsAsItsName() {
        assertEquals(
            listOf("Condition" to "Otitis", "Status" to "Active"),
            rows("""{"status":"active","condition":"Otitis"}"""),
        )
        assertEquals(listOf("Status" to "Monitoring"), rows("""{"status":"monitoring"}"""))
        assertEquals(
            listOf("Route" to "Ear", "Severity" to "Moderate", "Stop Reason" to "Side effects"),
            rows("""{"route":"otic","severity":"moderate","stop_reason":"side_effects"}"""),
        )
    }

    @Test
    fun daysKeepTheChartsFormat() {
        assertEquals(
            listOf("Next Due Date" to "day 2026-11-30", "Resolved Date" to "time 2026-11-30T10:00:00Z"),
            rows("""{"next_due_date":"2026-11-30","resolved_date":"2026-11-30T10:00:00Z"}"""),
        )
    }

    @Test
    fun emptyValuesAreLeftOut() {
        assertTrue(rows("""{"condition":"","status":"  ","route":null,"tags":[],"dose_unit":{}}""").isEmpty())
        assertTrue(ClientsTimelineView.fieldRows(null).isEmpty())
    }

    @Test
    fun twoFieldsWithOneLabelAreBothShown() {
        assertEquals(
            listOf("Next Dose Plan" to "No next dose needed", "Next Dose Plan" to "Next due date known"),
            rows("""{"next_dose_plan":"not_needed","next_due_status":"scheduled"}"""),
        )
    }

    @Test
    fun aSourcesRecordFieldsReadTheSame() {
        val fields = source("""{"payload":{"status":"monitoring","severity":"mild","tags":["not_eating","limping"],"next_due_status":"scheduled"}}""")
        assertTrue(fields.toString(), fields.values.containsAll(listOf("Monitoring", "Mild", "Not eating, Limping", "Next due date known")))
        assertEquals("Next due date known", fields["Next Dose Plan"])
    }

    @Test
    fun whatSomeoneWroteIsNeverChanged() {
        // A hospital order's reason is free text: "@home" here isn't a key's context.
        assertTrue(source("""{"stop_reason":"Call ana@home"}""").containsValue("Call ana@home"))
        assertTrue(source("""{"stop_reason":"other"}""").containsValue("other"))
    }

    @Test
    fun theirWordsAreInSpanish() {
        val table = json(File("src/main/assets/i18n/es/Records.json").readText())
        assertEquals("Activo", table["Active@state"]?.jsonPrimitive?.content)
        for (key in listOf("Status", "Monitoring", "Resolved", "Next Dose Plan", "Severity", "Side effects")) {
            assertTrue(key, table[key]?.jsonPrimitive?.content?.let { it.isNotEmpty() && it != key } == true)
        }
    }
}
