package com.pawmiaw.business.clients

import com.pawmiaw.business.API
import com.pawmiaw.business.PatientAccessRules
import com.pawmiaw.business.records.RecordsAccess
import com.pawmiaw.business.records.RecordsClient
import com.pawmiaw.business.records.RecordsClientPet
import com.pawmiaw.business.records.RecordsFollowUp
import com.pawmiaw.business.records.RecordsMemberRef
import com.pawmiaw.business.records.RecordsRecord
import com.pawmiaw.business.schedule.SchedAppointment
import com.pawmiaw.business.schedule.SchedClient
import com.pawmiaw.business.services.SvcHandling
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The chart: what it offers when reading isn't changing, its alerts, and who opened it. */
class ClientsChartAccessTest {
    private inline fun <reified T> read(json: String): T = API.decode(json.toByteArray())

    private fun chart(viewer: String, more: String = "") =
        read<ClientsChart>("""{"pet":{"id":"p","name":"Milo"},"client":{"id":"c","name":"Ana"},"viewer":$viewer$more}""")

    private fun access(canChange: Boolean?, opensClient: Boolean?, reading: Boolean = false, canSign: Boolean = true) =
        ClientsChartAccess(ClientsChartViewer(canSign = canSign, canChange = canChange, opensClient = opensClient), reading)

    // MARK: What it offers

    @Test
    fun anOlderServersChartIsAsItWas() {
        val older = ClientsChartAccess(chart("""{"seesRecords":true,"canSign":true}""").viewer, reading = false)
        assertTrue(older.changes && older.opensClient && older.changesAsClient)
        assertFalse(older.says || older.seesLog)
        assertTrue(older.opensVisit(ClientsChartVisit("v", assigned = ClientsPersonRef("someone")), everyone = false))
        assertTrue(older.opensVisit(null, everyone = false))
        assertTrue(older.signs(ClientsChartRecord("r", status = "draft")))
        val none = ClientsChartAccess(null, reading = false)
        assertTrue(none.changes && none.opensClient)
        assertFalse(none.seesLog)
    }

    @Test
    fun aColleaguesPatientIsOnlyRead() {
        val access = access(canChange = false, opensClient = false)
        assertFalse(access.changes || access.opensClient || access.changesAsClient)
    }

    @Test
    fun inCareButNotTheirClientOnlyThePetIsTheirsToWriteOn() {
        val access = access(canChange = true, opensClient = false)
        assertTrue(access.changes)
        assertFalse(access.opensClient || access.changesAsClient)
        val theirs = access(canChange = true, opensClient = true)
        assertTrue(theirs.changes && theirs.opensClient && theirs.changesAsClient)
        assertFalse(access(canChange = false, opensClient = true).changesAsClient)
    }

    @Test
    fun theHistoryOpenedFromAVisitOffersNothing() {
        val viewer = ClientsChartViewer(canSign = true, canChange = true, opensClient = true, seesAccessLog = true)
        val access = ClientsChartAccess(viewer, reading = true)
        assertFalse(access.changes || access.opensClient || access.changesAsClient || access.seesLog)
        assertFalse(access.opensVisit(ClientsChartVisit("v", opens = true), everyone = true))
        assertFalse(access.signs(ClientsChartRecord("r", status = "draft", signs = true)))
        assertFalse(access.opensRecord(ClientsChartRecord("r")))
        // On the chart itself, the log is for whoever the server says.
        assertTrue(ClientsChartAccess(viewer, reading = false).seesLog)
        assertFalse(ClientsChartAccess(viewer.copy(seesAccessLog = false), reading = false).seesLog)
    }

    @Test
    fun theServerSaysWhichVisitsOpen() {
        val readOnly = access(canChange = false, opensClient = false)
        assertTrue(readOnly.opensVisit(read<ClientsChartVisit>("""{"id":"v","opens":true,"assigned":{"id":"me"}}"""), everyone = false))
        assertFalse(readOnly.opensVisit(read<ClientsChartVisit>("""{"id":"v","opens":false}"""), everyone = true))
        // Left out: as it was.
        assertTrue(readOnly.opensVisit(read<ClientsChartVisit>("""{"id":"v","assigned":{"id":"someone"}}"""), everyone = false))
        // Only its id is known (an incident's, a consent's).
        assertFalse(readOnly.opensVisit(null, everyone = false))
        assertTrue(readOnly.opensVisit(null, everyone = true))
        assertTrue(access(canChange = true, opensClient = true).opensVisit(null, everyone = false))
    }

    @Test
    fun theServerSaysWhoseDraftIsTheirsToSign() {
        val draft = read<ClientsChartRecord>("""{"id":"r","status":"draft","signs":true}""")
        // Their own draft on a patient they only read is still theirs.
        assertTrue(access(canChange = false, opensClient = false).signs(draft))
        assertFalse(access(canChange = true, opensClient = true).signs(draft.copy(signs = false)))
        // Left out: as it was.
        assertTrue(access(canChange = true, opensClient = true).signs(read("""{"id":"r","status":"draft"}""")))
        // `signs` doesn't speak of the role, the place, or whether it is a draft.
        assertFalse(access(canChange = true, opensClient = true, canSign = false).signs(draft))
        assertFalse(access(canChange = true, opensClient = true).signs(draft.copy(actionable = false)))
        assertFalse(access(canChange = true, opensClient = true).signs(draft.copy(status = "active")))
    }

    @Test
    fun anEarlierFamilysRecordDoesNotEndInNotFound() {
        val record = ClientsChartRecord("r")
        val readOnly = access(canChange = false, opensClient = false)
        assertTrue(readOnly.opensRecord(record))
        assertFalse(readOnly.opensRecord(record.copy(carriedOver = true)))
        assertTrue(access(canChange = true, opensClient = true).opensRecord(record.copy(carriedOver = true)))
    }

    // MARK: Alerts

    @Test
    fun anAllergyIsReadByNameWithNoRecordNorSummary() {
        val desk = chart(
            """{"seesRecords":false,"canChange":true}""",
            ""","summary":null,"alerts":[{"kind":"allergy","label":"Penicilina","detail":null,"source":"clinic","recordId":null},{"kind":"handling","label":"bites"}]""",
        )
        assertNull(desk.summary)
        assertEquals(listOf("Penicilina", "bites"), desk.alerts?.map { it.label })
        assertTrue(desk.alerts!!.all { it.detail == null && it.recordId == null })
        // "No allergies" is only said where the server sends them.
        assertTrue(ClientsChartAccess(desk.viewer, reading = false).says)
    }

    @Test
    fun aHandlingTagReadsInItsWordsWithItsSpanish() {
        assertEquals("Bites", ClientsText.handling("bites"))
        assertEquals("Reactive with dogs", ClientsText.handling("reactive_dogs"))
        // One this version doesn't know is at least readable.
        assertEquals("A New Tag", ClientsText.handling("a_new_tag"))
        val spanish = API.json.parseToJsonElement(File("src/main/assets/i18n/es/Services.json").readText()) as JsonObject
        assertEquals("Muerde", spanish["Bites"]?.jsonPrimitive?.content)
        for (tag in SvcHandling.all) assertTrue(tag, ClientsText.handling(tag) in spanish)
    }

    // MARK: Who opened it

    @Test
    fun eachOpeningSaysWhoWhereAndWhy() {
        val page: ClientsAccessPage = read(
            """{"items":[
                {"id":"1","memberId":"m","name":"Ana","role":"vet","source":"chart","reason":"all","openedAt":"2026-11-30T10:00:00.000Z"},
                {"id":"2","memberId":null,"name":null,"role":"care_staff","source":"file","reason":"care"},
                {"id":"3","memberId":"m","name":" ","role":null,"source":"olfato","reason":"own"},
                {"id":"4","memberId":null,"name":"Luis","role":"a_new_role","source":"a_new_place","reason":"a_new_reason"},
                {"id":"5","role":"receptionist","source":"record","reason":"work"},
                {"id":"6"}
            ],"nextCursor":"6"}""",
        )
        assertEquals("6", page.nextCursor)
        assertEquals(
            listOf("Ana", "Someone no longer on the team", "Unnamed", "Luis", "Someone no longer on the team", "Someone no longer on the team"),
            page.items.map { ClientsAccessText.name(it) },
        )
        assertEquals(
            listOf(
                "Vet · Chart · Sees every patient",
                "Grooming, walking and care · A file · In their care",
                "Olfato AI · One of their clients",
                "Member",
                "Receptionist · A record · Their record or their work",
                "",
            ),
            page.items.map { ClientsAccessText.line(it) },
        )
        assertNull(read<ClientsAccessPage>("""{"items":[]}""").nextCursor)
    }

    @Test
    fun theNextPageFollowsWithNoLineTwice() {
        fun entries(vararg ids: String) = ids.map { ClientsAccessEntry(it) }
        assertEquals(listOf("3", "2", "1"), ClientsAccessText.joined(entries("3", "2"), entries("2", "1")).map { it.id })
        assertEquals(listOf("4"), ClientsAccessText.joined(emptyList(), entries("4")).map { it.id })
    }

    // MARK: A visit whose client isn't theirs

    @Test
    fun aVisitsOwnNamesStandInForAClientThatDoesNotOpen() {
        val visit = SchedAppointment(
            id = "v", providerClientId = "c", providerClientPetId = "p", serviceLabel = "Baño", startsAt = "2026-11-30T10:00:00Z", status = "scheduled",
            clientName = "Ana", clientPhone = "55", petName = "Milo", petSpecies = "dog",
        )
        val client = SchedClient.of(visit)
        assertEquals(listOf("c", "Ana", "55"), listOf(client.id, client.ownerName, client.ownerPhone))
        assertEquals(listOf("p" to "Milo"), client.bookablePets.map { it.id to it.petName })

        val known = RecordsClient.named(id = "c", name = "Ana", householdId = null, pet = RecordsClientPet(id = "p", petName = "Milo"))
        assertEquals("Ana" to listOf("Milo"), known?.ownerName to known?.activePets?.map { it.petName })
        assertNull(RecordsClient.named(id = null, name = "Ana", householdId = null, pet = null))
    }

    @Test
    fun aColleaguesRecordIsReadWithoutItsActions() {
        fun record(member: String?) = RecordsRecord(id = "r", providerClientId = "c", providerClientPetId = "p", assignedMember = member?.let { RecordsMemberRef(id = it) })
        val own = RecordsAccess(viewRecords = true, editRecords = true, signRecords = true, assignSelf = true)
        assertTrue(own.works(record("me"), me = "me"))
        assertFalse(own.works(record("someone"), me = "me", orNobodys = true))
        assertFalse(own.works(record(null), me = "me"))
        assertTrue(own.works(record(null), me = "me", orNobodys = true))
        // Who they are isn't known (the team couldn't be read): as before. Every record: any.
        assertTrue(own.works(record("someone"), me = null))
        assertTrue(own.copy(assignAnyone = true).works(record("someone"), me = "me"))
    }

    @Test
    fun aFollowUpFromARecordTheyDoNotReadIsNotAddedByHandNorALinkToIt() {
        fun followUp(more: String) = read<RecordsFollowUp>("""{"id":"f","providerClientId":"c","providerClientPetId":"p"$more}""")
        val hidden = followUp(""","providerRecordId":"r","note":null,"recordTitle":null""")
        assertTrue(hidden.fromRecord)
        assertFalse(hidden.opensRecord)
        assertNull(hidden.note)
        assertTrue(followUp(""","providerRecordId":"r","recordTitle":"Nota"""").opensRecord)
        assertFalse(followUp("").fromRecord)
    }

    @Test
    fun theServersOwnSentenceIsReadFromItsRefusals() {
        for ((code, sentence) in listOf(
            "patient_read_only" to "Puedes ver este paciente, pero solo su equipo puede cambiarlo",
            "pet_not_open" to "Only someone who sees that pet can put it on this visit",
        )) {
            val refusal = API.errorFrom("""{"error":"$sentence","code":"$code"}""".toByteArray(), 403)
            assertEquals(code to sentence, refusal.code to refusal.message)
        }
        assertEquals("patient_read_only", PatientAccessRules.readOnlyCode)
    }

    // MARK: Spanish

    @Test
    fun everyNewSentenceHasItsSpanish() {
        fun table(name: String) = API.json.parseToJsonElement(File("src/main/assets/i18n/es/$name.json").readText()) as Map<*, *>
        val wanted = mapOf(
            "Clients" to listOf(
                "Who opened this history", "Only the owner and admins see this.", "Nobody has opened it since this log started.", "Someone no longer on the team",
                "Chart", "A record", "A file", "Sees every patient", "One of their clients", "In their care", "Their record or their work",
                "It may have been combined with another record, or it isn’t one of the patients you can see.",
                "No allergies or handling warnings on record. Problems need access to records.",
                "This client may have been combined or removed, or someone else on the team looks after them.",
            ),
            "Team" to listOf(
                "Patient history", "Who sees it", "Could not load this setting.", "All patients", "Only assigned patients", "Until it ends", "Same as the business",
                "All@patients", "Only assigned", "Patients they see", "As the role says: only the pets in their care", "Sees every patient’s history",
                "Sees only the history of their patients", "Their Records list shows only their own", "Grooming, walking and care",
                "See and write the records assigned to them. With only this, their Records list shows only their own.",
                "These roles come with PawMiaw. A role is where each person starts; what one person needs differently is turned on or off on their page.",
                "1 person you had already limited still sees only their patients. Change it in Team.",
                "%d people you had already limited still see only their patients. Change it in Team.",
            ),
            "Home" to listOf("Who sees your patients’ history?", "Choose", "See the allergies, behaviour and care of the pets given to you"),
            "Localizable" to listOf("Grooming, walking and care", "You have no clients of your own yet."),
        )
        for ((name, keys) in wanted) {
            val table = table(name)
            assertEquals(name, emptyList<String>(), keys.filter { it !in table })
        }
    }
}
