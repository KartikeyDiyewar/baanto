package com.expenses.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expenses.app.ui.components.core.AppText
import com.expenses.app.ui.components.core.RaisedSurface
import com.expenses.app.ui.components.core.designLineHeight
import com.expenses.app.ui.motion.FadeThroughContent
import com.expenses.app.ui.theme.AppColors
import com.expenses.app.ui.theme.AppTheme
import com.expenses.app.ui.theme.Glass
import com.expenses.app.ui.theme.Radius
import com.expenses.app.ui.theme.Space

/**
 * The colour of a [BalanceCard] (Figma variant `Tone`). The card's label always says in words what the amount
 * means, so the tone is never the only signal.
 */
enum class BalanceCardTone {
    /** Green card: money the user is owed, or the month's total. The default. */
    Positive,

    /** Pink card: money the user owes. */
    Negative,

    /** Grey card: nothing owed either way. */
    Neutral,
}

/**
 * The large summary card at the top of Home, Groups and a group's page: a small upper-case label,
 * one big amount and a line of detail under it, on a raised coloured face.
 *
 * The card fills the width it is given and grows taller when the label or caption wraps. The amount always
 * stays on one line and whole: if it is too long for the card at full size it is drawn smaller, never cut.
 *
 * @param label what the amount is, for example "Spent in November". Shown in upper case.
 * @param amount the amount as it should be shown, for example "₹18,240" (see `formatRupees`).
 * @param caption the detail under the amount, for example "from 4 friends".
 * @param modifier outer modifier. The 5dp band under the card is part of the card's height.
 * @param tone which of the three colours to use.
 * @param onClick called when the card is tapped, or null when the card does nothing on tap.
 * @param fadeKey what the card shows, for example Home's Me or Family view. When it changes, the label, amount and
 * caption fade through (`design/spec/motion.md`, "Fade-through") while the face stays; null (the default) swaps them
 * in place.
 * @param ring the month ring at the face's top right (v0.3.3 91, 93; suggestion 9), or null for none (92). It is its own
 * button, [onRingClick]; the label and the amount keep clear of it, and it fades through with them.
 * @param onRingClick called when the ring is tapped.
 */
@Composable
fun BalanceCard(
    label: String,
    amount: String,
    caption: String,
    modifier: Modifier = Modifier,
    tone: BalanceCardTone = BalanceCardTone.Positive,
    onClick: (() -> Unit)? = null,
    fadeKey: Any? = null,
    ring: MonthRingData? = null,
    onRingClick: () -> Unit = {},
) {
    val themeColors = AppTheme.colors
    val style = tone.heroStyle(themeColors)
    val ringClick by rememberUpdatedState(onRingClick)
    // A tappable card is already read as one item. A card that is not tappable is grouped here,
    // so a screen reader says label, amount and caption together.
    val grouping = if (onClick == null) Modifier.semantics(mergeDescendants = true) {} else Modifier
    RaisedSurface(
        faceColor = style.face,
        edgeColor = style.edge,
        modifier = modifier.fillMaxWidth().then(grouping),
        cornerRadius = Radius.xl,
        border = BorderStroke(1.2.dp, style.borderBrush),
        faceBrush = style.faceBrush,
        onClick = onClick,
        role = Role.Button,
        contentAlignment = Alignment.TopStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(style.glowColor.copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(size.width * 0.9f, size.height * 0.1f),
                            radius = size.maxDimension * 0.72f,
                        ),
                        center = Offset(size.width * 0.9f, size.height * 0.1f),
                        radius = size.maxDimension * 0.72f,
                    )
                },
        ) {
            val text = BalanceCardText(fadeKey, label, amount, caption, ring)
            if (fadeKey == null) {
                BalanceCardContent(
                    text = text,
                    labelColor = style.labelColor,
                    amountColor = style.amountColor,
                    captionColor = style.captionColor,
                    ringColor = style.ringColor,
                    onRingClick = { ringClick() },
                )
            } else {
                FadeThroughContent(targetState = text, contentKey = { it.key }) { shown ->
                    BalanceCardContent(
                        text = shown,
                        labelColor = style.labelColor,
                        amountColor = style.amountColor,
                        captionColor = style.captionColor,
                        ringColor = style.ringColor,
                        onRingClick = { ringClick() },
                    )
                }
            }
        }
    }
}

/** What a [BalanceCard] says, with the key its fade-through follows. */
@Immutable
private data class BalanceCardText(
    val key: Any?,
    val label: String,
    val amount: String,
    val caption: String,
    val ring: MonthRingData?,
)

/** How far the month ring sits below the face's top edge (v0.3.3 91, 93: 18, where the text has 20). */
private val RingTop = 18.dp

/**
 * The room the label and the amount leave at their end for the month ring: the ring and `space/8`. The caption runs
 * under the ring at full width, as drawn.
 */
private val RingRoom = MonthRingSize + Space.s8

/** The label, amount and caption on the card's face, and the month ring at the top right when there is one. */
@Composable
private fun BalanceCardContent(
    text: BalanceCardText,
    labelColor: Color,
    amountColor: Color,
    captionColor: Color,
    ringColor: Color,
    onRingClick: () -> Unit,
) {
    val clearOfRing = if (text.ring != null) Modifier.padding(end = RingRoom) else Modifier
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(Space.s20),
            verticalArrangement = Arrangement.spacedBy(Space.s4),
        ) {
            AppText(
                text = text.label.uppercase(),
                style = AppTheme.type.label,
                color = labelColor,
                // Screen readers get the label as it was written, not the capitals.
                modifier = clearOfRing
                    .semantics { contentDescription = text.label },
            )
            BalanceAmount(amount = text.amount, color = amountColor, modifier = clearOfRing)
            AppText(text = text.caption, style = AppTheme.type.bodyMStrong, color = captionColor)
        }
        text.ring?.let { ring ->
            MonthRing(
                amounts = ring.amounts,
                description = ring.description,
                color = ringColor,
                onClick = onRingClick,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = RingTop, end = Space.s20),
            )
        }
    }
}

/**
 * The big amount in `Amount/XL`. It keeps to one line: when the amount is too wide for the card (a large sum,
 * or a large font size setting) the text is drawn smaller, down to the `Heading/L` size, so no digit is lost.
 */
@Composable
private fun BalanceAmount(amount: String, color: Color, modifier: Modifier = Modifier) {
    val type = AppTheme.type
    BasicText(
        text = amount,
        // The box is the 56dp Amount/XL line, as in the design, at every step of the size.
        modifier = modifier.designLineHeight(type.amountXL),
        style = type.amountXL.copy(color = color),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(
            minFontSize = type.headingL.fontSize,
            maxFontSize = type.amountXL.fontSize,
        ),
    )
}

/** The three colours one tone needs: the face, the band under it, and the text on the face. */
@Immutable
private class BalanceCardStyle(
    val face: Color,
    val faceBrush: Brush,
    val edge: Color,
    val borderBrush: Brush,
    val glowColor: Color,
    val labelColor: Color,
    val amountColor: Color,
    val captionColor: Color,
    val ringColor: Color,
)

private fun BalanceCardTone.heroStyle(theme: AppColors): BalanceCardStyle = when (this) {
    BalanceCardTone.Positive -> if (theme.isDark) {
        BalanceCardStyle(
            face = Glass.balancePositiveDarkFace,
            faceBrush = Brush.linearGradient(listOf(Glass.balancePositiveDarkStart, Glass.balancePositiveDarkMid, Glass.balancePositiveDarkEnd)),
            edge = Glass.balancePositiveDarkEdge,
            borderBrush = Brush.verticalGradient(listOf(theme.brandPrimary.copy(alpha = 0.72f), Glass.balancePositiveDarkBorder)),
            glowColor = theme.brandPrimary,
            labelColor = Glass.balancePositiveDarkLabel,
            amountColor = Color.White,
            captionColor = Glass.balancePositiveDarkCaption,
            ringColor = Glass.balancePositiveDarkRing,
        )
    } else {
        BalanceCardStyle(
            face = Glass.balancePositiveLightFace,
            faceBrush = Brush.linearGradient(listOf(Glass.balancePositiveLightStart, Glass.balancePositiveLightEnd)),
            edge = Glass.balancePositiveLightEdge,
            borderBrush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Glass.balancePositiveLightBorder)),
            glowColor = Color.White,
            labelColor = Glass.balancePositiveLightLabel,
            amountColor = Color.White,
            captionColor = Glass.balancePositiveLightCaption,
            ringColor = Color.White,
        )
    }
    BalanceCardTone.Negative -> if (theme.isDark) {
        BalanceCardStyle(
            face = Glass.balanceNegativeDarkFace,
            faceBrush = Brush.linearGradient(listOf(Glass.balanceNegativeDarkStart, Glass.balanceNegativeDarkMid, Glass.balanceNegativeDarkEnd)),
            edge = Glass.balanceNegativeDarkEdge,
            borderBrush = Brush.verticalGradient(listOf(theme.accentPink.copy(alpha = 0.7f), Glass.balanceNegativeDarkBorder)),
            glowColor = theme.accentPink,
            labelColor = Glass.balanceNegativeDarkLabel,
            amountColor = Color.White,
            captionColor = Glass.balanceNegativeDarkCaption,
            ringColor = Glass.balanceNegativeDarkRing,
        )
    } else {
        BalanceCardStyle(
            face = Glass.balanceNegativeLightFace,
            faceBrush = Brush.linearGradient(listOf(Glass.balanceNegativeLightStart, Glass.balanceNegativeLightEnd)),
            edge = Glass.balanceNegativeLightEdge,
            borderBrush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.3f), Glass.balanceNegativeLightBorder)),
            glowColor = Color.White,
            labelColor = Glass.balanceNegativeLightLabel,
            amountColor = Color.White,
            captionColor = Glass.balanceNegativeLightCaption,
            ringColor = Color.White,
        )
    }
    BalanceCardTone.Neutral -> BalanceCardStyle(
        face = theme.bgSurfaceRaised,
        faceBrush = Brush.linearGradient(
            if (theme.isDark) listOf(Glass.balanceNeutralDarkStart, Glass.balanceNeutralDarkEnd)
            else listOf(theme.bgSurface, theme.bgSurfaceRaised),
        ),
        edge = if (theme.isDark) Glass.balanceNeutralDarkEdge else theme.edgeNeutral,
        borderBrush = Brush.verticalGradient(listOf(theme.borderSubtle, theme.borderSubtle.copy(alpha = 0.55f))),
        glowColor = theme.brandPrimary,
        labelColor = theme.textSecondary,
        amountColor = theme.textPrimary,
        captionColor = theme.textSecondary,
        ringColor = theme.textPrimary,
    )
}
