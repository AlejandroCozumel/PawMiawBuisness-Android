package com.pawmiaw.business.team

import com.pawmiaw.business.API
import com.pawmiaw.business.Hue
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Patient history, Home's card, each person's own setting and the care role. The words are the English ones. */
class TeamPatientAccessTest {
    private inline fun <reified T> read(json: String): T = API.decode(json.toByteArray())

    private fun sent(body: Map<String, Any?>) = API.json.parseToJsonElement(API.jsonBody(body).toString(Charsets.UTF_8)) as JsonObject

    private fun roles(vararg names: String) = names.map { TeamRolePermissions(it, emptyList()) }
    private val before = roles("owner", "admin", "vet", "support_staff", "receptionist")
    private val now = before + roles("care_staff")
    private val reads = listOf("clients.view", "records.view")

    // MARK: Reading

    @Test
    fun theSettingsAreReadWithAnythingMissing() {
        val none: TeamPatientAccess = read("{}")
        assertNull(none.patientAccess)
        assertEquals(7, none.days)
        assertEquals(listOf(0, 3, 7, 14, 30), none.dayChoices(7))
        val all: TeamPatientAccess = read("""{"patientAccess":"all","careDays":14,"careDaysChoices":[0,3,7,14,30],"needsChoice":false,"keptLimited":2}""")
        assertEquals(listOf("all", 14, 2), listOf(all.patientAccess, all.days, all.keptLimited))
        assertNull(read<TeamPatientAccess>("""{"patientAccess":null,"careDays":7,"needsChoice":true}""").patientAccess)
        // Days saved that aren't offered any more are still shown as they are.
        assertEquals(listOf(0, 3, 5, 7), read<TeamPatientAccess>("""{"careDays":5,"careDaysChoices":[7,0,3]}""").dayChoices(5))
    }

    @Test
    fun theTeamIsReadWithAnUnknownRoleOrWithoutTheSetting() {
        val team: List<TeamMember> = read(
            """[{"id":"a","role":"vet"},{"id":"b","role":"care_staff","patientAccess":null},{"id":"c","role":"a_new_role","patientAccess":"a_new_choice","permissionAllow":["a.new_permission"]}]""",
        )
        assertEquals(listOf("vet", "care_staff", "a_new_role"), team.map { it.roleKey })
        assertEquals(listOf(TeamPatientChoice.same, TeamPatientChoice.same, TeamPatientChoice.same), team.map { TeamPatientChoice.of(it.patientAccess) })
        assertEquals("Member", TeamRole.label("a_new_role"))
        assertEquals("", TeamRole.summary("a_new_role"))
        assertEquals(Hue.grey, TeamRole.hue("a_new_role"))
        val answer: TeamRolesResponse = read("""{"roles":[{"role":"a_new_role","permissions":["a.new_permission"]},{"role":"care_staff","permissions":["clients.view"]}]}""")
        assertTrue(TeamRole.hasCareRole(answer.roles))
    }

    // MARK: Home's card

    @Test
    fun homeAsksOnlyOwnersAndAdminsAndOnlyWhileTheChoiceWaits() {
        val waiting: TeamPatientAccess = read("""{"patientAccess":null,"needsChoice":true}""")
        assertTrue(TeamPatientAccess.asks(waiting, isOwnerOrAdmin = true))
        assertFalse(TeamPatientAccess.asks(waiting, isOwnerOrAdmin = false))
        assertFalse(TeamPatientAccess.asks(read("""{"patientAccess":"all","needsChoice":false}"""), isOwnerOrAdmin = true))
        // Nobody on the team it is about, a server that leaves it out, and one without the setting (404).
        assertFalse(TeamPatientAccess.asks(read("""{"patientAccess":null,"needsChoice":false}"""), isOwnerOrAdmin = true))
        assertFalse(TeamPatientAccess.asks(read("""{"patientAccess":null}"""), isOwnerOrAdmin = true))
        assertFalse(TeamPatientAccess.asks(null, isOwnerOrAdmin = true))
    }

    // MARK: The setting

    @Test
    fun onlyWhatChangedIsSaved() {
        val waiting: TeamPatientAccess = read("""{"patientAccess":null,"careDays":7}""")
        assertEquals(emptyMap<String, Any?>(), waiting.changes(null, 7))
        // The days alone don't make the choice.
        assertEquals(mapOf("careDays" to 0), waiting.changes(null, 0))
        assertEquals(mapOf("patientAccess" to "all"), waiting.changes("all", 7))
        val all: TeamPatientAccess = read("""{"patientAccess":"all","careDays":3}""")
        assertEquals(emptyMap<String, Any?>(), all.changes("all", 3))
        assertEquals(mapOf("patientAccess" to "assigned", "careDays" to 30), all.changes("assigned", 30))
    }

    @Test
    fun theDaysAreSaidInWords() {
        assertEquals(listOf("Until it ends", "1 day", "30 days"), listOf(0, 1, 30).map { TeamPatientAccess.daysLabel(it) })
    }

    // MARK: One person

    @Test
    fun onePersonsSettingSaysWhatItMeans() {
        assertEquals(listOf("Same as the business", "All", "Only assigned"), TeamPatientChoice.entries.map { it.label("vet") })
        assertEquals("As the role says: only the pets in their care", TeamPatientChoice.same.label("care_staff"))
        assertEquals(listOf(null, "all", "assigned"), TeamPatientChoice.entries.map { it.value })
        // "As the business" is sent as null, not left out.
        assertEquals(JsonNull, sent(mapOf("patientAccess" to TeamPatientChoice.same.value))["patientAccess"])
    }

    @Test
    fun onlyOwnersAndAdminsSetItForWhoReadsRecordsOnAServerThatHasIt() {
        fun asked(manager: Boolean = true, roles: List<TeamRolePermissions>? = now, role: String = "vet", permissions: List<String> = reads) =
            TeamPatientChoice.asked(manager, roles, role, permissions)
        assertTrue(asked())
        assertTrue(asked(role = "care_staff"))
        assertFalse(asked(manager = false))
        assertFalse(asked(roles = before))
        assertFalse(asked(roles = null))
        assertFalse(asked(role = "owner"))
        assertFalse(asked(role = "admin"))
        assertFalse(asked(permissions = listOf("clients.view")))
    }

    @Test
    fun whoseHistoryTheySeeIsTheirsThenTheirRolesThenTheBusinesss() {
        val all = TeamPatientAccess(patientAccess = "all")
        fun sees(own: String? = null, role: String = "vet", permissions: List<String> = reads, business: TeamPatientAccess? = all) =
            TeamPatientChoice.sees(own, role, permissions, business)
        assertEquals("all", sees())
        assertEquals("assigned", sees(business = TeamPatientAccess(patientAccess = "assigned")))
        assertEquals("assigned", sees(own = "assigned"))
        assertEquals("all", sees(own = "all", role = "care_staff"))
        // The business's choice isn't about the care role, nor a role not known here.
        assertEquals("assigned", sees(role = "care_staff"))
        assertEquals("assigned", sees(role = "a_new_role"))
        // Nothing is claimed: not chosen, not known, an owner or admin, or someone who reads no records.
        assertNull(sees(business = TeamPatientAccess(patientAccess = null)))
        assertNull(sees(business = null))
        assertNull(sees(role = "owner"))
        assertNull(sees(own = "assigned", role = "admin"))
        assertNull(sees(own = "all", permissions = listOf("clients.view")))
        assertNull(sees(own = "all", permissions = listOf("records.view")))
    }

    // MARK: The role

    @Test
    fun theCareRoleIsOfferedOnlyWhereTheServerHasItAndAlwaysShown() {
        assertFalse("care_staff" in TeamRole.choices(before))
        assertFalse("care_staff" in TeamRole.choices(null))
        assertEquals(listOf("admin", "vet", "support_staff", "care_staff", "receptionist"), TeamRole.choices(now))
        assertTrue("care_staff" in TeamRole.choices(null, current = "care_staff"))
        assertFalse("owner" in TeamRole.choices(now, current = "owner"))
        assertEquals("Grooming, walking and care", TeamRole.label("care_staff"))
        assertEquals("paw-print" to Hue.teal, TeamRole.icon("care_staff") to TeamRole.hue("care_staff"))
    }

    @Test
    fun theLinesAboutClientsAndRecordsDoNotSpeakOfTheHistory() {
        assertEquals(
            listOf("Sees only their own clients", "Their Records list shows only their own"),
            TeamPermissions.limits(listOf("clients.view", "clients.assign_self", "records.view", "records.assign_self")),
        )
    }
}
