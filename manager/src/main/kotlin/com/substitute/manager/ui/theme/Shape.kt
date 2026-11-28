package com.substitute.manager.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousRoundedRectangle
import com.substitute.manager.ui.components.G2RoundedCorners.g2

@Immutable
data class AppShapes(
    val iconSmall: ContinuousRoundedRectangle = ContinuousRoundedRectangle(12.dp, continuity = g2),
    val cardLarge: ContinuousRoundedRectangle = ContinuousRoundedRectangle(24.dp, continuity = g2),
    val cardMedium: ContinuousRoundedRectangle = ContinuousRoundedRectangle(16.dp, continuity = g2),
    val buttonMedium: ContinuousRoundedRectangle = ContinuousRoundedRectangle(16.dp, continuity = g2),
    val dialog: ContinuousRoundedRectangle = ContinuousRoundedRectangle(28.dp, continuity = g2),
    val tag: ContinuousRoundedRectangle = ContinuousRoundedRectangle(8.dp, continuity = g2)
)

object AppShape {
    val shapes = AppShapes()
}
