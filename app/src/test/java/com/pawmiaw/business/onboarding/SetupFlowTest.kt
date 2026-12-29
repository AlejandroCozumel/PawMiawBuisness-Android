package com.pawmiaw.business.onboarding

import com.pawmiaw.business.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SetupFlowTest {
    @Test fun staysFollowEnabledCategoriesEvenWithNoVisits() {
        val model = OnboardSetupModel()
        for (areas in listOf(listOf("boarding"), listOf("daycare"), listOf("boarding", "daycare"), listOf("vet", "boarding"))) {
            model.categories = areas
            model.state = OnboardSetupState(business = OnboardSetupState.Business(enabledCategories = areas))
            assertEquals("boarding" in areas, model.offersBoarding)
            assertEquals("daycare" in areas, model.offersDaycare)
            assertEquals("vet" in areas, model.hasVisits)
            assertEquals(areas.filter { it == "vet" }, model.placeAreas)
            assertEquals(areas.filter { it == "vet" }, model.categoriesWithoutServices)
            assertTrue(model.chosenServices.isEmpty())
        }
    }

    @Test fun restoredDraftSurvivesBackAndForward() = runBlocking {
        val model = OnboardSetupModel()
        model.initialized = setOf(OnboardStep.business, OnboardStep.location)
        model.name.value = "Sol"
        model.address.value = "Centro"
        model.timezone = "America/Bogota"
        model.zoneTouched = true
        model.services = mapOf("exam" to OnboardSetupModel.ServiceDraft(true, 45, 4200))
        model.names = mapOf("stay" to "Suite")
        val encoded = Json.encodeToString(SetupDraft.serializer(), model.snapshot())
        val restored = OnboardSetupModel()
        restored.state = OnboardSetupState()
        restored.restore(Json.decodeFromString<SetupDraft>(encoded))
        restored.enter(OnboardStep.location)
        restored.back()
        restored.back()
        restored.enter(OnboardStep.location)
        assertEquals(model.snapshot(), restored.snapshot())
    }

    @Test fun lostCreateResponseDoesNotDuplicatePlace() = runBlocking {
        val model = OnboardSetupModel()
        model.state = OnboardSetupState(business = OnboardSetupState.Business(enabledCategories = listOf("boarding")))
        val remote = mutableListOf<OnboardStayUnit>()
        suspend fun save() = model.saveOnePlace(refresh = { model.units = remote.toList() }) { kind, count ->
            remote.add(OnboardStayUnit("id", kind = kind, capacity = count))
            error("lost response")
        }
        assertTrue(runCatching { save() }.isFailure)
        save()
        assertEquals("suite", remote.single().kind)
    }
}
