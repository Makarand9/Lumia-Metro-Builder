package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.PipelineStage
import com.example.ui.theme.MetroAmber
import com.example.ui.theme.MetroBlack
import com.example.ui.theme.MetroBlue
import com.example.ui.theme.MetroBorder
import com.example.ui.theme.MetroBorderStrong
import com.example.ui.theme.MetroCyan
import com.example.ui.theme.MetroGreenBright
import com.example.ui.theme.MetroMonoFamily
import com.example.ui.theme.MetroRed
import com.example.ui.theme.MetroSurface
import com.example.ui.theme.MetroSurfaceSubtle
import com.example.ui.theme.MetroTextMuted
import com.example.ui.theme.MetroTextSecondary
import com.example.ui.theme.MetroWhite

private val SharpZeroShape = RoundedCornerShape(0.dp)

@Composable
fun MetroPivotHeader(
    title: String,
    subtitle: String,
    statusBadgeText: String,
    statusBadgeColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp)
            .background(MetroBlack)
            .border(width = 1.dp, color = MetroBorder, shape = SharpZeroShape)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_metro_header_bg_1796018689067),
            contentDescription = stringResource(R.string.cd_header_artwork),
            contentScale = ContentScale.Crop,
            alpha = 0.65f,
            modifier = Modifier.matchParentSize()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            MetroBlack.copy(alpha = 0.95f),
                            MetroBlack.copy(alpha = 0.72f),
                            MetroBlack.copy(alpha = 0.25f)
                        )
                    )
                )
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MetroBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.displayLarge,
                    color = MetroWhite,
                    maxLines = 1
                )
            }
            MetroStatusChip(
                text = statusBadgeText,
                accentColor = statusBadgeColor
            )
        }
        // Bottom sharp Metro cobalt accent hairline
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.32f)
                .height(2.dp)
                .background(MetroBlue)
        )
    }
}

@Composable
fun MetroStatusChip(
    text: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(MetroBlack.copy(alpha = 0.88f), shape = SharpZeroShape)
            .border(1.dp, accentColor, SharpZeroShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(accentColor, SharpZeroShape)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MetroWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MetroTileSurface(
    modifier: Modifier = Modifier,
    accentBarColor: Color? = null,
    borderColor: Color = MetroBorder,
    backgroundColor: Color = MetroSurface,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = SharpZeroShape,
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (accentBarColor != null) {
                        Modifier.drawBehind {
                            drawRect(
                                color = accentBarColor,
                                size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)
                            )
                        }
                    } else {
                        Modifier
                    }
                )
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun MetroSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .height(8.dp)
                    .background(MetroBlue, SharpZeroShape)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MetroTextSecondary
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun MetroPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    containerColor: Color = MetroBlue,
    testTag: String = ""
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = SharpZeroShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = MetroWhite,
            disabledContainerColor = MetroBorder,
            disabledContentColor = MetroTextMuted
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        modifier = modifier
            .heightIn(min = 50.dp)
            .let { if (testTag.isNotEmpty()) it.testTag(testTag) else it }
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MetroOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    borderColor: Color = MetroBorderStrong,
    contentColor: Color = MetroWhite,
    testTag: String = ""
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = SharpZeroShape,
        border = BorderStroke(1.dp, if (enabled) borderColor else MetroBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MetroSurface,
            contentColor = contentColor,
            disabledContentColor = MetroTextMuted
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .let { if (testTag.isNotEmpty()) it.testTag(testTag) else it }
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MetroTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    isPassword: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 8,
    monospace: Boolean = false,
    keyboardType: KeyboardType = if (isPassword) KeyboardType.Password else KeyboardType.Text,
    testTag: String = ""
) {
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MetroTextSecondary
        )
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = {
                if (placeholder.isNotEmpty()) {
                    Text(
                        text = placeholder,
                        style = if (monospace) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                        color = MetroTextMuted
                    )
                }
            },
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            textStyle = (if (monospace) {
                MaterialTheme.typography.bodyMedium.copy(fontFamily = MetroMonoFamily, fontSize = 13.sp)
            } else {
                MaterialTheme.typography.bodyLarge
            }).copy(color = MetroWhite),
            shape = SharpZeroShape,
            visualTransformation = if (isPassword && !passwordVisible) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            trailingIcon = if (isPassword) {
                {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = stringResource(R.string.cd_toggle_visibility),
                            tint = MetroTextSecondary
                        )
                    }
                }
            } else null,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MetroSurfaceSubtle,
                unfocusedContainerColor = MetroSurfaceSubtle,
                focusedBorderColor = MetroBlue,
                unfocusedBorderColor = MetroBorderStrong,
                cursorColor = MetroBlue,
                focusedTextColor = MetroWhite,
                unfocusedTextColor = MetroWhite
            ),
            modifier = Modifier
                .fillMaxWidth()
                .let { if (testTag.isNotEmpty()) it.testTag(testTag) else it }
        )
    }
}

@Composable
fun MetroPipelineStepper(
    stage: PipelineStage,
    modifier: Modifier = Modifier
) {
    val steps = listOf(
        1 to "01 GEMINI",
        2 to "02 GITHUB",
        3 to "03 COMPILE",
        4 to "04 APPX"
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        steps.forEach { (index, label) ->
            val isCompleted = stage == PipelineStage.COMPLETED ||
                (stage.stepIndex > index && stage != PipelineStage.FAILED)
            val isActive = stage.stepIndex == index &&
                stage != PipelineStage.IDLE &&
                stage != PipelineStage.COMPLETED &&
                stage != PipelineStage.FAILED
            val isFailed = stage == PipelineStage.FAILED

            val barColor = when {
                isCompleted -> MetroGreenBright
                isActive -> MetroBlue
                isFailed -> MetroRed.copy(alpha = 0.55f)
                else -> MetroBorder
            }
            val textColor = when {
                isCompleted -> MetroGreenBright
                isActive -> MetroWhite
                else -> MetroTextMuted
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .background(MetroSurface, SharpZeroShape)
                    .border(1.dp, if (isActive) MetroBlue else MetroBorder, SharpZeroShape)
                    .padding(horizontal = 6.dp, vertical = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(barColor, SharpZeroShape)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun MetroTerminalLog(
    title: String,
    emptyMessage: String,
    logs: List<LogEntry>,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            listState.animateScrollToItem(logs.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MetroSurfaceSubtle, SharpZeroShape)
            .border(1.dp, MetroBorder, SharpZeroShape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MetroSurface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(if (logs.isNotEmpty()) MetroBlue else MetroTextMuted)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$title (${logs.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MetroWhite
                )
            }
            if (logs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clickable(onClick = onClear)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = stringResource(R.string.cd_clear_logs),
                        tint = MetroTextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.build_clear_logs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MetroTextSecondary
                    )
                }
            }
        }

        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
            ) {
                Text(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MetroTextMuted
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 240.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(logs, key = { it.id }) { entry ->
                    val tagColor = when (entry.level) {
                        LogLevel.STEP -> MetroBlue
                        LogLevel.SUCCESS -> MetroGreenBright
                        LogLevel.WARNING -> MetroAmber
                        LogLevel.ERROR -> MetroRed
                        LogLevel.INFO -> MetroCyan
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = entry.timestamp,
                            style = MaterialTheme.typography.bodySmall,
                            color = MetroTextMuted
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "[${entry.stageTag}]",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = tagColor
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = entry.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (entry.level == LogLevel.ERROR) MetroRed else MetroWhite,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
