package com.widgetai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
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
import com.widgetai.app.launcher.requestPinWidget
import com.widgetai.app.runtime.WidgetRuntime
import com.widgetai.app.ui.*
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { WidgetStudio(viewModel()) { requestPinWidget(this, it) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidgetStudio(model: StudioViewModel, requestPin: suspend (String) -> Boolean) {
    val preferences by model.preferences.collectAsStateWithLifecycle()
    val widgets by model.widgets.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route ?: "library"
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(model) { model.messages.collect { snackbar.showSnackbar(it) } }

    fun open(route: String) { nav.navigate(route) { launchSingleTop = true } }
    fun pin(code: String) {
        scope.launch {
            val message = if (requestPin(code)) "Confirm placement in your launcher."
            else "This launcher can’t add it from here. Long-press the home screen, open Widgets, and add WidgetAI."
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message)
        }
    }

    WidgetTheme(preferences.darkOverride, preferences.dynamicColor) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(when (route) {
                        "editor/{id}", "starter/{name}" -> "Widget editor"
                        "api" -> "API settings"
                        "settings" -> "Settings"
                        "generate/{id}" -> "AI Studio"
                        else -> "Library"
                    }) },
                    navigationIcon = {
                        if (route != "library") {
                            IconButton(onClick = { nav.popBackStack() }, modifier = Modifier.semantics { contentDescription = "Back" }) {
                                StudioIcon(StudioGlyph.Back)
                            }
                        }
                    },
                    actions = {
                        if (route == "library") {
                            IconButton(onClick = { open("settings") }, modifier = Modifier.semantics { contentDescription = "Settings" }) {
                                StudioIcon(StudioGlyph.Settings)
                            }
                        }
                    },
                )
            },
            floatingActionButton = {
                if (route == "library") ExtendedFloatingActionButton(
                    onClick = { open("generate/0") },
                    icon = { StudioIcon(StudioGlyph.Sample) },
                    text = { Text("AI Studio") },
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Box(Modifier.padding(padding)) {
                NavHost(
                    navController = nav, startDestination = "library",
                    enterTransition = { fadeIn(tween(150)) + slideInVertically(tween(180)) { it / 28 } },
                    exitTransition = { fadeOut(tween(90)) },
                    popEnterTransition = { fadeIn(tween(140)) },
                    popExitTransition = { fadeOut(tween(100)) + slideOutVertically(tween(140)) { it / 28 } },
                ) {
                    composable("library") {
                        LibraryScreen(widgets, busy, { it.title }, { open("starter/tasks") }, { open("starter/$it") },
                            { open("editor/${it.id}") }, { model.duplicate(it.id) }, { pin(it.code) }, { model.delete(it.id) },
                            refine = { open("generate/${it.id}") }, code = { it.code })
                    }
                    composable("settings") {
                        GeneralScreen(preferences.darkOverride, preferences.dynamicColor, busy, model::setTheme, model::setDynamic) { open("api") }
                    }
                    composable("api") {
                        ApiScreen(preferences, busy, model::saveApi, model::clearKey, model::clearHeaders, model::testConnection)
                    }
                    composable("generate/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val id = entry.arguments?.getLong("id") ?: 0L
                        val source = widgets?.firstOrNull { it.id == id }
                        if (id == 0L || source != null) {
                            GenerationScreen(source, preferences, { open("api") }) {
                                if (nav.currentBackStackEntry == entry) nav.popBackStack()
                            }
                        } else StudioPage { SupportingText(if (widgets == null) "Loading design…" else "Design no longer exists.") }
                    }
                    composable("starter/{name}") { entry ->
                        val (file, title) = STARTERS.firstOrNull { it.first == entry.arguments?.getString("name") } ?: STARTERS.first()
                        val context = LocalContext.current
                        EditorScreen(title, "", remember(file) { WidgetRuntime.starter(context, file) }, busy) { name, prompt, code ->
                            model.saveWidget(0L, name, prompt, code) {
                                if (nav.currentBackStackEntry == entry) nav.popBackStack()
                            }
                        }
                    }
                    composable("editor/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val id = entry.arguments?.getLong("id") ?: 0L
                        val widget = widgets?.firstOrNull { it.id == id }
                        if (widget == null) {
                            StudioPage { SupportingText(if (widgets == null) "Loading widget…" else "Widget no longer exists.") }
                        } else {
                            EditorScreen(widget.title, widget.prompt, widget.code, busy) { name, prompt, code ->
                                model.saveWidget(id, name, prompt, code) {
                                    if (nav.currentBackStackEntry == entry) nav.popBackStack()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
