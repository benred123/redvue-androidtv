package org.jellyfin.androidtv.ui.home

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.leanback.app.RowsSupportFragment
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.OnItemViewSelectedListener
import androidx.leanback.widget.Presenter
import androidx.leanback.widget.Row
import androidx.leanback.widget.RowPresenter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.constant.LiveTvOption
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.discover.DiscoverKind
import org.jellyfin.androidtv.ui.discover.DiscoverMood
import org.jellyfin.androidtv.ui.discover.DiscoverRepository
import org.jellyfin.androidtv.ui.discover.DiscoverSection
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.browsing.CompositeClickedListener
import org.jellyfin.androidtv.ui.browsing.CompositeSelectedListener
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.itemhandling.refreshItem
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.AudioEventListener
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.presentation.PositionableListRowPresenter
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.LibraryChangedMessage
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.time.Instant
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

class HomeRowsFragment : RowsSupportFragment(), AudioEventListener, View.OnKeyListener {
	private val api by inject<ApiClient>()
	private val backgroundService by inject<BackgroundService>()
	private val playbackManager by inject<PlaybackManager>()
	private val mediaManager by inject<MediaManager>()
	private val notificationsRepository by inject<NotificationsRepository>()
	private val userRepository by inject<UserRepository>()
	private val userPreferences by inject<UserPreferences>()
	private val userSettingPreferences by inject<UserSettingPreferences>()
	private val userViewsRepository by inject<UserViewsRepository>()
	private val dataRefreshService by inject<DataRefreshService>()
	private val customMessageRepository by inject<CustomMessageRepository>()
	private val navigationRepository by inject<NavigationRepository>()
	private val itemLauncher by inject<ItemLauncher>()
	private val keyProcessor by inject<KeyProcessor>()

	private val helper by lazy { HomeFragmentHelper(requireContext(), userRepository, userPreferences) }

	// Data
	private var currentItem: BaseRowItem? = null
	private var currentRow: ListRow? = null
	private var justLoaded = true
	// Observable selection used by the Cinema Home layout; row contents are unchanged.
	internal var cinemaSelectedRow by mutableIntStateOf(0)
		private set
	// Keep a reference even after an empty row has been removed from the visible adapter.
	private var watchRows: List<ListRow> = emptyList()
	private var intelligenceRows: List<ListRow> = emptyList()
	private var intelligenceJob: Job? = null
	private var intelligenceRefresh: List<Instant?>? = null
	private var intelligenceUser: UUID? = null
	private var homeReady = false

	// Special rows
	private val notificationsRow by lazy { NotificationsHomeFragmentRow(lifecycleScope, notificationsRepository) }
	private val nowPlaying by lazy { HomeFragmentNowPlayingRow(lifecycleScope, playbackManager, mediaManager) }

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)

		adapter = MutableObjectAdapter<Row>(PositionableListRowPresenter())

		lifecycleScope.launch(Dispatchers.IO) {
			val currentUser = withTimeout(30.seconds) {
				userRepository.currentUser.filterNotNull().first()
			}

			// Start out with default sections
			val homesections = listOf(HomeSectionType.RESUME, HomeSectionType.NEXT_UP, HomeSectionType.LATEST_MEDIA, HomeSectionType.LIVE_TV)

			// Make sure the rows are empty
			val rows = mutableListOf<HomeFragmentRow>()

			// Check for coroutine cancellation
			if (!isActive) return@launch

			// Actually add the sections
			for (section in homesections) when (section) {
				HomeSectionType.LATEST_MEDIA -> {
					rows.add(helper.loadRecentlyAdded(userViewsRepository.views.first()))
					rows.add(helper.loadDiscovery("Top Rated Movies", org.jellyfin.sdk.model.api.BaseItemKind.MOVIE, org.jellyfin.sdk.model.api.ItemSortBy.COMMUNITY_RATING))
					rows.add(helper.loadDiscovery("Top Rated Shows", org.jellyfin.sdk.model.api.BaseItemKind.SERIES, org.jellyfin.sdk.model.api.ItemSortBy.COMMUNITY_RATING))
					rows.add(helper.loadDiscovery("Rediscover Movies", org.jellyfin.sdk.model.api.BaseItemKind.MOVIE, org.jellyfin.sdk.model.api.ItemSortBy.RANDOM))
					rows.add(helper.loadDiscovery("Discover TV Shows", org.jellyfin.sdk.model.api.BaseItemKind.SERIES, org.jellyfin.sdk.model.api.ItemSortBy.RANDOM))
				}
				HomeSectionType.LIBRARY_TILES_SMALL -> rows.add(HomeFragmentViewsRow(small = false))
				HomeSectionType.LIBRARY_BUTTONS -> rows.add(HomeFragmentViewsRow(small = true))
				HomeSectionType.RESUME -> rows.add(helper.loadResumeVideo())
				HomeSectionType.RESUME_AUDIO -> rows.add(helper.loadResumeAudio())
				HomeSectionType.RESUME_BOOK -> Unit // Books are not (yet) supported
				HomeSectionType.ACTIVE_RECORDINGS -> rows.add(helper.loadLatestLiveTvRecordings())
				HomeSectionType.NEXT_UP -> rows.add(helper.loadNextUp())
				HomeSectionType.LIVE_TV -> if (currentUser.policy?.enableLiveTvAccess == true) {
					rows.add(HomeFragmentLiveTVRow(requireActivity(), userRepository))
					rows.add(helper.loadOnNow())
				}

				HomeSectionType.NONE -> Unit
			}

			// Add sections to layout
			withContext(Dispatchers.Main) {
				val cardPresenter = CardPresenter(true, org.jellyfin.androidtv.constant.ImageType.POSTER, 132, false, redvuePosterInfo = true)

				// Add rows in order
				notificationsRow.addToRowsAdapter(requireContext(), cardPresenter, adapter as MutableObjectAdapter<Row>)
				nowPlaying.addToRowsAdapter(requireContext(), cardPresenter, adapter as MutableObjectAdapter<Row>)
				for (row in rows) row.addToRowsAdapter(requireContext(), cardPresenter, adapter as MutableObjectAdapter<Row>)

				// Wire up Live TV sibling rows so the On Now row removes the buttons row when empty
				@Suppress("UNCHECKED_CAST")
				val rowsAdapter = adapter as MutableObjectAdapter<Row>
				watchRows = rowsAdapter.filterIsInstance<ListRow>().filter { row ->
					val type = (row.adapter as? ItemRowAdapter)?.queryType
					type == QueryType.Resume || type == QueryType.NextUp
				}
				watchRows.forEach { row ->
					(row.adapter as ItemRowAdapter).setHomeRefreshCallback {
						if (lifecycle.currentState != Lifecycle.State.DESTROYED) restoreWatchRow(rowsAdapter, row)
					}
				}
				for (i in 0 until rowsAdapter.size()) {
					val listRow = rowsAdapter.get(i) as? ListRow ?: continue
					val itemAdapter = listRow.adapter as? ItemRowAdapter ?: continue
					if (itemAdapter.queryType == QueryType.LiveTvProgram && i > 0) {
						val previousRow = rowsAdapter.get(i - 1)
						if (previousRow != null) itemAdapter.setSiblingRow(previousRow)
					}
				}
				homeReady = true
				refreshIntelligence()
			}
		}

		onItemViewClickedListener = CompositeClickedListener().apply {
			registerListener(ItemViewClickedListener())
			registerListener(notificationsRow::onItemClicked)
		}

		onItemViewSelectedListener = CompositeSelectedListener().apply {
			registerListener(ItemViewSelectedListener())
		}

		customMessageRepository.message
			.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
			.onEach { message ->
				when (message) {
					CustomMessage.RefreshCurrentItem -> refreshCurrentItem()
					else -> Unit
				}
			}.launchIn(lifecycleScope)

		lifecycleScope.launch {
			lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				api.webSocket.subscribe<UserDataChangedMessage>()
					.onEach { refreshRows(force = true, delayed = false) }
					.launchIn(this)

				api.webSocket.subscribe<LibraryChangedMessage>()
					.onEach { refreshRows(force = true, delayed = false) }
					.launchIn(this)
			}
		}

		// Subscribe to Audio messages
		mediaManager.addAudioEventListener(this)
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		// Keep the first row's header above the focused card visible when the
		// Cinema hero leaves a shorter viewport. Scope the alignment to Home.
		verticalGridView?.windowAlignmentOffsetPercent = 60f
	}

	override fun onKey(v: View?, keyCode: Int, event: KeyEvent?): Boolean {
		if (event?.action != KeyEvent.ACTION_UP) return false
		return keyProcessor.handleKey(keyCode, currentItem, activity)
	}

	override fun onResume() {
		super.onResume()

		//React to deletion
		if (currentRow != null && currentItem != null && currentItem?.baseItem != null && currentItem!!.baseItem!!.id == dataRefreshService.lastDeletedItemId) {
			(currentRow!!.adapter as ItemRowAdapter).remove(currentItem)
			currentItem = null
			dataRefreshService.lastDeletedItemId = null
		}

		if (!justLoaded) {
			//Re-retrieve anything that needs it but delay slightly so we don't take away gui landing
			if (currentRow?.let { it in watchRows } != true) refreshCurrentItem()
			refreshRows()
		} else {
			justLoaded = false
		}

		if (homeReady) refreshIntelligence()

		// Update audio queue
		Timber.i("Updating audio queue in HomeFragment (onResume)")
		nowPlaying.update(requireContext(), adapter as MutableObjectAdapter<Row>)
	}

	override fun onQueueStatusChanged(hasQueue: Boolean) {
		if (activity == null || requireActivity().isFinishing) return

		Timber.i("Updating audio queue in HomeFragment (onQueueStatusChanged)")
		nowPlaying.update(requireContext(), adapter as MutableObjectAdapter<Row>)
	}

	private fun restoreWatchRow(rowsAdapter: MutableObjectAdapter<Row>, row: ListRow) {
		if (row.adapter.size() == 0 || rowsAdapter.indexOf(row) >= 0) return
		// Preserve notification/audio rows at the top, then Resume, Next Up, discovery.
		val position = rowsAdapter.indexOfFirst { candidate ->
			val listRow = candidate as? ListRow ?: return@indexOfFirst false
			val itemAdapter = listRow.adapter as? ItemRowAdapter
			itemAdapter != null && (listRow !in watchRows || watchRows.indexOf(listRow) > watchRows.indexOf(row))
		}
		rowsAdapter.add(if (position < 0) rowsAdapter.size() else position, row)
	}

	private fun refreshRows(force: Boolean = false, delayed: Boolean = true) {
		// Read and change Leanback adapters only on the main thread. The API helpers
		// already perform their network requests on Dispatchers.IO.
		lifecycleScope.launch {
			if (delayed) delay(1.5.seconds)
			if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch

			// Always re-read personal progress when returning to Home, even if a
			// websocket notification or local playback timestamp was missed.
			watchRows.forEach { (it.adapter as ItemRowAdapter).refreshHomeRow() }
			@Suppress("UNCHECKED_CAST")
			val visibleRows = (adapter as MutableObjectAdapter<Row>).toList()
			visibleRows.filterIsInstance<ListRow>().filterNot { it in watchRows || it in intelligenceRows }.forEach { row ->
				val rowAdapter = row.adapter as? ItemRowAdapter
				if (force) rowAdapter?.Retrieve()
				else rowAdapter?.ReRetrieveIfNeeded()
			}
		}
	}

	private fun refreshIntelligence() {
		val userId = userRepository.currentUser.value?.id ?: return
		val signature = listOf(dataRefreshService.lastPlayback, dataRefreshService.lastFavoriteUpdate, dataRefreshService.lastLibraryChange)
		if (intelligenceUser == userId && intelligenceRefresh == signature) return
		intelligenceJob?.cancel()
		intelligenceUser = userId
		intelligenceRefresh = signature
		intelligenceJob = lifecycleScope.launch {
			val discover = DiscoverRepository(api)
			val results = DiscoverKind.entries.map { kind ->
				async {
					try {
						withTimeoutOrNull(15_000L) {
							discover.load(userId, kind, DiscoverSection.FOR_YOU, DiscoverMood.ACTION)
						}
					} catch (error: CancellationException) {
						throw error
					} catch (error: Exception) {
						Timber.w(error, "REDVUE Intelligence Home recommendations unavailable")
						null
					}
				}
			}.map { it.await() }
			if (userRepository.currentUser.value?.id != userId || !isAdded) return@launch
			@Suppress("UNCHECKED_CAST")
			val rowsAdapter = adapter as MutableObjectAdapter<Row>
			intelligenceRows.forEach { rowsAdapter.remove(it) }
			val presenter = CardPresenter(true, org.jellyfin.androidtv.constant.ImageType.POSTER, 132, false, redvuePosterInfo = true)
			// Leave Continue Watching and Next Up intact. Insert only genuine personal matches.
			val insertion = rowsAdapter.indexOfFirst { candidate ->
				val row = candidate as? ListRow ?: return@indexOfFirst false
				row.adapter is ItemRowAdapter && row !in watchRows
			}.let { if (it < 0) rowsAdapter.size() else it }
			intelligenceRows = results.mapIndexedNotNull { index, result ->
				val items = result?.items?.filter { it.id in result.reasons }.orEmpty().take(18)
				if (items.isEmpty()) null else {
					val itemAdapter = ItemRowAdapter(requireContext(), items, presenter, rowsAdapter, true)
					val header = if (index == 0) "Movies picked for you" else "Shows picked for you"
					ListRow(HeaderItem(header), itemAdapter).also { row ->
						itemAdapter.setRow(row)
						itemAdapter.Retrieve()
					}
				}
			}
			// Insert in rank order (movies, then shows).
			intelligenceRows.forEachIndexed { index, row -> rowsAdapter.add(insertion + index, row) }
		}
	}

	private fun refreshCurrentItem() {
		// Personal rows get a full authoritative refresh instead of a competing item update.
		val adapter = currentRow?.adapter as? ItemRowAdapter ?: return
		if (currentRow?.let { it in intelligenceRows } == true) return
		if (currentRow?.let { it in watchRows } == true) {
			adapter.refreshHomeRow()
			return
		}
		val item = currentItem ?: return

		Timber.i("Refresh item ${item.getFullName(requireContext())}")
		adapter.refreshItem(api, this, item)
	}

	override fun onDestroy() {
		watchRows.forEach { (it.adapter as ItemRowAdapter).setHomeRefreshCallback(null) }
		watchRows = emptyList()
		super.onDestroy()

		mediaManager.removeAudioEventListener(this)
	}

	private inner class ItemViewClickedListener : OnItemViewClickedListener {
		override fun onItemClicked(
			itemViewHolder: Presenter.ViewHolder?,
			item: Any?,
			rowViewHolder: RowPresenter.ViewHolder?,
			row: Row?,
		) {
			if (item is GridButton) {
				when (item.id) {
					LiveTvOption.LIVE_TV_GUIDE_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvGuide)
					LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvSchedule)
					LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvRecordings)
					LiveTvOption.LIVE_TV_SERIES_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvSeriesRecordings)
				}
			}

			if (item !is BaseRowItem) return
			if (row !is ListRow) return
			@Suppress("UNCHECKED_CAST")
			itemLauncher.launch(item, row.adapter as MutableObjectAdapter<Any>, requireContext())
		}
	}

	private inner class ItemViewSelectedListener : OnItemViewSelectedListener {
		override fun onItemSelected(
			itemViewHolder: Presenter.ViewHolder?,
			item: Any?,
			rowViewHolder: RowPresenter.ViewHolder?,
			row: Row?,
		) {
			cinemaSelectedRow = selectedPosition.coerceAtLeast(0)
			if (item !is BaseRowItem) {
				currentItem = null
				//fill in default background
				backgroundService.clearBackgrounds()
			} else {
				currentItem = item
				currentRow = row as ListRow

				val itemRowAdapter = row.adapter as? ItemRowAdapter
				itemRowAdapter?.loadMoreItemsIfNeeded(itemRowAdapter.indexOf(item))

				backgroundService.clearBackgrounds()
			}
		}
	}
}
