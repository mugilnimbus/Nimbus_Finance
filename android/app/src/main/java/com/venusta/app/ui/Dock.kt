package com.venusta.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.venusta.app.ui.theme.VenustaVisuals
import kotlin.math.abs

/** Space the screens leave at the bottom so the dock never covers their last row. */
internal val DockClearance = 112.dp

/**
 * The one control at the bottom of every screen. It replaces the tab bar and the floating buttons.
 *
 * | Gesture | Result |
 * |---|---|
 * | Tap the left button | Section menu |
 * | Swipe left or right on the dock | Next or previous section |
 * | Tap the text, or swipe up | Assistant |
 * | Camera | Invoice photo to the assistant |
 * | Plus | Manual entry menu |
 */
@Composable
fun GlassDock(
    current: AppTab,
    sections: List<AppTab>,
    backdrop: BackdropState,
    menuOpen: Boolean,
    onToggleMenu: () -> Unit,
    onSwipe: (Int) -> Unit,
    onAsk: () -> Unit,
    onPhoto: (Uri) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = VenustaVisuals.accents
    val density = LocalDensity.current
    val swipeDistance = with(density) { 56.dp.toPx() }
    val shape = RoundedCornerShape(50)
    Column(modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 14.dp)
                .fillMaxWidth()
                .height(60.dp)
                .aiGlow(30.dp)
                .clip(shape)
                .backdropBlur(backdrop, 24.dp, accents.glassStrong.copy(alpha = accents.glassStrong.alpha * .8f), accents.glassStrong.copy(alpha = .94f).compositeOver(accents.background))
                .aiEdge(shape)
                .pointerInput(current) {
                    var drag = Offset.Zero
                    detectDragGestures(
                        onDragStart = { drag = Offset.Zero },
                        onDragEnd = {
                            when {
                                abs(drag.x) > abs(drag.y) && abs(drag.x) > swipeDistance -> onSwipe(if (drag.x < 0) 1 else -1)
                                drag.y < -swipeDistance * .8f && abs(drag.y) > abs(drag.x) -> onAsk()
                            }
                        }
                    ) { change, amount -> change.consume(); drag += amount }
                }
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Surface(
                onClick = onToggleMenu,
                modifier = Modifier.size(46.dp).semantics { contentDescription = if (menuOpen) "Close sections" else "Sections, now ${current.label}" },
                shape = CircleShape,
                color = Color.Transparent,
                border = if (menuOpen) null else BorderStroke(1.dp, accents.glassEdge),
                contentColor = if (menuOpen) accents.onGradient else MaterialTheme.colorScheme.onSurface
            ) {
                Box(
                    Modifier.fillMaxSize().then(if (menuOpen) Modifier.background(auroraGradient()) else Modifier),
                    contentAlignment = Alignment.Center
                ) { Icon(if (menuOpen) Icons.Default.Close else current.icon, null, Modifier.size(22.dp)) }
            }
            Row(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50))
                    .clickable(onClickLabel = "Open the finance assistant", role = Role.Button, onClick = onAsk)
                    .padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Ask, or add an entry…", color = accents.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
            PhotoSourceButton(onPhoto)
            Surface(
                onClick = onAdd,
                modifier = Modifier.size(46.dp).semantics { contentDescription = "Add entry" },
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = accents.onGradient
            ) { Box(Modifier.fillMaxSize().background(auroraGradient()), contentAlignment = Alignment.Center) { Icon(Icons.Default.Add, null, Modifier.size(24.dp)) } }
        }
    }
}

/** Camera or file, then the photo goes to the assistant. */
@Composable
fun PhotoSourceButton(onPhoto: (Uri) -> Unit, enabled: Boolean = true, onError: (String) -> Unit = {}) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val uri = cameraUri
        if (captured && uri != null) onPhoto(uri)
    }
    fun openCamera() {
        runCatching { createInvoiceCaptureUri(context) }
            .onSuccess { uri -> cameraUri = uri; camera.launch(uri) }
            .onFailure { onError(it.message ?: "The camera could not be opened") }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openCamera() else onError("Camera permission is needed to take a photo. You can still choose an image.")
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onPhoto(uri) }
    Box {
        IconButton(onClick = { menu = true }, enabled = enabled) {
            Icon(Icons.Outlined.CameraAlt, "Add an invoice photo", tint = VenustaVisuals.accents.muted)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("Take photo") },
                leadingIcon = { Icon(Icons.Default.PhotoCamera, null) },
                onClick = {
                    menu = false
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera()
                    else permission.launch(Manifest.permission.CAMERA)
                }
            )
            DropdownMenuItem(
                text = { Text("Choose image or PDF") },
                leadingIcon = { Icon(Icons.Default.PhotoLibrary, null) },
                onClick = { menu = false; gallery.launch(arrayOf("image/*", "application/pdf")) }
            )
        }
    }
}

/** The section list that opens above the dock. Tapping outside or Back closes it. */
@Composable
fun SectionMenu(
    visible: Boolean,
    current: AppTab,
    sections: List<AppTab>,
    badges: Map<AppTab, Int>,
    onSelect: (AppTab) -> Unit,
    onDismiss: () -> Unit
) {
    val accents = VenustaVisuals.accents
    BackHandler(enabled = visible, onBack = onDismiss)
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize()
                .background(accents.background.copy(alpha = if (accents.dark) .62f else .45f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
        )
    }
    AnimatedVisibility(
        visible,
        enter = fadeIn() + slideInVertically { it / 6 },
        exit = fadeOut() + slideOutVertically { it / 6 },
        modifier = Modifier.fillMaxSize()
    ) {
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(start = 16.dp, bottom = 104.dp), contentAlignment = Alignment.BottomStart) {
            Column(
                Modifier.width(230.dp)
                    .glass(RoundedCornerShape(24.dp), MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .97f), accents.glassEdge)
                    .padding(8.dp)
            ) {
                sections.forEach { tab ->
                    val active = tab == current
                    Row(
                        Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(16.dp))
                            .then(if (active) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = .16f)) else Modifier)
                            .clickable { onSelect(tab) }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(tab.icon, null, Modifier.size(21.dp), tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.width(14.dp))
                        Text(tab.label, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        badges[tab]?.takeIf { it > 0 }?.let { Text(it.toString(), style = MaterialTheme.typography.labelMedium, color = accents.muted) }
                    }
                }
            }
        }
    }
}
