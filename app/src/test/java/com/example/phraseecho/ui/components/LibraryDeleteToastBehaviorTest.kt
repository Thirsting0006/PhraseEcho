package com.example.phraseecho.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryDeleteToastBehaviorTest {

    @Test
    fun deletionWithUndoDoesNotShowASecondStandaloneSuccessToast() {
        assertFalse(shouldShowStandaloneDeleteSuccess(hasPendingUndo = true))
        assertTrue(shouldShowStandaloneDeleteSuccess(hasPendingUndo = false))
    }
}
