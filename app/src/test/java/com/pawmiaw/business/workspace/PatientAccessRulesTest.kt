package com.pawmiaw.business

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a screen offers someone by whose patients they see (docs/patient-access.md in PawMiawIos). */
class PatientAccessRulesTest {
    private val care = listOf(
        "appointments.view", "appointments.edit", "appointments.assign_self", "appointments.check_in", "appointments.complete",
        "clients.view", "clients.assign_self", "notifications.appointments", "olfato.chat",
    )
    private val vet = care + listOf("records.view", "records.assign_self")

    @Test
    fun theCareRoleAsItComesHasOnlyThePetsGivenToIt() {
        assertTrue(PatientAccessRules.onlyOwnCare("care_staff", care))
        for (more in listOf("records.view", "appointments.assign_anyone", "stays.view", "hospital.view")) {
            assertFalse(more, PatientAccessRules.onlyOwnCare("care_staff", care + more))
        }
        // Nobody else changes, on any server: not even with the same permissions, nor a role not known here.
        for (role in listOf("vet", "support_staff", "receptionist", "owner", "a_new_role", null)) assertFalse("$role", PatientAccessRules.onlyOwnCare(role, care))
    }

    @Test
    fun aVisitsClientIsALinkOnlyForWhoHasClients() {
        assertFalse(PatientAccessRules.linksToClients("care_staff", care))
        assertTrue(PatientAccessRules.linksToClients("care_staff", care + "clients.assign_anyone"))
        assertTrue(PatientAccessRules.linksToClients("vet", vet))
        // Reading every patient without any clients: nothing to open.
        assertFalse(PatientAccessRules.linksToClients("vet", listOf("clients.view", "records.view")))
        assertFalse(PatientAccessRules.linksToClients("vet", listOf("clients.assign_anyone")))
    }

    @Test
    fun aVisitNobodyTookDoesNotLeadTheCareRoleToAChart() {
        assertTrue(PatientAccessRules.opensChart("care_staff", care, taken = true))
        assertFalse(PatientAccessRules.opensChart("care_staff", care, taken = false))
        assertTrue(PatientAccessRules.opensChart("vet", vet, taken = false))
        // A chart opens with clients.view alone: whose is the server's to say.
        assertTrue(PatientAccessRules.opensChart("vet", listOf("clients.view"), taken = false))
        assertFalse(PatientAccessRules.opensChart("vet", listOf("records.view"), taken = true))
    }

    @Test
    fun onlyWhoSeesEveryClientKnowsTheBusinessHasNone() {
        val everyone = listOf("clients.view", "clients.assign_anyone")
        assertTrue(PatientAccessRules.businessHasNoClients(0, everyone))
        assertFalse(PatientAccessRules.businessHasNoClients(1, everyone))
        // Not known (still reading, or it couldn't be read).
        assertFalse(PatientAccessRules.businessHasNoClients(null, everyone))
        // None of their own: the care role, a vet who reads every patient, and who lists no clients.
        for (theirs in listOf(care, vet, listOf("clients.view"), listOf("clients.assign_anyone"), emptyList())) {
            assertFalse("$theirs", PatientAccessRules.businessHasNoClients(0, theirs))
        }
    }

    @Test
    fun aCountOfOnePersonsClientsNeverSpeaksForTheBusiness() {
        // Records counts by its own lists: the reader's, or whoever its filter names.
        assertFalse(PatientAccessRules.businessHasNoClients(0, listOf("clients.view", "clients.assign_anyone"), narrowed = true))
        assertFalse(PatientAccessRules.businessHasNoClients(0, vet, narrowed = true))
    }

    @Test
    fun theNewRoleIsKnownAndAnUnknownOneBreaksNothing() {
        assertEquals(WorkspaceRole.careStaff, WorkspaceRole.from("care_staff"))
        assertNull(WorkspaceRole.from("a_new_role"))
    }
}
