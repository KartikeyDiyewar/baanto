package com.expenses.app.groups.sync

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.LifecycleStartEffect
import com.expenses.app.groups.api.GroupsApi
import com.expenses.app.groups.data.GroupDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The live connection of one group (docs/server.md 5.3): while a screen of one group is visible and the app is in the
 * foreground, one WebSocket to `/v1/groups/{gid}/live`. Each time the socket opens (first connect and every
 * reconnect) the group is pulled once: while this phone counted as connected, the server sent it no push, and a
 * change made while the old socket was silently dead reached neither. A `changed` message with a version above the
 * phone's pulls that group; the comparison is [pullChanged]'s, made once the sync in progress has ended, so the many
 * messages of one long push (a Splitwise import notifies the room once per part, docs/server.md 4.17) cost one pull
 * and not one each. `revoked` (or close code 4403) syncs the group list; 4401 (the session ended or the token
 * expired) reconnects with a fresh token. It reconnects with back-off (2 s, 4 s, … 60 s) while the screen stays
 * visible. Other screens rely on push and foreground syncs. A group made on this phone connects only once its create
 * has reached the server (the outbox sent it): the page of a new group opens at once, offline too.
 *
 * Screens use [LiveGroup] rather than calling [open] and [close] themselves.
 *
 * @param pullGroup pulls one group whatever its version ([SyncEngine.pullGroup]): each time the socket opens.
 * @param pullChanged pulls one group only when the phone is behind the version given ([SyncEngine.pullChanged]): for
 * each `changed` message.
 */
class LiveRoom(
    private val api: GroupsApi,
    private val groups: GroupDao,
    private val pullGroup: suspend (String) -> Unit,
    private val pullChanged: suspend (String, Long) -> Unit,
    private val scheduler: SyncScheduler,
    private val scope: CoroutineScope,
) {
    private val visible = MutableStateFlow<String?>(null)
    private var job: Job? = null

    /** The group whose screen is open now, or null; its changes post no notifications. */
    val visibleGroupId: StateFlow<String?> = visible.asStateFlow()

    /** A screen of [groupId] became visible. */
    @Synchronized
    fun open(groupId: String) {
        if (visible.value == groupId && job?.isActive == true) return
        job?.cancel()
        visible.value = groupId
        job = scope.launch { connectLoop(groupId) }
    }

    /** The screen of [groupId] is no longer visible. */
    @Synchronized
    fun close(groupId: String) {
        if (visible.value != groupId) return
        visible.value = null
        job?.cancel()
        job = null
    }

    private suspend fun CoroutineScope.connectLoop(groupId: String) {
        // A group made on this phone a moment ago reaches the server with its create, sent by the outbox (5.1). Before
        // that the server answers 403 not_member, which reads as "no longer in the group": wait for the create first.
        groups.observeCreateWaiting(groupId).first { waiting -> !waiting }
        // The server refused the create: the group is gone from this phone, and there is nothing to connect to.
        if (groups.getGroup(groupId) == null) return
        try {
            pullGroup(groupId)
            while (isActive && visible.value == groupId) {
                delay(POLL_MS)
                val latest = groups.getGroup(groupId)?.latestVersion ?: return
                pullChanged(groupId, latest + 1)
            }
        } catch (_: Exception) {
            // The screen closed, or the local database went away with the process.
        }
    }

    private companion object {
        const val POLL_MS = 4_000L
    }
}

/**
 * Keeps the live connection of [groupId] open while the calling screen is started (visible, app in the foreground).
 * Put it in the Group page, Settle up, and Split it once a group is chosen.
 */
@Composable
fun LiveGroup(room: LiveRoom, groupId: String) {
    LifecycleStartEffect(room, groupId) {
        room.open(groupId)
        onStopOrDispose { room.close(groupId) }
    }
}
