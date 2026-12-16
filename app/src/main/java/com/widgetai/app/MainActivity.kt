package com.widgetai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.widgetai.app.launcher.requestPinCanvasWidget
import com.widgetai.app.renderer.WidgetPreview
import com.widgetai.app.spec.SAMPLE_WIDGET_JSON
import com.widgetai.app.ui.ApiScreen
import com.widgetai.app.ui.EditorScreen
import com.widgetai.app.ui.GenerationScreen
import com.widgetai.app.ui.GeneralScreen
import com.widgetai.app.ui.StudioPager
import com.widgetai.app.ui.rememberReduceMotion
import com.widgetai.app.ui.switchTab
import com.widgetai.app.ui.HomeScreen
import com.widgetai.app.ui.LibraryScreen
import com.widgetai.app.ui.StudioGlyph
import com.widgetai.app.ui.StudioIcon
import com.widgetai.app.ui.StudioPage
import com.widgetai.app.ui.SupportingText
import com.widgetai.app.ui.WidgetTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { WidgetStudio(viewModel()) { requestPinCanvasWidget(this, it) } }
    }
}

private enum class Tab(val title: String, val icon: StudioGlyph) {
    Home("Home", StudioGlyph.Home),
    Library("Library", StudioGlyph.Library),
    Settings("Settings", StudioGlyph.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidgetStudio(model: StudioViewModel, requestPin: (String) -> Boolean) {
    val preferences by model.preferences.collectAsStateWithLifecycle()
    val widgets by model.widgets.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    val pager = rememberPagerState { Tab.entries.size }
    val scope = rememberCoroutineScope()
    val tab = Tab.entries[pager.currentPage].takeIf { route == "studio" || route == null }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model) { model.messages.collect { snackbar.showSnackbar(it) } }

    fun pin(json: String) {
        val message = if (requestPin(json)) "Confirm placement in your launcher."
        else "Pinning unavailable. Add the Canvas sample from your home-screen widget picker."
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message)
        }
    }
    val reduceMotion = rememberReduceMotion()
    fun openGeneration(id: Long = 0L) { nav.navigate("generate/$id") { launchSingleTop = true } }
    fun openEditor() { nav.navigate("editor/0") { launchSingleTop = true } }
    fun openApi() { nav.navigate("api") { launchSingleTop = true } }
    fun openTab(tab: Tab) { scope.launch { pager.switchTab(tab.ordinal, reduceMotion) } }
    BackHandler(enabled = route == "studio" && pager.currentPage != Tab.Home.ordinal) { openTab(Tab.Home) }

    WidgetTheme(preferences.darkOverride, preferences.dynamicColor) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(when (route) {
                        "editor/{id}" -> "Widget editor"
                        "api" -> "API settings"
                        "generate/{id}" -> "AI studio"
                        else -> if (tab == Tab.Home) "WidgetAI" else tab?.title ?: "WidgetAI"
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
                NavHost(navController = nav, startDestination = "studio") {
                    composable("studio") {
                        StudioPager(state = pager) { page ->
                            when (Tab.entries[page]) {
                                Tab.Home -> HomeScreen(
                                    keyStatus = if (preferences.keyConfigured) "API key saved on this device" else "Connect a provider when ready",
                                    openEditor = ::openEditor,
                                    openLibrary = { openTab(Tab.Library) },
                                    openApi = ::openApi,
                                    pinSample = { pin(SAMPLE_WIDGET_JSON) },
                                    openGeneration = { openGeneration() },
                                )
                                Tab.Library -> LibraryScreen(widgets, busy, { it.title }, ::openEditor,
                                    { nav.navigate("editor/${it.id}") { launchSingleTop = true } },
                                    { model.duplicate(it.id) }, { pin(it.specJson) }, { model.delete(it.id) },
                                    refine = { openGeneration(it.id) }, specJson = { it.specJson })
                                Tab.Settings -> GeneralScreen(preferences.darkOverride, preferences.dynamicColor, busy, model::setTheme, model::setDynamic, ::openApi)
                            }
                        }
                    }
                    composable("api") {
                        ApiScreen(preferences, busy, model::saveApi, model::clearKey, model::clearHeaders, model::testConnection)
                    }
                    composable("generate/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val id = entry.arguments?.getLong("id") ?: 0L
                        val source = widgets?.firstOrNull { it.id == id }
                        if (id == 0L || source != null) {
                            GenerationScreen(source, preferences, ::openApi) {
                                if (nav.currentBackStackEntry == entry) { nav.popBackStack(); openTab(Tab.Library) }
                            }
                        } else StudioPage { SupportingText(if (widgets == null) "Loading design…" else "Design no longer exists.") }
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
