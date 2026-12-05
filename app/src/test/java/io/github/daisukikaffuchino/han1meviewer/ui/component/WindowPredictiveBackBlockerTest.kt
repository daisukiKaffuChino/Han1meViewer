package io.github.daisukikaffuchino.han1meviewer.ui.component

import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowPredictiveBackBlockerTest {

    private class FakeBackInvokedDispatcher : OnBackInvokedDispatcher {
        val defaultStack = mutableListOf<OnBackInvokedCallback>()
        val overlayStack = mutableListOf<OnBackInvokedCallback>()

        override fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) {
            when (priority) {
                OnBackInvokedDispatcher.PRIORITY_DEFAULT -> {
                    defaultStack.remove(callback)
                    defaultStack.add(callback)
                }

                OnBackInvokedDispatcher.PRIORITY_OVERLAY -> {
                    overlayStack.remove(callback)
                    overlayStack.add(callback)
                }
            }
        }

        override fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) {
            defaultStack.remove(callback)
            overlayStack.remove(callback)
        }
    }

    @Test
    fun `registers only at PRIORITY_DEFAULT when disabled so IME can preempt`() {
        val invoker = FakeBackInvokedDispatcher()
        var fallbackCalled = false
        val backPressedDispatcher = OnBackPressedDispatcher { fallbackCalled = true }
        val navDispatcher = NavigationEventDispatcher()

        val blocker = WindowPredictiveBackBlocker(
            onBackInvokedDispatcher = { invoker },
            navigationEventDispatcher = navDispatcher,
            onBackPressedDispatcher = backPressedDispatcher,
        )
        blocker.attachInputs()
        blocker.setDisabled(true)

        assertEquals(1, invoker.defaultStack.size)
        assertTrue(invoker.overlayStack.isEmpty())

        // Simulate IME registering its dismiss callback at PRIORITY_DEFAULT after ours.
        var imeDismissed = false
        val imeCallback = OnBackInvokedCallback { imeDismissed = true }
        invoker.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, imeCallback)

        // Top of PRIORITY_DEFAULT must remain IME, and nothing sits in PRIORITY_OVERLAY.
        assertTrue(invoker.overlayStack.isEmpty())
        assertEquals(imeCallback, invoker.defaultStack.last())
        invoker.defaultStack.last().onBackInvoked()
        assertTrue(imeDismissed)
        assertFalse(fallbackCalled)

        blocker.detach()
        assertFalse(invoker.defaultStack.any { it != imeCallback })
    }

    @Test
    fun `re-registers plain callback above newly enabled default handler and routes to onBackPressed`() {
        val invoker = FakeBackInvokedDispatcher()
        var handledByApp = false
        val backPressedDispatcher = OnBackPressedDispatcher()
        backPressedDispatcher.addCallback(object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handledByApp = true
            }
        })
        val navDispatcher = NavigationEventDispatcher()

        // Simulate OnBackInvokedDefaultInput added first at PRIORITY_DEFAULT.
        val frameworkCallback = OnBackInvokedCallback {}
        val simulatedFrameworkInput = object : androidx.navigationevent.NavigationEventInput() {
            override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
                if (hasEnabledHandlers) {
                    invoker.registerOnBackInvokedCallback(
                        OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                        frameworkCallback,
                    )
                } else {
                    invoker.unregisterOnBackInvokedCallback(frameworkCallback)
                }
            }
        }
        navDispatcher.addInput(simulatedFrameworkInput, NavigationEventDispatcher.PRIORITY_DEFAULT)

        val blocker = WindowPredictiveBackBlocker(
            onBackInvokedDispatcher = { invoker },
            navigationEventDispatcher = navDispatcher,
            onBackPressedDispatcher = backPressedDispatcher,
        )
        blocker.attachInputs()
        blocker.setDisabled(true)

        val handler = object : NavigationEventHandler<NavigationEventInfo>(
            initialInfo = NavigationEventInfo.None,
            isBackEnabled = true,
        ) {
            override fun onBackCompleted() = Unit
        }
        navDispatcher.addHandler(handler, NavigationEventDispatcher.PRIORITY_DEFAULT)

        // Blocker's plain callback must sit above frameworkCallback at PRIORITY_DEFAULT.
        assertEquals(2, invoker.defaultStack.size)
        assertEquals(frameworkCallback, invoker.defaultStack.first())
        assertTrue(invoker.overlayStack.isEmpty())

        invoker.defaultStack.last().onBackInvoked()
        assertTrue(handledByApp)

        // Disabling the setting unregisters blocker's callback and leaves frameworkCallback on top.
        blocker.setDisabled(false)
        assertEquals(listOf(frameworkCallback), invoker.defaultStack)
        blocker.detach()
    }

    @Test
    fun `registers overlay callback only while overlay handlers are enabled`() {
        val invoker = FakeBackInvokedDispatcher()
        val backPressedDispatcher = OnBackPressedDispatcher()
        val navDispatcher = NavigationEventDispatcher()

        val blocker = WindowPredictiveBackBlocker(
            onBackInvokedDispatcher = { invoker },
            navigationEventDispatcher = navDispatcher,
            onBackPressedDispatcher = backPressedDispatcher,
        )
        blocker.attachInputs()
        blocker.setDisabled(true)

        assertTrue(invoker.overlayStack.isEmpty())

        val overlayHandler = object : NavigationEventHandler<NavigationEventInfo>(
            initialInfo = NavigationEventInfo.None,
            isBackEnabled = true,
        ) {
            override fun onBackCompleted() = Unit
        }
        navDispatcher.addHandler(overlayHandler, NavigationEventDispatcher.PRIORITY_OVERLAY)
        assertEquals(1, invoker.overlayStack.size)

        overlayHandler.isBackEnabled = false
        assertTrue(invoker.overlayStack.isEmpty())

        blocker.detach()
    }
}
