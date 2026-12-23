package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.flow.filterNotNull
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.androidtv.ui.NowPlayingComposable
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.ProfilePicture
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.base.button.IconButtonDefaults
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.personal.PersonalLiveTvFragment
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.primaryImage
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinActivityViewModel

enum class MainToolbarActiveButton {
	User,
	Home,
	Discover,
	MyLibrary,
	Collections,
	Search,

	None,
}

@Composable
fun MainToolbar(
	activeButton: MainToolbarActiveButton = MainToolbarActiveButton.None,
) {
	val userRepository = koinInject<UserRepository>()
	val api = koinInject<ApiClient>()

	// Prevent user image to disappear when signing out by skipping null values
	val currentUser by remember { userRepository.currentUser.filterNotNull() }.collectAsState(null)
	val userImage = remember(currentUser) { currentUser?.primaryImage?.getUrl(api) }

	MainToolbar(
		userImage = userImage,
		activeButton = activeButton,
	)
}

@Composable
private fun MainToolbar(
	userImage: String? = null,
	activeButton: MainToolbarActiveButton,
) {
	val focusRequester = remember { FocusRequester() }
	val viewsRepository = koinInject<UserViewsRepository>()
	val viewsFlow = remember(viewsRepository) { viewsRepository.views }
	val views by viewsFlow.collectAsState(initial = emptyList())
	val navigationRepository = koinInject<NavigationRepository>()
	val mediaManager = koinInject<MediaManager>()
	val sessionRepository = koinInject<SessionRepository>()
	val settingsViewModel = koinActivityViewModel<SettingsViewModel>()
	val activity = LocalActivity.current
	val activeButtonColors = ButtonDefaults.colors(
		containerColor = JellyfinTheme.colorScheme.buttonActive,
		contentColor = JellyfinTheme.colorScheme.onButtonActive,
	)

	Toolbar(
		balancedSides = false,
		modifier = Modifier
			.focusRestorer(focusRequester)
			.focusGroup(),
		start = {
			ToolbarButtons(spacing = 4.dp) {
				Logo(Modifier.width(96.dp).height(34.dp))
				val userImagePainter = rememberAsyncImagePainter(userImage)
				val userImageState by userImagePainter.state.collectAsState()
				val userImageVisible = userImageState is AsyncImagePainter.State.Success

				IconButton(
					onClick = {
						if (activeButton != MainToolbarActiveButton.User) {
							mediaManager.clearAudioQueue()
							sessionRepository.destroyCurrentSession()

							// Open login activity
							activity?.startActivity(ActivityDestinations.startup(activity))
							activity?.finishAfterTransition()
						}
					},
					colors = if (activeButton == MainToolbarActiveButton.User) activeButtonColors else ButtonDefaults.colors(),
					contentPadding = if (userImageVisible) PaddingValues(3.dp) else IconButtonDefaults.ContentPadding,
				) {
					ProfilePicture(
						url = userImage,
						contentDescription = stringResource(R.string.lbl_switch_user),
						modifier = Modifier
							.aspectRatio(1f)
							.clip(IconButtonDefaults.Shape)
					)
				}

				NowPlayingComposable(
					onFocusableChange = {},
				)
			}
		},
		center = {
			// The standard eight links fit more comfortably without the generic
			// 58dp minimum button width. Keep horizontal scrolling for small
			// displays, unusually long library names, or audio controls.
			ToolbarButtons(
				spacing = 2.dp,
				modifier = Modifier
					.focusRequester(focusRequester)
					.horizontalScroll(rememberScrollState())
			) {
				NavigationTab(
					label = stringResource(R.string.lbl_home),
					active = activeButton == MainToolbarActiveButton.Home,
					onClick = {
						if (activeButton != MainToolbarActiveButton.Home)
							navigationRepository.navigate(Destinations.home, replace = true)
					},
				)
				NavigationTab("Discover", activeButton == MainToolbarActiveButton.Discover) {
					if (activeButton != MainToolbarActiveButton.Discover)
						navigationRepository.navigate(Destinations.discover)
				}
				NavigationTab("Library", activeButton == MainToolbarActiveButton.MyLibrary) {
					if (activeButton != MainToolbarActiveButton.MyLibrary)
						navigationRepository.navigate(Destinations.myLibrary)
				}
				NavigationTab("Collections", activeButton == MainToolbarActiveButton.Collections) {
					if (activeButton != MainToolbarActiveButton.Collections)
						navigationRepository.navigate(Destinations.franchiseCollections)
				}
				val navigationViews = views.filter { isToolbarLibrary(it.collectionType) }
					.sortedBy { toolbarLibraryOrder(it.collectionType) }
				val typeCounts = navigationViews.groupingBy { it.collectionType }.eachCount()
				for (view in navigationViews) {
					val label = toolbarLibraryLabel(view.collectionType, view.name, (typeCounts[view.collectionType] ?: 0) > 1)
					NavigationTab(label) {
						if (view.collectionType == CollectionType.LIVETV)
							navigationRepository.navigate(Destinations.liveTvGuide)
						else navigationRepository.navigate(Destinations.libraryBrowser(view))
					}
				}
				NavigationTab("Live TV") {
					navigationRepository.navigate(fragmentDestination<PersonalLiveTvFragment>())
				}
			}
		},
		end = {
			ToolbarButtons(spacing = 4.dp) {
				IconButton(
					onClick = {
						if (activeButton != MainToolbarActiveButton.Search) {
							navigationRepository.navigate(Destinations.search())
						}
					},
					colors = if (activeButton == MainToolbarActiveButton.Search) activeButtonColors else ButtonDefaults.colors(),
				) {
					Icon(
						imageVector = ImageVector.vectorResource(R.drawable.ic_search),
						contentDescription = stringResource(R.string.lbl_search),
					)
				}
				IconButton(
					onClick = { settingsViewModel.show() },
				) {
					Icon(
						imageVector = ImageVector.vectorResource(R.drawable.ic_settings),
						contentDescription = stringResource(R.string.lbl_settings),
					)
				}

				ToolbarClock()
			}
		}
	)
}

/** Red marks the current destination; a white pill marks remote focus. */
@Composable
private fun NavigationTab(
	label: String,
	active: Boolean = false,
	onClick: () -> Unit,
) {
	ButtonBase(
		onClick = onClick,
		modifier = Modifier.defaultMinSize(minWidth = 42.dp, minHeight = 40.dp)
			.widthIn(max = 116.dp)
			.semantics { selected = active },
		colors = ButtonDefaults.colors(
			containerColor = if (active) Color(0xFFE50914) else Color.Transparent,
			contentColor = if (active) Color.White else Color(0xFFE2E2E2),
			focusedContainerColor = Color(0xFFF4F4F4),
			focusedContentColor = Color(0xFF101010),
		),
	) {
		Text(
			label,
			modifier = Modifier.align(Alignment.Center).padding(horizontal = 6.dp, vertical = 8.dp),
			fontWeight = FontWeight.Bold,
			maxLines = 1,
			softWrap = false,
			overflow = TextOverflow.Ellipsis,
		)
	}
}
