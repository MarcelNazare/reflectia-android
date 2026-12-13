package com.example.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.core.UiState
import com.example.data.GeminiReflectionService
import com.example.data.ReflectiaRepository
import com.example.data.authStateFlow
import com.example.data.signOut
import com.example.ui.components.ProfileSettingsSheet
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CommonsScreen
import com.example.ui.screens.CommunityPostDetailScreen
import com.example.ui.screens.ComposeThoughtScreen
import com.example.ui.screens.GrowthScreen
import com.example.ui.screens.ThoughtDetailScreen
import com.example.ui.screens.ThoughtsScreen
import com.example.viewmodel.ReflectiaViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

const val ROUTE_THOUGHTS = "thoughts"
const val ROUTE_GROWTH = "growth"
const val ROUTE_COMMONS = "commons"
const val ROUTE_COMPOSE = "compose"
const val ROUTE_THOUGHT_DETAIL = "thought_detail/{thoughtId}"
const val ROUTE_COMMUNITY_DETAIL = "community_detail/{postId}"

private data class ReflectiaTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topLevelTabs = listOf(
    ReflectiaTab(
        route = ROUTE_THOUGHTS,
        labelRes = R.string.nav_thoughts,
        selectedIcon = Icons.Rounded.AutoStories,
        unselectedIcon = Icons.Outlined.AutoStories,
        testTag = "nav_thoughts_tab"
    ),
    ReflectiaTab(
        route = ROUTE_GROWTH,
        labelRes = R.string.nav_growth,
        selectedIcon = Icons.Rounded.Spa,
        unselectedIcon = Icons.Outlined.Spa,
        testTag = "nav_growth_tab"
    ),
    ReflectiaTab(
        route = ROUTE_COMMONS,
        labelRes = R.string.nav_commons,
        selectedIcon = Icons.Rounded.Forum,
        unselectedIcon = Icons.Outlined.Forum,
        testTag = "nav_commons_tab"
    )
)

@Composable
fun ReflectiaRoot(
    isDarkTheme: Boolean,
    onToggleTheme: (Boolean) -> Unit,
    auth: FirebaseAuth = Firebase.auth
) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            AuthenticatedReflectiaShell(
                currentUserId = user.uid,
                fallbackDisplayName = user.displayName ?: "Thinker",
                photoUrl = user.photoUrl?.toString(),
                isDarkTheme = isDarkTheme,
                onToggleTheme = onToggleTheme
            )
        }
    }
}

@Composable
private fun AuthenticatedReflectiaShell(
    currentUserId: String,
    fallbackDisplayName: String,
    photoUrl: String?,
    isDarkTheme: Boolean,
    onToggleTheme: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: ReflectiaViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                ReflectiaViewModel(
                    repository = ReflectiaRepository(db),
                    geminiService = GeminiReflectionService(),
                    currentUserId = currentUserId,
                    initialDisplayName = fallbackDisplayName
                )
            }
        }
    )

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showTopLevelNav = currentRoute in setOf(ROUTE_THOUGHTS, ROUTE_GROWTH, ROUTE_COMMONS)

    val profileState by viewModel.userProfile.collectAsStateWithLifecycle()
    val thoughtsState by viewModel.thoughtsState.collectAsStateWithLifecycle()
    val growthPlanState by viewModel.growthPlanState.collectAsStateWithLifecycle()
    val communityPostsState by viewModel.communityPostsState.collectAsStateWithLifecycle()

    val isSavingThought by viewModel.isSavingThought.collectAsStateWithLifecycle()
    val thoughtAnalysisState by viewModel.thoughtAnalysisState.collectAsStateWithLifecycle()
    val growthGenerationState by viewModel.growthGenerationState.collectAsStateWithLifecycle()
    val socraticReplyState by viewModel.socraticReplyState.collectAsStateWithLifecycle()
    val socraticConversations by viewModel.socraticConversations.collectAsStateWithLifecycle()
    val actionError by viewModel.actionError.collectAsStateWithLifecycle()
    val actionMessage by viewModel.actionMessage.collectAsStateWithLifecycle()

    val profile = (profileState as? UiState.Success)?.data
    val displayName = profile?.displayName?.ifBlank { fallbackDisplayName } ?: fallbackDisplayName
    val anonymousAlias = profile?.anonymousAlias?.ifBlank { "Quiet Observer" } ?: "Quiet Observer"

    var showProfileSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(actionError, actionMessage) {
        val text = actionError ?: actionMessage
        if (!text.isNullOrBlank()) {
            snackbarHostState.showSnackbar(text)
            viewModel.clearFeedback()
        }
    }

    if (showProfileSheet) {
        ProfileSettingsSheet(
            displayName = displayName,
            anonymousAlias = anonymousAlias,
            isDarkTheme = isDarkTheme,
            onToggleTheme = onToggleTheme,
            onSaveAlias = { alias -> viewModel.updateAnonymousAlias(alias) },
            onSignOut = {
                showProfileSheet = false
                signOut(credentialManager, scope)
            },
            onDismiss = { showProfileSheet = false }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 720.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showTopLevelNav && !useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.background,
                        tonalElevation = 0.dp
                    ) {
                        topLevelTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onBackground,
                                    selectedTextColor = MaterialTheme.colorScheme.onBackground,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = MaterialTheme.colorScheme.surfaceVariant
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showTopLevelNav && useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.background
                    ) {
                        topLevelTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onBackground,
                                    selectedTextColor = MaterialTheme.colorScheme.onBackground,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = MaterialTheme.colorScheme.surfaceVariant
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_THOUGHTS,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ROUTE_THOUGHTS) {
                        ThoughtsScreen(
                            thoughtsState = thoughtsState,
                            displayName = displayName,
                            photoUrl = photoUrl,
                            onOpenProfile = { showProfileSheet = true },
                            onComposeClick = { navController.navigate(ROUTE_COMPOSE) },
                            onThoughtClick = { thoughtId ->
                                viewModel.resetAiStates()
                                navController.navigate("thought_detail/$thoughtId")
                            }
                        )
                    }

                    composable(ROUTE_GROWTH) {
                        val count = (thoughtsState as? UiState.Success)?.data?.size ?: 0
                        GrowthScreen(
                            growthPlanState = growthPlanState,
                            generationState = growthGenerationState,
                            thoughtCount = count,
                            displayName = displayName,
                            photoUrl = photoUrl,
                            onOpenProfile = { showProfileSheet = true },
                            onGeneratePlan = { viewModel.generateGrowthPlan() },
                            onTogglePractice = { plan, title -> viewModel.togglePractice(plan, title) },
                            onToggleMilestone = { plan, milestoneId -> viewModel.toggleMilestone(plan, milestoneId) }
                        )
                    }

                    composable(ROUTE_COMMONS) {
                        CommonsScreen(
                            postsState = communityPostsState,
                            anonymousAlias = anonymousAlias,
                            displayName = displayName,
                            photoUrl = photoUrl,
                            onOpenProfile = { showProfileSheet = true },
                            onPostClick = { postId ->
                                navController.navigate("community_detail/$postId")
                            }
                        )
                    }

                    composable(ROUTE_COMPOSE) {
                        ComposeThoughtScreen(
                            isSaving = isSavingThought,
                            anonymousAlias = anonymousAlias,
                            onBack = { navController.popBackStack() },
                            onSave = { title, content, tag, mood, analyze, share ->
                                viewModel.createThought(
                                    title = title,
                                    content = content,
                                    tag = tag,
                                    mood = mood,
                                    analyzeWithGemini = analyze,
                                    shareAnonymously = share,
                                    onCreated = { newId ->
                                        navController.navigate("thought_detail/$newId") {
                                            popUpTo(ROUTE_COMPOSE) { inclusive = true }
                                        }
                                    }
                                )
                            }
                        )
                    }

                    composable(
                        route = ROUTE_THOUGHT_DETAIL,
                        arguments = listOf(navArgument("thoughtId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val thoughtId = backStackEntry.arguments?.getString("thoughtId").orEmpty()
                        val singleThoughtFlow = remember(thoughtId) { viewModel.observeSingleThought(thoughtId) }
                        val singleThoughtState by singleThoughtFlow.collectAsStateWithLifecycle()

                        ThoughtDetailScreen(
                            thoughtState = singleThoughtState,
                            analysisState = thoughtAnalysisState,
                            socraticState = socraticReplyState,
                            socraticHistory = socraticConversations[thoughtId].orEmpty(),
                            onBack = { navController.popBackStack() },
                            onDelete = { id ->
                                viewModel.deleteThought(id) {
                                    navController.popBackStack()
                                }
                            },
                            onAnalyze = { thought -> viewModel.analyzeExistingThought(thought) },
                            onShareAnonymously = { thought -> viewModel.shareExistingThought(thought) },
                            onSendFollowUp = { thought, prompt ->
                                viewModel.sendSocraticFollowUp(thought, prompt)
                            }
                        )
                    }

                    composable(
                        route = ROUTE_COMMUNITY_DETAIL,
                        arguments = listOf(navArgument("postId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val postId = backStackEntry.arguments?.getString("postId").orEmpty()
                        val postFlow = remember(postId) { viewModel.observeCommunityPost(postId) }
                        val commentsFlow = remember(postId) { viewModel.observeCommunityComments(postId) }
                        val resonatedFlow = remember(postId) { viewModel.observeUserResonated(postId) }

                        val postState by postFlow.collectAsStateWithLifecycle()
                        val commentsState by commentsFlow.collectAsStateWithLifecycle()
                        val hasResonated by resonatedFlow.collectAsStateWithLifecycle()

                        CommunityPostDetailScreen(
                            postState = postState,
                            commentsState = commentsState,
                            hasResonated = hasResonated,
                            currentUserId = currentUserId,
                            onBack = { navController.popBackStack() },
                            onToggleResonance = { id, currentlyResonated ->
                                viewModel.toggleResonance(id, currentlyResonated)
                            },
                            onAddComment = { id, body, onSent ->
                                viewModel.addCommunityComment(id, body, onSent)
                            },
                            onDeletePost = { id ->
                                viewModel.deleteCommunityPost(id) {
                                    navController.popBackStack()
                                }
                            },
                            onDeleteComment = { pId, cId ->
                                viewModel.deleteCommunityComment(pId, cId)
                            }
                        )
                    }
                }
            }
        }
    }
}
