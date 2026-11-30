package com.ecosense.app.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ecosense.app.ui.theme.BackdropBlurSurface
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassPill
import kotlinx.coroutines.delay

@Composable
fun FloatingToast(
    message: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (message.isNullOrBlank()) return

    LaunchedEffect(message) {
        delay(1600L)
        onDismiss()
    }

    val colors = EcoSenseTheme.colors
    BackdropBlurSurface(
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = 96.dp)
            .glassPill(CircleShape)
            .semantics(mergeDescendants = true) {}
            .testTag("floating_toast"),
        shape = CircleShape,
        blurRadius = 10.dp
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = message,
                style = EcoSenseTypography.labelXs.copy(fontWeight = FontWeight.SemiBold),
                color = colors.text,
                maxLines = 1
            )
        }
    }
}
