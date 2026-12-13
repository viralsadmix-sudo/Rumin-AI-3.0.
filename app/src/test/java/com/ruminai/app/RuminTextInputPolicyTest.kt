package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuminTextInputPolicyTest {
    @Test fun selectsOnlyFocusedEditorWhenSeveralFieldsExist() {
        assertEquals(1, RuminTextInputPolicy.selectEditableIndex(listOf(false, true, false)))
    }

    @Test fun selectsOnlyEditorWhenItIsNotFocusedYet() {
        assertEquals(0, RuminTextInputPolicy.selectEditableIndex(listOf(false)))
    }

    @Test fun refusesToGuessWhenSeveralEditorsAreUnfocused() {
        assertEquals(null, RuminTextInputPolicy.selectEditableIndex(listOf(false, false)))
    }

    @Test fun refusesAmbiguousMultipleFocusedEditors() {
        assertEquals(null, RuminTextInputPolicy.selectEditableIndex(listOf(true, true)))
    }

    @Test fun blocksPasswordAndBengaliOtpMetadata() {
        assertTrue(RuminTextInputPolicy.isSensitiveField(true, "message"))
        assertTrue(RuminTextInputPolicy.isSensitiveField(false, "একবারের ওটিপি কোড"))
        assertTrue(RuminTextInputPolicy.isSensitiveField(false, "password input"))
        assertFalse(RuminTextInputPolicy.isSensitiveField(false, "Message composer"))
    }

    @Test fun inputConnectionReplacementRequiresReadableTextAndSuccessfulSelection() {
        assertTrue(RuminTextInputPolicy.canReplaceViaInputConnection("", true))
        assertTrue(RuminTextInputPolicy.canReplaceViaInputConnection("existing draft", true))
        assertFalse(RuminTextInputPolicy.canReplaceViaInputConnection(null, true))
        assertFalse(RuminTextInputPolicy.canReplaceViaInputConnection("existing draft", false))
    }

    @Test fun clipboardRestoreDoesNotOverwriteNewerUserCopy() {
        assertTrue(RuminTextInputPolicy.shouldRestoreClipboard("Rumin inserted text", "Rumin inserted text"))
        assertFalse(RuminTextInputPolicy.shouldRestoreClipboard("User copied a link", "Rumin inserted text"))
        assertFalse(RuminTextInputPolicy.shouldRestoreClipboard(null, "Rumin inserted text"))
    }
}
