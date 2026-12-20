package com.saifu.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saifu.android.ui.theme.LocalSaifuColors

@Composable
fun CalculatorKeyboard(
    hasPendingOperator: Boolean,
    isEditMode: Boolean,
    onDigit: (Char) -> Unit,
    onDecimal: () -> Unit,
    onOperator: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onEvaluate: () -> Unit,
    onSave: () -> Unit,
    onSaveAndContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSaifuColors.current
    val keyBg = colors.cardContainer
    val keyBorder = BorderStroke(1.dp, colors.cardBorder)
    val opBg = MaterialTheme.colorScheme.surfaceVariant
    val primaryBg = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Row 1: 7 8 9 Backspace
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            KeyButton("7", keyBg, Modifier.weight(1f), border = keyBorder) { onDigit('7') }
            KeyButton("8", keyBg, Modifier.weight(1f), border = keyBorder) { onDigit('8') }
            KeyButton("9", keyBg, Modifier.weight(1f), border = keyBorder) { onDigit('9') }
            Surface(
                onClick = onBackspace,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                shape = RoundedCornerShape(10.dp),
                color = opBg
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Backspace,
                        contentDescription = "退格",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        // Row 2: 4 5 6 +
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            KeyButton("4", keyBg, Modifier.weight(1f), border = keyBorder) { onDigit('4') }
            KeyButton("5", keyBg, Modifier.weight(1f), border = keyBorder) { onDigit('5') }
            KeyButton("6", keyBg, Modifier.weight(1f), border = keyBorder) { onDigit('6') }
            KeyButton("+", opBg, Modifier.weight(1f), fontSize = 22) { onOperator('+') }
        }
        // Row 3: 1 2 3 -
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            KeyButton("1", keyBg, Modifier.weight(1f), border = keyBorder) { onDigit('1') }
            KeyButton("2", keyBg, Modifier.weight(1f), border = keyBorder) { onDigit('2') }
            KeyButton("3", keyBg, Modifier.weight(1f), border = keyBorder) { onDigit('3') }
            KeyButton("-", opBg, Modifier.weight(1f), fontSize = 24) { onOperator('-') }
        }
        // Row 4: . 0 再记一笔/清空 保存/=
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            KeyButton(".", keyBg, Modifier.weight(1f), fontSize = 22, border = keyBorder) { onDecimal() }
            KeyButton("0", keyBg, Modifier.weight(1f), border = keyBorder) { onDigit('0') }
            if (isEditMode) {
                KeyButton("清空", opBg, Modifier.weight(1f), fontSize = 14) { onClear() }
            } else {
                KeyButton("再记一笔", opBg, Modifier.weight(1f), fontSize = 13) { onSaveAndContinue() }
            }
            val actionLabel = if (hasPendingOperator) "=" else "保存"
            KeyButton(
                label = actionLabel,
                containerColor = primaryBg,
                modifier = Modifier.weight(1f),
                contentColor = onPrimary,
                fontSize = if (hasPendingOperator) 22 else 16
            ) {
                if (hasPendingOperator) onEvaluate() else onSave()
            }
        }
    }
}

@Composable
private fun KeyButton(
    label: String,
    containerColor: Color,
    modifier: Modifier = Modifier,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    fontSize: Int = 20,
    border: BorderStroke? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = border
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = fontSize.sp,
                fontWeight = FontWeight.SemiBold,
                color = contentColor
            )
        }
    }
}
