package com.pawmiaw.business

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** The server's refusals at the plan's edge, read into the plan's sheet (PlanLimitSheet.kt). */
class PlanLimitTest {
    private fun refusal(status: Int, code: String, body: String, message: String = "refused") =
        APIError(status, message, code, emptyMap(), Json.parseToJsonElement(body))

    @Test
    fun seatsOnFreeAndOnAPaidPlan() {
        val free = PlanLimit.from(refusal(403, "seat_limit_reached", """{"code":"seat_limit_reached","limit":1,"plan":"free"}"""))!!
        assertEquals(PlanLimit.Kind.seatsFree, free.kind)
        assertEquals("Your plan is full", free.words().title)
        assertEquals(
            "The Free plan is for one person. Choose a plan to bring your team in: Starter has room for 3, Business for 10.",
            free.words().body,
        )

        val paid = PlanLimit.from(refusal(403, "seat_limit_reached", """{"code":"seat_limit_reached","limit":10,"plan":"pro"}"""))!!
        assertEquals(PlanLimit.Kind.seatsPaid, paid.kind)
        assertEquals("Your plan includes %d users. Move to a bigger plan, or add users from Subscription.", paid.words().body)
        assertEquals(listOf<Any?>(10L), paid.words().arguments)

        // No plan in the refusal: the open business's.
        val known = PlanLimit.from(refusal(403, "seat_limit_reached", """{"code":"seat_limit_reached","limit":1}"""), currentPlan = "free")!!
        assertEquals(PlanLimit.Kind.seatsFree, known.kind)
        // Counted before asking (the invite sheet).
        assertEquals(PlanLimit.Kind.seatsPaid, PlanLimit.seats("basic", 3).kind)
    }

    @Test
    fun locationsUseThePagesWordsExceptOnFree() {
        val free = PlanLimit.from(
            refusal(403, "location_plan_required", """{"code":"location_plan_required","requiredPlan":"pro","limit":1}"""),
            currentPlan = "free",
        )!!
        assertEquals("Your plan has no room for another location", free.words().title)
        assertEquals("The Free plan has one location. Move to Business to add another.", free.words().body)

        val sales = PlanLimit.from(
            refusal(403, "location_limit_reached", """{"code":"location_limit_reached","limit":10,"talkToSales":true}""", message = "server words"),
            currentPlan = "enterprise",
            detail = "page words",
        )!!
        assertEquals(PlanLimit.Kind.locations, sales.kind)
        assertEquals(true, sales.talkToSales)
        assertEquals("page words", sales.words().bodyText)
    }

    @Test
    fun storageSaysTheSizes() {
        val full = PlanLimit.from(
            refusal(403, "storage_limit_reached", """{"code":"storage_limit_reached","limit":1073741824,"current":1073741824,"plan":"free"}"""),
        )!!
        val words = full.words(Locale.US)
        assertEquals("Your storage is full", words.title)
        assertEquals(listOf<Any?>("1 GB", "1 GB"), words.arguments)
        assertEquals("850 MB", PlanLimit.bytes(850L * 1024 * 1024))
        assertEquals("1.5 GB", PlanLimit.bytes(1536L * 1024 * 1024))
    }

    @Test
    fun olfatoOnFree() {
        val off = PlanLimit.from(refusal(403, "olfato_plan_required", """{"code":"olfato_plan_required","plan":"free"}"""))!!
        assertEquals("Olfato AI comes with a paid plan", off.words().title)

        val quota = PlanLimit.from(
            refusal(403, "olfato_plan_quota", """{"code":"olfato_plan_quota","plan":"free","limit":20,"used":20,"resetsAt":"2027-01-01T06:00:00.000Z"}"""),
        )!!
        val words = quota.words { "1 January" }
        assertEquals("You've used this month's questions", words.title)
        assertEquals(listOf<Any?>(20L, "1 January"), words.arguments)
        // Without its numbers, the server's sentence.
        val bare = PlanLimit.from(refusal(403, "olfato_plan_quota", """{"code":"olfato_plan_quota"}""", message = "server words"))!!
        assertEquals("server words", bare.words().bodyText)
    }

    @Test
    fun otherRefusalsAreNotTheSheets() {
        assertNull(PlanLimit.from(refusal(403, "workspace_locked", """{"code":"workspace_locked"}""")))
        assertNull(PlanLimit.from(IllegalStateException("not a refusal")))
    }
}
