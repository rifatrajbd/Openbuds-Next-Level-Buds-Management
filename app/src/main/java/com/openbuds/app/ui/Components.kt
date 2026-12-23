package com.openbuds.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openbuds.app.R
import com.openbuds.app.core.Battery
import com.openbuds.app.core.BudsState
import com.openbuds.app.core.EarState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Shared by every page so a message survives moving between them. */
val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = { BackButton(onBack) },
                scrollBehavior = scroll,
            )
        },
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
    ) { PageBody(it, content) }
}

@Composable
fun PageBody(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(padding).padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            content = content,
        )
    }
}

@Composable
fun BackButton(onBack: () -> Unit) = IconButton(onBack) {
    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
}

@Composable
fun SectionTitle(text: String) = Text(
    text,
    Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
)

@Composable
fun Explanation(text: String) = Text(
    text,
    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** A run of rows that reads as one card: large outer corners, small inner ones. */
@Composable
fun RowGroup(rows: List<@Composable () -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { i, row ->
            val top = if (i == 0) 24.dp else 4.dp
            val bottom = if (i == rows.lastIndex) 24.dp else 4.dp
            Surface(
                shape = RoundedCornerShape(top, top, bottom, bottom),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) { row() }
        }
    }
}

@Composable
fun Row(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
    trailing: @Composable (() -> Unit)? = null,
) = ListItem(
    headlineContent = { Text(title) },
    modifier = modifier,
    supportingContent = detail?.let { { Text(it) } },
    leadingContent = icon?.let { { Icon(it, null) } },
    trailingContent = trailing,
    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
)

@Composable
fun SwitchRow(title: String, detail: String?, icon: ImageVector?, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(title, Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange), detail, icon) { Switch(on, null) }

/** The big on/off control at the top of a feature's page. */
@Composable
fun MainSwitch(title: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (on) colors.primaryContainer else colors.surfaceContainerHighest, label = "switch")
    Surface(
        checked = on,
        onCheckedChange = onChange,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Switch },
        shape = RoundedCornerShape(28.dp),
        color = container,
        contentColor = if (on) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Switch(on, null)
        }
    }
}

/** One choice from a few, on a rounded track with a pill that slides to the selected option. */
@Composable
fun <T> PillSelector(
    options: List<T>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val index = options.indexOf(selected)
    val position by animateFloatAsState(
        index.coerceAtLeast(0).toFloat(), spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "pill"
    )
    Surface(modifier.fillMaxWidth(), shape = CircleShape, color = colors.surfaceContainerHighest) {
        BoxWithConstraints(Modifier.padding(4.dp)) {
            val width = maxWidth / options.size
            if (index >= 0) Surface(
                Modifier.offset(x = width * position).width(width).fillMaxHeight(), shape = CircleShape, color = colors.primary,
            ) {}
            Row(Modifier.fillMaxSize().selectableGroup()) {
                options.forEachIndexed { i, option ->
                    val color by animateColorAsState(
                        if (i == index) colors.onPrimary else colors.onSurfaceVariant, label = "option"
                    )
                    CompositionLocalProvider(LocalContentColor provides color) {
                        Column(
                            Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                                .selectable(i == index, role = Role.RadioButton) { onSelect(option) },
                            Arrangement.Center, Alignment.CenterHorizontally,
                        ) { content(option) }
                    }
                }
            }
        }
    }
}

/** A home screen menu entry. */
@Composable
fun Tile(title: String, status: String?, icon: ImageVector, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick, modifier, shape = RoundedCornerShape(28.dp), color = colors.surfaceContainer) {
        Column(Modifier.padding(16.dp)) {
            Surface(
                shape = CircleShape,
                color = if (active) colors.primary else colors.surfaceContainerHighest,
                contentColor = if (active) colors.onPrimary else colors.onSurfaceVariant,
            ) { Icon(icon, null, Modifier.padding(12.dp).size(24.dp)) }
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (status != null) Text(status, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

/** The scalloped shape behind illustrations. */
@Composable
fun Cookie(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val color = MaterialTheme.colorScheme.primaryContainer
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val radius = size.minDimension / 2
            val path = Path()
            for (i in 0..360) {
                val angle = i * PI / 180
                val r = radius * (0.97 + 0.03 * cos(12 * angle))
                val x = center.x + (r * cos(angle)).toFloat()
                val y = center.y + (r * sin(angle)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, color)
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onPrimaryContainer) { content() }
    }
}

/** A drawing of the pair, for models without a picture. A bud that's in the case is dimmed. */
@Composable
fun BudsIcons(state: BudsState, modifier: Modifier = Modifier) {
    @Composable
    fun bud(@DrawableRes icon: Int, ear: EarState?, tilt: Float) {
        val alpha by animateFloatAsState(if (ear == EarState.IN_CASE) 0.35f else 1f, label = "bud")
        Icon(painterResource(icon), null, Modifier.size(72.dp).rotate(tilt).alpha(alpha), MaterialTheme.colorScheme.onPrimaryContainer)
    }
    Row(modifier) {
        bud(R.drawable.ic_bud_left, state.leftEar, 8f)
        bud(R.drawable.ic_bud_right, state.rightEar, -8f)
    }
}

/** With [shown] going from false to true, the cards rise into place one after another and fill up. */
@Composable
fun BatteryRow(state: BudsState, modifier: Modifier = Modifier, shown: Boolean = true) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        @Composable
        fun RowScope.part(order: Int, label: String, @DrawableRes icon: Int, battery: Battery?, place: String?) {
            val rise by animateFloatAsState(
                if (shown) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 180f - 50f * order), label = "rise"
            )
            BatteryCard(
                label, icon, battery, place, shown,
                Modifier.weight(1f).fillMaxHeight().graphicsLayer {
                    alpha = rise.coerceIn(0f, 1f)
                    translationY = (1 - rise) * 48.dp.toPx()
                },
            )
        }
        part(0, "Left", R.drawable.ic_bud_left, state.left, state.leftEar?.label)
        part(1, "Case", R.drawable.ic_case, state.case, null)
        part(2, "Right", R.drawable.ic_bud_right, state.right, state.rightEar?.label)
    }
}

@Composable
private fun BatteryCard(
    label: String, @DrawableRes icon: Int, battery: Battery?, place: String?, filled: Boolean, modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val level by animateFloatAsState(if (filled) (battery?.level ?: 0) / 100f else 0f, tween(900), label = "battery")
    val low = battery != null && battery.level <= 20 && !battery.charging
    val detail = if (battery?.charging == true) "Charging" else place ?: if (battery == null) "Not seen" else ""
    val description = listOfNotNull(
        label, battery?.let { "${it.level} percent" } ?: "battery unknown", detail.ifEmpty { null }
    ).joinToString(", ")
    Surface(
        modifier.clearAndSetSemantics { contentDescription = description },
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(icon), null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    battery?.let { "${it.level}%" } ?: "–",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Medium,
                )
                if (battery?.charging == true) Icon(Icons.Rounded.Bolt, null, Modifier.size(20.dp))
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { level },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = if (low) colors.error else colors.primary,
                trackColor = colors.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
                gapSize = 2.dp,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(8.dp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Picture, message and one main button, used by the guided tests. */
@Composable
fun Guide(icon: ImageVector, title: String, text: String, busy: Boolean = false, action: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            Cookie(Modifier.size(176.dp)) { Icon(icon, null, Modifier.size(72.dp)) }
            if (busy) CircularProgressIndicator(Modifier.size(200.dp), strokeWidth = 6.dp, strokeCap = StrokeCap.Round)
        }
        Spacer(Modifier.height(32.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            text,
            Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        action()
    }
}
