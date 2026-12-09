package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeSafetyPolicyTest {
    @Test fun messagingApprovalEnvelopeSupportsMultipleApps() {
        val platforms = listOf("whatsapp", "facebook", "messenger", "instagram", "telegram", "imo", "sms", "gmail")
        platforms.forEach { platform ->
            val envelope = """{"platform":"$platform","account":"Primary account","target":"Exact recipient","content":"Test message"}"""
            assertTrue("$platform must support an exact-target approval envelope", NativeSafetyPolicy.hasCompleteSocialApprovalDetails(envelope))
        }
    }

    @Test fun consequentialNativeCommandsRequireApproval() {
        listOf(
            "call", "make_call", "place-call", "sms", "send_sms",
            "send message", "reply_sms", "whatsapp_text", "whatsapp_business_text", "whatsapp_voice", "power", "writesettings", "write_settings",
            "payment", "purchase", "transfer", "send_money", "delete_file",
            "post", "publish", "share", "send_dm", "reply_comment", "post_comment",
            "publish_story", "social_post", "send_email", "gmail_send"
        ).forEach {
            assertTrue("$it must require approval", NativeSafetyPolicy.requiresApproval(it))
        }
    }

    @Test fun whatsappVoiceAlwaysUsesTheRequiredIntroExactlyOnce() {
        val intro = "আসসালামু আলাইকুম। আমি সাব্বির আহমেদ রুবেলের পক্ষ থেকে বলছি।"
        assertEquals("$intro কাল দেখা হবে।", NativeSafetyPolicy.whatsappSpokenText("কাল দেখা হবে।"))
        assertEquals("$intro কাল দেখা হবে।", NativeSafetyPolicy.whatsappSpokenText("$intro কাল দেখা হবে।"))
        assertEquals(intro, NativeSafetyPolicy.whatsappSpokenText(""))
    }

    @Test fun ordinaryNavigationDoesNotRequireApproval() {
        listOf("home", "back", "youtube", "volumeup", "inspect_screen", "click_text")
            .forEach {
                assertFalse("$it should remain a normal action", NativeSafetyPolicy.requiresApproval(it, "Home"))
            }
    }

    @Test fun sensitiveVisibleTargetsRequireApprovalInEnglishAndBangla() {
        listOf(
            "Send", "Send message", "Delete account", "Remove file", "Pay now",
            "Purchase", "Post", "Publish", "Share", "Transfer",
            "কল করুন", "পাঠান", "মুছে ফেলুন", "ডিলিট", "পোস্ট", "শেয়ার",
            "পেমেন্ট", "টাকা পাঠান", "লেনদেন", "অনুমোদন"
        ).forEach {
            assertTrue("$it must require approval", NativeSafetyPolicy.requiresApproval("click_text", it))
        }
    }

    @Test fun socialPublishingLabelsRequireExplicitApproval() {
        listOf("Send", "Reply", "Comment", "Post", "Publish", "Share", "কমেন্ট করুন", "মন্তব্য করুন", "পোস্ট করুন")
            .forEach {
                assertTrue("$it must be identified as a social publishing action", NativeSafetyPolicy.isSocialPublishingTarget(it))
                assertTrue("$it must require approval", NativeSafetyPolicy.requiresApproval("click_text", it))
            }
    }

    @Test fun socialCommitRequiresStructuredAccountTargetAndExactContent() {
        assertTrue(NativeSafetyPolicy.hasCompleteSocialApprovalDetails(
            """{"platform":"facebook","account":"Sabbir Rubel Page","target":"post: visible post title","content":"ধন্যবাদ"}"""
        ))
        assertFalse(NativeSafetyPolicy.hasCompleteSocialApprovalDetails(
            """{"platform":"facebook","account":"","target":"post","content":"ধন্যবাদ"}"""
        ))
        assertFalse(NativeSafetyPolicy.hasCompleteSocialApprovalDetails("প্রাপক ও লেখা আছে"))
        assertFalse(NativeSafetyPolicy.hasCompleteSocialApprovalDetails(
            """{"platform":"unknown","account":"Account","target":"post","content":"text"}"""
        ))
    }

    @Test fun ordinarySocialNavigationDoesNotTriggerPublishingApproval() {
        listOf("Home", "Profile", "Search", "Notifications", "Settings", "Story")
            .forEach {
                assertFalse("$it is navigation, not a publish action", NativeSafetyPolicy.isSocialPublishingTarget(it))
            }
    }

    @Test fun harmlessVisibleTargetsDoNotRequireApproval() {
        listOf("Home", "Search", "YouTube", "Settings", "Open app", "Next")
            .forEach {
                assertFalse("$it should not require approval", NativeSafetyPolicy.requiresApproval("click_text", it))
            }
    }
}
