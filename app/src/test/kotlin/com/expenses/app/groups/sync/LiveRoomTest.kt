package com.expenses.app.groups.sync

import com.expenses.app.groups.G1
import com.expenses.app.groups.GroupsTestEnv
import com.expenses.app.groups.ME_USER
import com.expenses.app.groups.api.CreateGroupResponse
import com.expenses.app.groups.api.GroupDto
import com.expenses.app.groups.error
import com.expenses.app.groups.json
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** While a group screen is visible, LiveRoom pulls the group and then polls for newer versions. */
@RunWith(RobolectricTestRunner::class)
class LiveRoomTest {
    private val env = GroupsTestEnv()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pulls = CopyOnWriteArrayList<String>()
    private val changed = CopyOnWriteArrayList<Pair<String, Long>>()
    private val room = LiveRoom(
        env.api, env.db.groupDao(),
        pullGroup = { pulls += it },
        pullChanged = { groupId, version -> changed += groupId to version },
        scheduler = env.scheduler, scope = scope,
    )

    @After fun close() {
        scope.cancel()
        env.close()
    }

    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(TIMEOUT_MS) {
        while (!condition()) delay(POLL_MS)
    }

    @Test fun aNewGroupConnectsOnceItsCreateReachedTheServer() = runBlocking {
        val goa = env.groups.createGroup("Goa trip", emptyList())

        room.open(goa)
        delay(SETTLE_MS)
        assertTrue(pulls.isEmpty())

        env.fake.on(
            "POST", "/v1/groups",
            json(201, CreateGroupResponse.serializer(), CreateGroupResponse(GroupDto(goa, "group", "Goa trip", ME_USER, 1, 0), emptyList())),
        )
        env.engine.push()

        waitUntil { pulls.contains(goa) }
        room.close(goa)
    }

    @Test fun aRefusedCreateNeverConnects() = runBlocking {
        val goa = env.groups.createGroup("Goa trip", emptyList())
        room.open(goa)
        env.fake.on("POST", "/v1/groups", error(400, "bad_request"))

        env.engine.push()

        assertNull(env.db.groupDao().getGroup(goa))
        delay(SETTLE_MS)
        assertTrue(pulls.isEmpty())
    }

    @Test fun aGroupTheServerHasConnectsAtOnce() = runBlocking {
        env.seedGroup(G1)

        room.open(G1)

        waitUntil { pulls.contains(G1) }
        room.close(G1)
    }

    @Test fun anOpenRoomPullsOnceAndThenAsksForANewerVersion() = runBlocking {
        env.seedGroup(G1, version = 5)

        room.open(G1)
        waitUntil { pulls.contains(G1) }
        waitUntil { changed.isNotEmpty() }

        assertEquals(listOf(G1), pulls.toList())
        assertTrue(changed.all { it.first == G1 && it.second >= 6L })
        room.close(G1)
    }

    private companion object {
        const val TIMEOUT_MS = 8_000L
        const val POLL_MS = 20L
        const val SETTLE_MS = 300L
    }
}
