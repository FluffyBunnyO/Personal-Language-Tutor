package app.profe.ui

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.profe.ProfeApp
import app.profe.profe

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Today", Icons.Filled.Home),
    Tab("progress", "Progress", Icons.Filled.DateRange),
    Tab("words", "Words", Icons.Filled.Star),
    Tab("settings", "Settings", Icons.Filled.Settings),
)

fun NavHostController.openLessonFlow(app: ProfeApp) {
    val state = app.repo.state.value
    val active = state.activeCourse?.let { state.activeLesson(it.language) }
    val route = when {
        active == null -> "survey"
        active.practice -> "practice/${active.id}"
        else -> "lesson/${active.id}"
    }
    navigate(route) { launchSingleTop = true }
}

@Composable
fun ProfeNavHost(activity: MainActivity) {
    val nav = rememberNavController()
    val app = activity.profe
    val request by activity.startLessonRequest
    LaunchedEffect(request) {
        if (request) {
            activity.startLessonRequest.value = false
            nav.openLessonFlow(app)
        }
    }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val appState by app.repo.state.collectAsStateWithLifecycle()
    if (appState.needsOnboarding) {
        OnboardingScreen()
        return
    }

    Scaffold(
        bottomBar = {
            if (tabs.any { it.route == route }) {
                NavigationBar {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = route == t.route,
                            onClick = {
                                nav.navigate(t.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(t.icon, contentDescription = t.label) },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad).consumeWindowInsets(pad)) {
            composable("home") {
                HomeScreen(
                    onStart = { nav.openLessonFlow(app) },
                    onWords = { nav.navigate("words") { launchSingleTop = true } },
                    onSettings = { nav.navigate("settings") { launchSingleTop = true } },
                    onLesson = { id -> nav.navigate("history/$id") },
                )
            }
            composable("progress") { DashboardScreen(onLesson = { id -> nav.navigate("history/$id") }) }
            composable("words") { VocabScreen() }
            composable("settings") { SettingsScreen() }
            composable("survey") {
                SurveyScreen(
                    onBack = { nav.popBackStack() },
                    onStarted = { id, practice ->
                        nav.navigate(if (practice) "practice/$id" else "lesson/$id") { popUpTo("survey") { inclusive = true } }
                    },
                )
            }
            composable("lesson/{id}") { e ->
                val id = e.arguments?.getString("id").orEmpty()
                LessonScreen(
                    lessonId = id,
                    onBack = { nav.popBackStack() },
                    onFinished = { completed ->
                        if (completed) nav.navigate("summary/$id") { popUpTo("home") }
                        else nav.popBackStack("home", inclusive = false)
                    },
                )
            }
            composable("practice/{id}") { e ->
                val id = e.arguments?.getString("id").orEmpty()
                PracticeScreen(
                    lessonId = id,
                    onClose = { nav.popBackStack("home", inclusive = false) },
                    onFinished = { nav.navigate("summary/$id") { popUpTo("home") } },
                )
            }
            composable("summary/{id}") { e ->
                SummaryScreen(e.arguments?.getString("id").orEmpty(), onDone = { nav.popBackStack("home", inclusive = false) })
            }
            composable("history/{id}") { e ->
                LessonDetailScreen(e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
            }
        }
    }
}
