package app.nestro.ui

import app.nestro.R
import org.junit.Assert.assertEquals
import org.junit.Test

class MascotSystemTest {
    @Test
    fun celebratingWinsOverTypingAndBusy() {
        assertEquals(
            MascotState.Happy,
            deriveMascotState(userTyping = true, busy = true, hasPlan = true, idleSeconds = 0, celebrating = true)
        )
    }

    @Test
    fun typingIsListeningEvenWhenBusy() {
        assertEquals(
            MascotState.Listening,
            deriveMascotState(userTyping = true, busy = true, hasPlan = true, idleSeconds = 0, celebrating = false)
        )
    }

    @Test
    fun busyWithPlanIsWorkingWithoutPlanIsThinking() {
        assertEquals(
            MascotState.Working,
            deriveMascotState(userTyping = false, busy = true, hasPlan = true, idleSeconds = 0, celebrating = false)
        )
        assertEquals(
            MascotState.Thinking,
            deriveMascotState(userTyping = false, busy = true, hasPlan = false, idleSeconds = 0, celebrating = false)
        )
    }

    @Test
    fun idleNinetySecondsIsDozingBeforeThatIsIdle() {
        assertEquals(
            MascotState.Dozing,
            deriveMascotState(userTyping = false, busy = false, hasPlan = false, idleSeconds = 90, celebrating = false)
        )
        assertEquals(
            MascotState.Idle,
            deriveMascotState(userTyping = false, busy = false, hasPlan = false, idleSeconds = 89, celebrating = false)
        )
    }

    @Test
    fun displaySizeFallsBackToMediumOnUnknownOrNull() {
        assertEquals(MascotDisplaySize.Small, MascotDisplaySize.fromStored("small"))
        assertEquals(MascotDisplaySize.Max, MascotDisplaySize.fromStored("max"))
        assertEquals(MascotDisplaySize.Off, MascotDisplaySize.fromStored("off"))
        assertEquals(MascotDisplaySize.Medium, MascotDisplaySize.fromStored("bogus"))
        assertEquals(MascotDisplaySize.Medium, MascotDisplaySize.fromStored(null))
    }

    @Test
    fun imageResPicksPoseVariantsOnlyForListeningAndWorking() {
        assertEquals(R.drawable.mascot_capybara_listen, mascotImageRes(MascotState.Listening))
        assertEquals(R.drawable.mascot_capybara_work, mascotImageRes(MascotState.Working))
        assertEquals(R.drawable.mascot_capybara, mascotImageRes(MascotState.Idle))
        assertEquals(R.drawable.mascot_capybara, mascotImageRes(MascotState.Thinking))
        assertEquals(R.drawable.mascot_capybara, mascotImageRes(MascotState.Speaking))
        assertEquals(R.drawable.mascot_capybara, mascotImageRes(MascotState.Happy))
        assertEquals(R.drawable.mascot_capybara, mascotImageRes(MascotState.Dozing))
    }
}
