package com.ruminai.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuminSocialMediaPolicyTest {
    @Test fun youtubeVideoAndShortsOnlyAcceptVideoFiles() {
        assertArrayEquals(arrayOf("video/*"), RuminSocialMediaPolicy.acceptedMimeTypes("youtube", "video_upload"))
        assertTrue(RuminSocialMediaPolicy.acceptsMime("youtube", "video_upload", "video/mp4"))
        assertTrue(RuminSocialMediaPolicy.acceptsMime("youtube", "short_upload", "video/quicktime"))
        assertFalse(RuminSocialMediaPolicy.acceptsMime("youtube", "short_upload", "image/jpeg"))
    }

    @Test fun instagramMediaPostStoryAndReelAcceptImagesOrVideos() {
        listOf("media_post", "story", "reel").forEach { type ->
            assertTrue(RuminSocialMediaPolicy.acceptsMime("instagram", type, "image/jpeg"))
            assertTrue(RuminSocialMediaPolicy.acceptsMime("instagram", type, "video/mp4"))
            assertFalse(RuminSocialMediaPolicy.acceptsMime("instagram", type, "application/pdf"))
        }
    }

    @Test fun repliesCannotOpenMediaPicker() {
        assertEquals(null, RuminSocialMediaPolicy.acceptedMimeTypes("instagram", "message"))
        assertEquals(null, RuminSocialMediaPolicy.acceptedMimeTypes("youtube", "comment_reply"))
        assertFalse(RuminSocialMediaPolicy.acceptsMime("facebook", "message", "image/png"))
    }

    @Test fun platformHandoffUsesOnlyOfficialAppPackageNames() {
        assertEquals("com.instagram.android", RuminSocialMediaPolicy.targetPackage("instagram"))
        assertEquals("com.google.android.youtube", RuminSocialMediaPolicy.targetPackage("youtube"))
        assertEquals("com.facebook.katana", RuminSocialMediaPolicy.targetPackage("facebook"))
        assertEquals(null, RuminSocialMediaPolicy.targetPackage("unknown"))
    }
}
