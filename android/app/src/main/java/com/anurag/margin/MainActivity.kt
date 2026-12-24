package com.anurag.margin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.anurag.margin.ui.HomeActions
import com.anurag.margin.ui.Layers
import com.anurag.margin.ui.Margin
import com.anurag.margin.ui.MarginTheme
import com.anurag.margin.ui.MediaViewer
import com.anurag.margin.ui.PostActions
import com.anurag.margin.ui.PostScreen
import com.anurag.margin.ui.TimelineScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: FeedModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent { MarginTheme { Content() } }
    }

    override fun onResume() {
        super.onResume()
        model.resume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    @Composable
    private fun Content() {
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        var source by remember { mutableStateOf<String?>(null) }
        var toSave by remember { mutableStateOf<Snapshot?>(null) }
        val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::openUri) }
        val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val snapshot = toSave
            if (uri != null && snapshot != null) {
                contentResolver.openOutputStream(uri)?.use { it.write(SnapshotJson.pretty(snapshot).toByteArray()) }
                toast("Saved")
            }
        }
        val connection = model.connection
        val actions = remember(connection) {
            PostActions(
                connection = connection,
                onOpen = model::open,
                onMedia = { post, index -> model.viewer = Viewer(post, index) },
                onSave = model::toggleSaved,
                onShare = { post -> linkTo(post)?.let(::shareText) ?: toast("This post is too long for a link") },
                onCopyLink = { post ->
                    val link = linkTo(post)
                    if (link == null) toast("This post is too long for a link")
                    else clipboard().setPrimaryClip(ClipData.newPlainText("Post link", link))
                },
                onSource = { source = it },
                onSaveJson = { post ->
                    toSave = post.snapshot
                    saveJson.launch("margin-${post.author.handle}.json")
                },
            )
        }
        val home = remember {
            HomeActions(
                onPaste = {
                    val text = clipboard().primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
                    if (text.isNullOrBlank()) model.message = "The clipboard is empty." else open(text)
                },
                onOpenFile = { openFile.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
                onForget = { entry ->
                    model.forget(entry)
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar("Removed", "Undo", duration = SnackbarDuration.Short)
                        if (result == SnackbarResult.ActionPerformed) model.restore(entry)
                    }
                },
            )
        }

        LaunchedEffect(model.message) {
            val text = model.message ?: return@LaunchedEffect
            snackbar.showSnackbar(text, duration = SnackbarDuration.Short)
            model.message = null
        }

        Box(Modifier.fillMaxSize()) {
            Layers(model.layers, base = { TimelineScreen(model, actions, home) }) { layer, onBack ->
                PostScreen(layer.post, model.isSaved(layer.post), actions, onBack, ::openUrl)
            }
            val viewer = model.viewer
            if (viewer != null && connection != null) {
                key(viewer) { MediaViewer(viewer, connection) { model.viewer = null } }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { data ->
                Snackbar(data, containerColor = Margin.colors.primary, contentColor = Color.White, actionColor = Color.White)
            }
        }
        source?.let { url -> SourceDialog(url) { source = null } }
        model.problem?.let { problem -> ProblemDialog(problem) { model.problem = null } }
    }

    @Composable
    private fun SourceDialog(url: String, onDismiss: () -> Unit) {
        val colors = Margin.colors
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = if (colors.dark) colors.muted else colors.card,
            title = { Text("Leave for X?") },
            text = { Text("You blocked X on this phone, so this may not load. If it does, the rest of X comes with it.", color = colors.mutedFg) },
            confirmButton = { TextButton(onDismiss) { Text("Stay here") } },
            dismissButton = {
                TextButton({
                    onDismiss()
                    openUrl(url)
                }) { Text("Open X", color = colors.mutedFg) }
            },
        )
    }

    @Composable
    private fun ProblemDialog(problem: Opened, onDismiss: () -> Unit) {
        val colors = Margin.colors
        val (title, body) = when (problem) {
            is Opened.UrlOnly ->
                if (problem.x) "This link has no post inside" to "Margin can't load a post from its X address. Ask for it to be added to your feed instead."
                else "This link has no post inside" to "Margin only opens its own reader links."
            is Opened.Invalid -> "That didn't open" to problem.error
            is Opened.Post -> return
        }
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = if (colors.dark) colors.muted else colors.card,
            title = { Text(title) },
            text = { Text(body, color = colors.mutedFg) },
            confirmButton = { TextButton(onDismiss) { Text("OK") } },
        )
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data?.let { uri ->
                if (uri.scheme == "content" || uri.scheme == "file") openUri(uri) else open(uri.toString())
            }
            Intent.ACTION_SEND -> {
                val stream = intent.streamUri()
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                when {
                    text != null -> open(text)
                    stream != null -> openUri(stream)
                }
            }
        }
    }

    private fun open(input: String) {
        val setup = Connection.parse(input, anyHost = BuildConfig.DEBUG)
        if (setup != null) return model.connect(setup)
        when (val result = Importer.open(input)) {
            is Opened.Post -> model.openSnapshot(result.snapshot)
            else -> model.problem = result
        }
    }

    private fun openUri(uri: Uri) {
        val bytes = try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (out.size() <= Limits.MAX_BYTES) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        }
        when {
            bytes == null -> model.problem = Opened.Invalid("That file could not be read.")
            bytes.size > Limits.MAX_BYTES -> model.problem = Opened.Invalid("That file is larger than 48 KB.")
            else -> open(String(bytes, Charsets.UTF_8))
        }
    }

    /** A reader link carries the post itself, so it opens anywhere. A feed post is shared by its address on X. */
    private fun linkTo(post: FeedPost): String? = post.snapshot?.let(Share::link) ?: post.url

    private fun clipboard() = getSystemService(ClipboardManager::class.java)

    private fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, null))
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: Exception) {
            toast("No app can open that link")
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    @Suppress("DEPRECATION")
    private fun Intent.streamUri(): Uri? =
        if (android.os.Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else getParcelableExtra(Intent.EXTRA_STREAM)
}
