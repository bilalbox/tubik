package com.github.libretube.shared.ui.pin

import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParentPinControllerTest {
    private val accessControl = AccessControl(InMemoryAccessControlStorage(), clockMillis = { 0L })
    private val controller = ParentPinController(accessControl)
    private var done = 0
    private var cancelled = 0

    private fun verify() = controller.requestPinVerification({ done++ }, { cancelled++ })

    @Test
    fun `setup needs matching non-blank PINs`() {
        controller.requestSetup { done++ }
        controller.submit(new = "  ", confirm = "  ")
        assertEquals(PinError.Empty, controller.state?.error)
        controller.submit(new = "1234", confirm = "4321")
        assertEquals(PinError.Mismatch, controller.state?.error)
        assertFalse(accessControl.policy.isPinSet)

        controller.submit(new = "1234", confirm = " 1234 ")
        assertNull(controller.state)
        assertEquals(1, done)
        assertTrue(accessControl.checkPin("1234"))
    }

    @Test
    fun `only the right PIN runs the pending action`() {
        accessControl.setPin("1234")
        verify()
        controller.submit("0000")
        assertEquals(PinError.Incorrect, controller.state?.error)
        assertEquals(0, done)
        controller.submit("1234")
        controller.submit("1234")
        assertEquals(1, done)
        assertEquals(0, cancelled)
    }

    @Test
    fun `dismissing cancels, and nothing can be submitted afterwards`() {
        accessControl.setPin("1234")
        verify()
        controller.dismiss()
        controller.dismiss()
        controller.submit("1234")
        assertEquals(0, done)
        assertEquals(1, cancelled)
    }

    @Test
    fun `a second request cancels the first`() {
        accessControl.setPin("1234")
        verify()
        var second = 0
        controller.requestPinVerification({ second++ }, {})
        controller.submit("1234")
        assertEquals(listOf(0, 1, 1), listOf(done, cancelled, second))
    }

    @Test
    fun `repeated failures lock out even the right PIN`() {
        accessControl.setPin("1234")
        verify()
        repeat(20) { controller.submit("0000") }
        val error = controller.state?.error
        assertTrue("$error", error is PinError.LockedOut && error.seconds >= 1)
        controller.submit("1234")
        assertEquals(0, done)
        assertNotNull(controller.state)
    }

    @Test
    fun `changing needs the current PIN`() {
        accessControl.setPin("1234")
        controller.requestChange { done++ }
        controller.submit(current = "0000", new = "5678", confirm = "5678")
        assertTrue(accessControl.checkPin("1234"))
        controller.submit(current = "1234", new = "5678", confirm = "5678")
        assertEquals(1, done)
        assertTrue(accessControl.checkPin("5678"))
    }
}
