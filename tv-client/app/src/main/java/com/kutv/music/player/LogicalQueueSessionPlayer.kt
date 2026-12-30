package com.kutv.music.player

import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.kutv.music.core.model.PlaybackSource
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

// ExoPlayer may report loading for one event batch after clearing a buffering
// playlist. MediaSession's immutable State rejects that flag for IDLE/ENDED.
@UnstableApi
private class SessionStateSource(player: Player) : ForwardingPlayer(player) {
    override fun isLoading(): Boolean =
        (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_READY) && super.isLoading()
}

/**
 * ExoPlayer buffers only resolved neighbours. System controllers must see the
 * complete domain queue, never mistake that buffer for the playlist or loop it.
 * All virtual indices are translated here, before reaching the physical player.
 */
@UnstableApi
class LogicalQueueSessionPlayer(
    private val raw: Player,
    private val coordinator: PlaybackQueueCoordinator,
    private val scope: CoroutineScope,
    private val allowsPlayback: () -> Boolean = { true },
) : ForwardingSimpleBasePlayer(SessionStateSource(raw)) {
    private var logicalRepeatMode = raw.repeatMode
    private var releasedState: State? = null
    // Accessed only on the player looper. Never cache the player State itself:
    // positions, buffering, playback intent and available commands remain live.
    private class Projection(
        val queue: List<QueueTrack>,
        val index: Int,
        val quality: String,
        val durationMs: Long,
        val tracks: Tracks,
        val items: List<MediaItemData>,
        val timeline: Timeline,
        val metadata: MediaMetadata,
    )
    private var projection: Projection? = null
    private val snapshotJob = scope.launch { coordinator.snapshot.collect { invalidateState() } }

    init {
        raw.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (releasedState != null) return
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    raw.currentMediaItem?.mediaId?.let(coordinator::onMediaItemTransition)
                }
                if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                    raw.playbackState == Player.STATE_ENDED && raw.playWhenReady && allowsPlayback()) {
                    // Leave the event batch before mutating the player. A synchronous
                    // reload inside onPlaybackStateChanged exposes an inconsistent
                    // loading/ended state to the forwarding player's state builder.
                    scope.launch {
                        yield()
                        if (raw.playbackState == Player.STATE_ENDED && raw.playWhenReady && allowsPlayback()) {
                            coordinator.advanceOnTrackEnded().await()
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (releasedState != null || !raw.playWhenReady || !allowsPlayback()) return
                val failedTrackId = raw.currentMediaItem?.mediaId
                scope.launch {
                    yield()
                    if (releasedState == null && raw.playerError != null && raw.playWhenReady && allowsPlayback()) {
                        coordinator.recoverFromPlaybackError(failedTrackId).await()
                    }
                }
            }
        })
    }

    override fun getState(): State {
        releasedState?.let { return it }
        val base = super.getState()
        val queue = coordinator.snapshot.value.queue
        val current = raw.currentMediaItem
        val cached = projection
        val index = if (cached != null && cached.queue === queue && queue[cached.index].id == current?.mediaId) {
            cached.index
        } else {
            queue.indexOfFirst { it.id == current?.mediaId }
        }
        // A new queue can be resolving while the previous track still plays.
        // Do not attach its new title/index to the old audio during that window.
        if (index < 0) {
            projection = null
            return base.buildUpon().setRepeatMode(logicalRepeatMode).build()
        }
        val canNext = index < queue.lastIndex || logicalRepeatMode == Player.REPEAT_MODE_ALL
        val canPrevious = index > 0 || logicalRepeatMode == Player.REPEAT_MODE_ALL
        val commands = base.availableCommands.buildUpon()
            .removeAll(Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_SET_MEDIA_ITEM,
                Player.COMMAND_SET_SHUFFLE_MODE, Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS)
            .add(Player.COMMAND_SEEK_TO_MEDIA_ITEM)
            .addIf(Player.COMMAND_SEEK_TO_NEXT, canNext)
            .addIf(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, canNext)
            .addIf(Player.COMMAND_SEEK_TO_PREVIOUS, canPrevious)
            .addIf(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, canPrevious)
            .build()
        val builder = base.buildUpon().setCurrentMediaItemIndex(index)
            .setRepeatMode(logicalRepeatMode).setShuffleModeEnabled(false)
            .setAvailableCommands(commands)
        val quality = current?.mediaMetadata?.extras?.getString(QueueMetadataKeys.QUALITY)
            ?: raw.mediaMetadata.extras?.getString(QueueMetadataKeys.QUALITY)
            ?: (queue[index].source as? PlaybackSource.Kugou)?.preferredQuality.orEmpty()
        val duration = raw.duration.takeIf { it > 0 } ?: queue[index].durationMs
        val tracks = raw.currentTracks
        val sameCurrent = cached != null && cached.index == index && cached.quality == quality &&
            cached.durationMs == duration && cached.tracks == tracks
        if (cached != null && cached.queue === queue && sameCurrent) {
            // The list overload revalidates every UID and rebuilds a Timeline even
            // when the only event is a pause, a seek or a change in buffering.
            return builder.setPlaylist(cached.timeline, tracks, cached.metadata).build()
        }
        val playlist = queue.mapIndexed { i, track ->
            // Prefixes survive pagination. Rebuild both ends of a track change,
            // and any replaced item (including a metadata update with the same ID).
            if (cached != null && cached.queue.getOrNull(i) === track &&
                (sameCurrent || (i != index && i != cached.index))
            ) {
                cached.items[i]
            } else {
                val itemQuality = if (i == index) quality
                    else (track.source as? PlaybackSource.Kugou)?.preferredQuality ?: "LOCAL"
                val item = track.toSessionMediaItem(itemQuality)
                val itemDuration = if (i == index) duration else track.durationMs
                MediaItemData.Builder("$i:${track.id}")
                    .setMediaItem(item)
                    .setMediaMetadata(item.mediaMetadata)
                    .setIsSeekable(true)
                    .setDurationUs(itemDuration.takeIf { it > 0 }?.times(1000) ?: C.TIME_UNSET)
                    .apply { if (i == index) setTracks(tracks) }
                    .build()
            }
        }
        val state = builder.setPlaylist(playlist).build()
        projection = Projection(queue, index, quality, duration, tracks, playlist, state.timeline, state.currentMetadata)
        return state
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        logicalRepeatMode = repeatMode
        coordinator.repeatAll = repeatMode == Player.REPEAT_MODE_ALL
        // ALL is a domain queue operation; looping the resolved subset skips
        // unbuffered items before/after it. ONE remains native for gapless repeat.
        raw.repeatMode = if (repeatMode == Player.REPEAT_MODE_ONE) repeatMode else Player.REPEAT_MODE_OFF
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (!allowsPlayback()) return Futures.immediateFailedFuture<Any>(MusicPlaybackOwnershipException())
        val logical = coordinator.snapshot.value
        val target = logical.queue.getOrNull(mediaItemIndex)
        return when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ->
                awaitCommand(coordinator.requestNext())
            // Use the same explicit previous-track action as the on-screen
            // button, including after Media3's default restart threshold.
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS ->
                awaitCommand(coordinator.requestPrevious())
            Player.COMMAND_SEEK_TO_MEDIA_ITEM, Player.COMMAND_SEEK_TO_DEFAULT_POSITION -> {
                if (target == null) Futures.immediateVoidFuture()
                else if (target.id == raw.currentMediaItem?.mediaId) {
                    raw.seekTo(positionMs.takeIf { it != C.TIME_UNSET } ?: 0L)
                    Futures.immediateVoidFuture()
                } else awaitCommand(coordinator.requestSelect(target.id,
                    positionMs.takeIf { it != C.TIME_UNSET } ?: 0L))
            }
            else -> super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        }
    }

    private fun awaitCommand(command: Deferred<Boolean>): ListenableFuture<*> {
        val result = SettableFuture.create<Void>()
        scope.launch {
            try {
                command.await()
                // Domain errors are already reported through the shared error
                // store; expose the actual old state on failure, not a fake skip.
                result.set(null)
            } catch (_: CancellationException) {
                result.cancel(false)
            } catch (_: Exception) {
                result.setException(IllegalStateException("Playback command failed"))
            }
        }
        return result
    }

    override fun handleRelease(): ListenableFuture<*> {
        snapshotJob.cancel()
        projection = null
        // ExoPlayer flushes listeners during release, with an intermediate
        // IDLE/loading pair. Publish a valid terminal state before that flush;
        // never inspect or advance a player that is being released.
        releasedState = State.Builder().setAvailableCommands(Player.Commands.EMPTY).build()
        return super.handleRelease()
    }
}
