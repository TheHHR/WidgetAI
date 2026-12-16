package com.widgetai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.widgetai.app.renderer.WidgetPreview
import com.widgetai.app.spec.SAMPLE_WIDGET_JSON
import com.widgetai.app.ui.ApiScreen
import com.widgetai.app.ui.EditorScreen
import com.widgetai.app.ui.GeneralScreen
import com.widgetai.app.ui.HomeScreen
import com.widgetai.app.ui.LibraryScreen
import com.widgetai.app.ui.StudioGlyph
import com.widgetai.app.ui.StudioIcon
import com.widgetai.app.ui.StudioPage
import com.widgetai.app.ui.SupportingText
import com.widgetai.app.ui.WidgetTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { WidgetStudio(viewModel()) }
    }
}

private enum class Tab(val route: String, val title: String, val icon: StudioGlyph) {
    Home("home", "Home", StudioGlyph.Home),
    Library("library", "Library", StudioGlyph.Library),
    Settings("settings", "Settings", StudioGlyph.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidgetStudio(model: StudioViewModel) {
    val preferences by model.preferences.collectAsStateWithLifecycle()
    val widgets by model.widgets.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    val tab = Tab.entries.firstOrNull { it.route == route }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model) { model.messages.collect { snackbar.showSnackbar(it) } }

    fun openEditor() { nav.navigate("editor/0") { launchSingleTop = true } }
    fun openApi() { nav.navigate("api") { launchSingleTop = true } }
    fun openTab(tab: Tab) {
        nav.navigate(tab.route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    WidgetTheme(preferences.darkOverride, preferences.dynamicColor) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(when (route) {
                        "editor/{id}" -> "Widget editor"
                        "api" -> "API settings"
                        "home", null -> "WidgetAI"
                        else -> tab?.title ?: "WidgetAI"
                    }) },
                    navigationIcon = {
                        if (tab == null && route != null) {
                            IconButton(onClick = { nav.popBackStack() }, modifier = Modifier.semantics { contentDescription = "Back" }) {
                                StudioIcon(StudioGlyph.Back)
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (tab != null) NavigationBar {
                    Tab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = item == tab,
                            onClick = { openTab(item) },
                            icon = { StudioIcon(item.icon) },
                            label = { Text(item.title) },
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Box(Modifier.padding(padding)) {
                NavHost(navController = nav, startDestination = Tab.Home.route) {
                    composable(Tab.Home.route) {
                        HomeScreen(
                            keyStatus = if (preferences.keyConfigured) "API key saved on this device" else "Connect a provider when ready",
                            openEditor = ::openEditor,
                            openLibrary = { openTab(Tab.Library) },
                            openApi = ::openApi,
                        )
                    }
                    composable(Tab.Library.route) {
                        LibraryScreen(widgets, busy, { it.title }, ::openEditor,
                            { nav.navigate("editor/${it.id}") { launchSingleTop = true } },
                            { model.duplicate(it.id) }, { model.delete(it.id) })
                    }
                    composable(Tab.Settings.route) {
                        GeneralScreen(preferences.darkOverride, preferences.dynamicColor, busy, model::setTheme, model::setDynamic, ::openApi)
                    }
                    composable("api") {
                        ApiScreen(preferences, busy, model::saveApi, model::clearKey, model::clearHeaders, model::testConnection)
                    }
                    composable("editor/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val id = entry.arguments?.getLong("id") ?: 0L
                        val widget = widgets?.firstOrNull { it.id == id }
                        if (id != 0L && widget == null) {
                            StudioPage { SupportingText(if (widgets == null) "Loading widget…" else "Widget no longer exists.") }
                        } else {
                            EditorScreen(widget?.title ?: "Hello, widgets", widget?.prompt.orEmpty(), widget?.specJson ?: SAMPLE_WIDGET_JSON,
                                busy, preview = { WidgetPreview(it) }) { name, prompt, json ->
                                model.saveWidget(id, name, prompt, json) {
                                    if (nav.currentBackStackEntry == entry) { nav.popBackStack(); openTab(Tab.Library) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
