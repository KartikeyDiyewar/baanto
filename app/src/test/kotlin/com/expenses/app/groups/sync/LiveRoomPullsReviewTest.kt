package com.expenses.app.groups.sync

import com.expenses.app.groups.G1
import com.expenses.app.groups.GroupsTestEnv
import com.expenses.app.groups.json
import com.expenses.app.groups.page
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Polling while a group is open still pulls through the sync engine, which coalesces versions. */
@RunWith(RobolectricTestRunner::class)
class LiveRoomPullsReviewTest {
    private val env = GroupsTestEnv()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val room = LiveRoom(
        env.api, env.db.groupDao(),
        pullGroup = { env.engine.pullGroup(it) },
        pullChanged = { groupId, version -> env.engine.pullChanged(groupId, version) },
        scheduler = env.scheduler, scope = scope,
    )

    @After fun close() {
        scope.cancel()
        env.close()
    }

    @Test fun pollingPullsTheOpenGroup() = runBlocking {
        env.seedGroup(G1, version = 5)
        env.fake.on("GET", "/v1/me/groups", json(200, """{"groups":[{"id":"$G1","kind":"group","name":"Flat 302","version":6,"myMemberId":"c0000000-0000-4000-8000-000000000001","ownerUserId":"a0000000-0000-4000-8000-000000000001"}],"lost":[],"serverTime":0}"""))
        env.fake.on("GET", "/v1/groups/$G1/changes", json(200, com.expenses.app.groups.api.ChangesPage.serializer(), page(from = 5, to = 6)))

        room.open(G1)
        withTimeout(8_000) {
            while (env.fake.requestsTo("GET", "/v1/groups/$G1/changes").isEmpty()) delay(20)
        }
        assertTrue(env.fake.requestsTo("GET", "/v1/groups/$G1/changes").isNotEmpty())
        room.close(G1)
    }
}
