package bd.info.saif.note

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import bd.info.saif.note.data.SaifPrefs
import bd.info.saif.note.design.SaifTokens
import bd.info.saif.note.ui.screens.SplashScreen
import kotlinx.coroutines.delay
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import bd.info.saif.note.design.SaifNoteTheme
import bd.info.saif.note.overlay.FloatingService
import bd.info.saif.note.ui.NotesViewModel
import bd.info.saif.note.ui.ThemeState
import bd.info.saif.note.ui.screens.AboutScreen
import bd.info.saif.note.ui.screens.NoteEditorScreen
import bd.info.saif.note.ui.screens.NotesListScreen
import bd.info.saif.note.ui.screens.SettingsScreen
import bd.info.saif.note.widget.SaifNoteWidget

/**
 * MainActivity — app shell (Step 1): navigation for S01/S02/S06/S10 + About,
 * tokens wired in via SaifNoteTheme. The overlay (S03/S04/S05) lives in
 * FloatingService; the widget (S09) is SaifNoteWidget.
 *
 * Intents: OPEN_NOTE (extra "note_id", from widget/reminder/overlay),
 * NEW_NOTE (from widget / floating menu).
 */
class MainActivity : ComponentActivity() {

    private val app get() = application as SaifNoteApp

    private val viewModel: NotesViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                NotesViewModel(app.repository, applicationContext) as T
        }
    }

    private var navController: NavHostController? = null

    /**
     * BUG-013: the note the user tried to float while the overlay
     * permission was off. Remembered so the float can be retried the
     * moment the permission is granted and the app resumes — the user
     * used to have to tap "Float" again, with nothing telling them to.
     */
    private var pendingFloatNoteId: String? = null

    /**
     * v5: share-to-SaifNote — the id of a text just shared in from another
     * app, waiting for the user to accept or decline floating it.
     */
    private val shareOfferNoteId = mutableStateOf<String?>(null)

    /**
     * BUG-008: Android 13+ needs a runtime grant for notifications, or
     * reminder notifications silently never appear. Asked once, on first
     * launch — never nagged again after a denial (SaifPrefs flag). The
     * Settings screen also shows the state with a path to system settings.
     */
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* result is reflected in Settings; nothing to do here */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED &&
            !SaifPrefs.isNotificationPermissionAsked(this)
        ) {
            SaifPrefs.setNotificationPermissionAsked(this)
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // BUG-007 safety net: fire reminders missed for any reason while
        // the app was not running (not just across a reboot).
        viewModel.fireDueReminders()
        // Shared theme (1.2.0): load the ONE saved theme value (default
        // Dark) into ThemeState before the first composition.
        ThemeState.init(this)
        setContent {
            // Shared theme (1.2.0): ONE setting for the whole app, held by
            // ThemeState — the top-bar toggle, Settings → Appearance and
            // the floating panel all write the same value, and the whole
            // app (Compose + classic floating views via SaifTokens)
            // follows. Device-follow resolves live from the system theme
            // at composition time, so a system change takes effect
            // without restarting the app.
            val theme by ThemeState.theme.collectAsState()
            val dark = when (theme) {
                SaifPrefs.THEME_LIGHT -> false
                SaifPrefs.THEME_SYSTEM -> isSystemInDarkTheme()
                else -> true
            }
            SaifTokens.applyTheme(dark)
            SaifNoteTheme(darkTheme = dark) {
                val nav = rememberNavController()
                navController = nav
                // Minimal brand splash (600 ms) — small logo only, then the list.
                var showSplash by remember { mutableStateOf(true) }
                LaunchedEffect(Unit) { delay(600); showSplash = false }
                if (showSplash) SplashScreen() else SaifNav(
                    nav, viewModel, ::floatNote
                )
                // v5: share-to-SaifNote — a text shared from another app
                // was saved; offer to float it right away.
                val offerId = shareOfferNoteId.value
                if (offerId != null) {
                    AlertDialog(
                        onDismissRequest = { shareOfferNoteId.value = null },
                        title = { Text("Shared text saved") },
                        text = { Text("Float it over other apps to read while recording?") },
                        confirmButton = {
                            TextButton(onClick = {
                                shareOfferNoteId.value = null
                                lifecycleScope.launch {
                                    app.repository.getNote(offerId)?.let { floatNote(it) }
                                }
                            }) { Text("Float now") }
                        },
                        dismissButton = {
                            TextButton(onClick = { shareOfferNoteId.value = null }) {
                                Text("Later")
                            }
                        }
                    )
                }
            }
        }
        handleIntent(intent)
        restoreFloatingNotesIfAllowed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Widgets refresh instantly after any note change (recon v3.56).
        SaifNoteWidget.refreshAll(this)
        // BUG-013: the user granted the overlay permission in system
        // Settings — float the note they were trying to float. If it is
        // still denied, the pending id stays for the next resume; nothing
        // re-opens Settings unprompted.
        pendingFloatNoteId?.let { id ->
            if (FloatingService.canDrawOverlays(this)) {
                pendingFloatNoteId = null
                viewModel.setState(id, "floating")
                FloatingService.showNote(this, id)
            }
        }
        // BUG-001: also restore here — if the service died while the app
        // was backgrounded, onCreate does not run again on return.
        restoreFloatingNotesIfAllowed()
    }

    /**
     * BUG-001: re-create floating windows the service lost (process death /
     * reboot). Skipped when the user has hidden all notes (ViewModel flag)
     * or the overlay permission is off. The service itself re-checks both
     * and skips notes that already have a window, so this is idempotent.
     * Deliberately not in SaifNoteApp.onCreate: the app process can also
     * start in the background (widget / reminder), where popping overlay
     * windows up unprompted would be wrong.
     */
    private fun restoreFloatingNotesIfAllowed() {
        if (viewModel.hiddenAll.value) return
        if (!FloatingService.canDrawOverlays(this)) return
        FloatingService.restoreFloatingNotes(this)
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            "bd.info.saif.note.OPEN_NOTE" -> {
                intent.getStringExtra("note_id")?.let { id ->
                    navController?.navigate("editor/$id") {
                        launchSingleTop = true
                    }
                }
            }
            "bd.info.saif.note.NEW_NOTE" -> {
                viewModel.createNote { id ->
                    navController?.navigate("editor/$id")
                }
            }
            // v5: share-to-SaifNote — text shared from any app (browser,
            // messenger, notes app…). Saved as a new text; the dialog
            // above offers to float it immediately.
            Intent.ACTION_SEND -> {
                if (intent.type == "text/plain") {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                    if (!text.isNullOrEmpty()) {
                        viewModel.createNoteWithBody(text) { id ->
                            shareOfferNoteId.value = id
                        }
                    }
                }
            }
        }
    }

    /** Float a note (S03): needs the overlay permission first (F01 edge). */
    private fun floatNote(note: bd.info.saif.note.data.NoteEntity) {
        if (!FloatingService.canDrawOverlays(this)) {
            // BUG-013: remember the pending float instead of dropping it.
            pendingFloatNoteId = note.id
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
            )
            return
        }
        viewModel.setState(note.id, "floating")
        FloatingService.showNote(this, note.id)
    }
}

@Composable
private fun SaifNav(
    nav: NavHostController,
    vm: NotesViewModel,
    onFloat: (bd.info.saif.note.data.NoteEntity) -> Unit
) {
    NavHost(navController = nav, startDestination = "list") {
        composable("list") {
            NotesListScreen(
                vm = vm,
                onOpenEditor = { id -> nav.navigate("editor/$id") },
                onOpenSettings = { nav.navigate("settings") },
                onOpenAbout = { nav.navigate("about") }
            )
        }
        composable(
            route = "editor/{noteId}",
            arguments = listOf(navArgument("noteId") { type = NavType.StringType })
        ) { backStack ->
            val id = backStack.arguments?.getString("noteId") ?: return@composable
            NoteEditorScreen(
                noteId = id,
                vm = vm,
                onBack = { nav.popBackStack() },
                onFloat = onFloat,
                onOpenFullscreen = { nid -> nav.navigate("fullscreen/$nid") },
                onOpenEditor = { nid -> nav.navigate("editor/$nid") }
            )
        }
        composable(
            route = "fullscreen/{noteId}",
            arguments = listOf(navArgument("noteId") { type = NavType.StringType })
        ) { backStack ->
            val id = backStack.arguments?.getString("noteId") ?: return@composable
            NoteEditorScreen(
                noteId = id,
                vm = vm,
                fullscreen = true,
                onBack = { nav.popBackStack() },
                onFloat = {},
                onOpenEditor = { nid -> nav.navigate("editor/$nid") }
            )
        }
        composable("settings") {
            SettingsScreen(
                vm = vm,
                onOpenAbout = { nav.navigate("about") },
                onBack = { nav.popBackStack() }
            )
        }
        composable("about") {
            AboutScreen(onBack = { nav.popBackStack() })
        }
    }
}
