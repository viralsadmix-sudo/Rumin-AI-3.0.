package com.ruminai.app

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RuminTaskMemoryRestoreTest {
    private lateinit var app: Application

    @Before fun resetStore() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("rumin_persistent_task_memory_v1", 0).edit().clear().commit()
    }

    @Test fun restoreAddsRemoteTasksButKeepsExistingLocalTaskOnIdCollision() {
        assertTrue(RuminTaskMemoryStore.create(app, "Local title", "test", "same-id") != null)
        val incoming = JSONArray().put(JSONObject()
            .put("id", "same-id")
            .put("description", "Remote replacement")
            .put("origin", "drive")
            .put("status", "in_progress")
            .put("progress", "remote")
            .put("evidence", ""))
            .put(JSONObject()
                .put("id", "remote-id")
                .put("description", "Remote-only task")
                .put("origin", "drive")
                .put("status", "blocked")
                .put("progress", "waiting")
                .put("evidence", ""))

        assertTrue(RuminTaskMemoryStore.restoreMerge(app, incoming.toString()))
        val tasks = RuminTaskMemoryStore.list(app)
        assertEquals(2, tasks.length())
        assertEquals("Local title", tasks.getJSONObject(0).getString("description"))
        assertEquals("Remote-only task", tasks.getJSONObject(1).getString("description"))
    }

    @Test fun restoreRejectsCompletedRemoteTaskWithoutEvidence() {
        val incoming = JSONArray().put(JSONObject()
            .put("id", "invalid-complete")
            .put("description", "Unverified completion")
            .put("status", "completed")
            .put("evidence", ""))
        assertTrue(RuminTaskMemoryStore.restoreMerge(app, incoming.toString()))
        assertEquals(0, RuminTaskMemoryStore.list(app).length())
    }

    @Test fun restoreRejectsMalformedJson() {
        assertFalse(RuminTaskMemoryStore.restoreMerge(app, "{bad json"))
    }
}
