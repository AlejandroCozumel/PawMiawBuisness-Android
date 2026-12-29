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

    private fun saved(name: String, address: String) = OnboardSetupState(
        business = OnboardSetupState.Business(detailsConfirmed = true, name = name, email = "hola@sol.test", enabledCategories = listOf("vet")),
        location = OnboardSetupState.Location(address = address),
    )

    @Test fun typedDraftSurvivesBackAndForward() = runBlocking {
        val model = OnboardSetupModel()
        model.state = saved("Sol", "Centro")
        model.enter(OnboardPage.location)
        model.address.value = "Roma Norte"
        model.back()
        model.back()
        model.enter(OnboardPage.location)
        assertEquals("Roma Norte", model.address.value)
        // The app closed and opened again: only the page that differs was kept.
        val kept = Json.decodeFromString(OnboardDrafts.serializer(), Json.encodeToString(OnboardDrafts.serializer(), model.drafts))
        assertNull(kept.business)
        val again = OnboardSetupModel()
        again.state = saved("Sol", "Centro")
        again.drafts = kept
        again.enter(OnboardPage.location)
        assertEquals("Roma Norte", again.address.value)
    }

    @Test fun aSavedPageOpensFromTheServerNotFromAnOldDraft() = runBlocking {
        val model = OnboardSetupModel()
        model.state = saved("Sol", "Centro")
        model.enter(OnboardPage.business)
        model.name.value = "Sol y Luna"
        model.keepDrafts()
        assertNotNull(model.drafts.business)
        model.forgetDraft(OnboardPage.business)
        assertTrue(model.drafts.isEmpty)
        // Changed on the web since.
        model.state = saved("Luna", "Centro")
        model.enter(OnboardPage.business)
        assertEquals("Luna", model.name.value)
    }

    @Test fun theUsualServicesTickedForThemAreNotKeptAsTyped() = runBlocking {
        val model = OnboardSetupModel()
        model.catalog = Json { ignoreUnknownKeys = true }.decodeFromString(
            "{\"services\":[{\"id\":\"bath\",\"label\":\"Bath\",\"category\":\"groomer\"},{\"id\":\"nails\",\"label\":\"Nails\",\"category\":\"groomer\"}]}")
        model.state = OnboardSetupState(business = OnboardSetupState.Business(enabledCategories = listOf("groomer")))
        model.enter(OnboardPage.services)
        assertEquals(true, model.services["bath"]?.offered)
        model.keepDrafts()
        assertTrue(model.drafts.isEmpty)
        model.setService(model.catalogServices("groomer").first(), offered = false)
        model.keepDrafts()
        assertNotNull(model.drafts.services)
    }

    @Test fun nightsNeedAPlaceToSleep() {
        val model = OnboardSetupModel()
        model.state = OnboardSetupState(business = OnboardSetupState.Business(enabledCategories = listOf("boarding", "daycare")))
        model.stayPlace = OnboardSetupModel.StayPlace.many
        assertNotNull(model.staysMissing)
        model.units = listOf(OnboardStayUnit("1", "Patio", "playroom", 4), OnboardStayUnit("2", "Jardín", "playroom", 4))
        assertNotNull(model.staysMissing)
        model.stayPlace = OnboardSetupModel.StayPlace.one
        assertNotNull(model.staysMissing)
        model.units += OnboardStayUnit("3", "Suite", "suite", 1)
        assertNull(model.staysMissing)
        model.state = OnboardSetupState(business = OnboardSetupState.Business(enabledCategories = listOf("daycare")))
        model.units = model.units.take(1)
        assertNull(model.staysMissing)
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
