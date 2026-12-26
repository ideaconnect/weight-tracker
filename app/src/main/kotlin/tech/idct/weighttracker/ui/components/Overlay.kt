package tech.idct.weighttracker.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme

/**
 * The dark area over a screen, and in front of it whatever [panel] draws of what is [open]. A tap
 * on the dark area closes both. It stands beside the panel and not around it: a control speaks for
 * everything inside it, and a whole sheet would be read as one button that closes.
 *
 * With [open] null both go, and until they are gone the panel is drawn from what was open last.
 * From then on it is a picture: no tap reaches it, and it is not read out.
 */
@Composable
fun <T : Any> OverScreen(open: T?, onDismiss: () -> Unit, panel: @Composable BoxScope.(T) -> Unit) {
    val last = remember { Last<T>() }
    if (open != null) last.value = open
    val drawn = last.value
    AnimatedVisibility(visible = open != null, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().silentWhile(open == null).untouchableWhile(open == null)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(WtTheme.colors.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onDismiss,
                    )
                    .semantics {
                        contentDescription = "Close"
                        // After what it closes, though it lies behind it.
                        traversalIndex = 1f
                    }
            )
            if (drawn != null) panel(drawn)
        }
    }
}

private class Last<T> {
    var value: T? = null
}

/** Every tap ends here, before anything inside hears of it. */
private fun Modifier.untouchableWhile(leaving: Boolean): Modifier =
    if (!leaving) this else pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

/**
 * What a panel, or an ending, has in common with a window of its own: it is announced by its
 * [title] when it opens, and a tap on it goes no further.
 */
fun Modifier.pane(title: String): Modifier = this
    // Not `clickable`, which would make one button of all of it.
    .pointerInput(Unit) { detectTapGestures { } }
    .semantics { paneTitle = title }

/** Nothing of a screen is read out, or can be swiped to, while something else stands over it. */
fun Modifier.silentWhile(covered: Boolean): Modifier =
    if (covered) clearAndSetSemantics { } else this

/**
 * The inside of a panel: [content] scrolls when the window is too small for it, and [buttons]
 * stay below it, in sight. In one Column with the text they got whatever height was left, which
 * at a large text size was none.
 */
@Composable
fun ColumnScope.ScrollOverButtons(
    gap: Dp,
    buttons: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier.weight(1f, fill = false).verticalScroll(scroll),
        content = content,
    )
    // A line where the text goes on behind the buttons.
    Box(
        Modifier
            .fillMaxWidth()
            .height(WtDimens.hairline)
            .background(if (scroll.canScrollForward) WtTheme.colors.outline else Color.Transparent)
    )
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = gap),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = buttons,
    )
}
