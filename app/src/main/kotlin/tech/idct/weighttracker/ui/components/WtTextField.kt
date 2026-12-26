package tech.idct.weighttracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme

/**
 * §12 flat: a labelled box with a hairline border that turns green on focus.
 * [password] adds the show/hide eye; [code] centres six monospaced digits.
 */
@Composable
fun WtTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    code: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null,
) {
    val colors = WtTheme.colors
    // `password` is also the name of the semantics call below.
    val isSecret = password
    var reveal by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(WtDimens.rowRadius)

    BasicTextField(
        value = value,
        onValueChange = { next ->
            onValueChange(if (code) next.filter(Char::isDigit).take(6) else next)
        },
        modifier = modifier
            .fillMaxWidth()
            .testTag(label)
            .semantics { if (isSecret) password() },
        textStyle = TextStyle(
            fontSize = if (code) 22.sp else 15.sp,
            color = colors.onSurface,
            fontFamily = if (code) RobotoMono else null,
            letterSpacing = if (code) 8.sp else 0.sp,
            textAlign = if (code) TextAlign.Center else TextAlign.Start,
        ),
        cursorBrush = SolidColor(colors.onTrack),
        singleLine = true,
        interactionSource = interaction,
        visualTransformation = if (password && !reveal) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                // Not NumberPassword: IMEs treat password fields as sensitive and
                // hide the clipboard suggestion, which is how most people enter a
                // code they just copied out of their mail app.
                code -> KeyboardType.Number
                // The dots are only what the app draws. Told that this is text, a keyboard shows
                // the password among its suggestions and may learn it. Also while it is revealed.
                password -> KeyboardType.Password
                else -> keyboardType
            },
            imeAction = imeAction,
        ),
        // Overriding this unconditionally left the IME's Done key inert on every
        // field, because no caller passes onDone.
        keyboardActions = if (onDone != null) {
            KeyboardActions(onDone = { onDone() })
        } else {
            KeyboardActions.Default
        },
        // The label and the box are part of the field. That is what gives an edit box a name and
        // still lets a screen reader say what was typed: a description on it would replace the
        // text. And all of it answers a tap, not only the line of text.
        decorationBox = { field ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    label,
                    style = TextStyle(fontSize = 11.5.sp, letterSpacing = 0.3.sp),
                    color = if (focused) colors.onTrack else colors.muted,
                    modifier = Modifier.padding(start = 4.dp).readAloud(label),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(shape)
                        .background(colors.surface)
                        .border(
                            if (focused) 1.5.dp else WtDimens.hairline,
                            if (focused) colors.onTrack else colors.outline,
                            shape,
                        )
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) { field() }
                    if (password) {
                        IconTapTarget(
                            icon = if (reveal) WtIcons.VisibilityOff else WtIcons.Visibility,
                            onClick = { reveal = !reveal },
                            modifier = Modifier.padding(start = 8.dp),
                            tint = colors.muted,
                            iconSize = 20.dp,
                            contentDescription = if (reveal) "Hide password" else "Show password",
                        )
                    }
                }
            }
        },
    )
}
