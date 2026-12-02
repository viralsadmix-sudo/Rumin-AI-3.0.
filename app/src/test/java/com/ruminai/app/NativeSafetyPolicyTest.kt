package com.ruminai.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeSafetyPolicyTest {
    @Test fun consequentialNativeCommandsRequireApproval() {
        listOf("call", "sms", "power", "writesettings").forEach {
            assertTrue("$it must require approval", NativeSafetyPolicy.requiresApproval(it))
        }
    }

    @Test fun ordinaryNavigationDoesNotRequireApproval() {
        listOf("home", "back", "youtube", "volumeup", "inspect_screen").forEach {
            assertFalse("$it should remain a normal action", NativeSafetyPolicy.requiresApproval(it))
        }
    }

    @Test fun sensitiveVisibleTargetsRequireApproval() {
        listOf("Send", "Delete account", "Pay now", "Post", "কল করুন", "পাঠান", "মুছে ফেলুন")
            .forEach { assertTrue("$it must require approval", NativeSafetyPolicy.requiresApproval("click_text", it)) }
    }

    @Test fun harmlessVisibleTargetsDoNotRequireApproval() {
        listOf("Home", "Search", "YouTube", "Settings")
            .forEach { assertFalse("$it should not require approval", NativeSafetyPolicy.requiresApproval("click_text", it)) }
    }
}
