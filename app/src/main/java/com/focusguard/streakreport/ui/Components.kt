package com.focusguard.streakreport.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.streakreport.ui.theme.*

@Composable
fun SrCardBox(
    modifier: Modifier = Modifier,
    borderColor: Color = SrLine,
    bgColor: Color = SrCard,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(16.dp),
        content = content
    )
}

@Composable
fun SrPill(text: String, color: Color = SrAmber) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(99.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(text, color = color, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SrBarRow(label: String, c: Int, n: Int) {
    val pct = if (n > 0) (c * 100.0 / n).toInt() else 0
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = SrMute, fontSize = 12.5.sp, modifier = Modifier.width(72.dp), maxLines = 1)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(SrTile)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth((pct / 100f).coerceIn(0f, 1f))
                    .background(SrGreen)
            )
        }
        Text(
            if (n > 0) "$pct%" else "–",
            color = SrMute,
            fontSize = 12.5.sp,
            modifier = Modifier.width(44.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}

@Composable
fun SrDropdown(
    label: String,
    valueLabel: String,
    options: List<Pair<String, String>>,
    isError: Boolean = false,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(bottom = 4.dp))
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SrCard)
                    .border(1.dp, if (isError) SrRed else SrLine, RoundedCornerShape(10.dp))
                    .clickable { expanded = true }
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(valueLabel, color = SrText, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                Text("▾", color = SrMute, fontSize = 13.sp)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.background(SrTile)
            ) {
                options.forEach { (k, lbl) ->
                    DropdownMenuItem(
                        text = { Text(lbl, color = SrText, fontSize = 14.sp) },
                        onClick = {
                            expanded = false
                            onSelect(k)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun SrScaleRow(
    selected: Int?,
    onSelect: (Int) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (1..5).forEach { n ->
            val on = selected == n
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) SrGreen.copy(alpha = 0.16f) else SrTile)
                    .border(1.dp, if (on) SrGreen else SrLine, RoundedCornerShape(10.dp))
                    .clickable { onSelect(n) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "$n",
                    color = if (on) SrGreen else SrText,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 14.sp
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SrChipGroup(
    options: List<Pair<String, String>>,
    selected: Set<String>,
    onToggle: (String) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (k, lbl) ->
            val on = k in selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(if (on) SrGreen.copy(alpha = 0.16f) else SrCard)
                    .border(1.dp, if (on) SrGreen else SrLine, RoundedCornerShape(99.dp))
                    .clickable { onToggle(k) }
                    .padding(horizontal = 13.dp, vertical = 7.dp)
            ) {
                Text(lbl, color = if (on) SrGreen else SrText, fontSize = 13.5.sp)
            }
        }
    }
}

@Composable
fun SrTaskRow(label: String, done: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (done) SrGreen.copy(alpha = 0.08f) else SrTile)
            .border(1.dp, if (done) SrGreen else SrLine, RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(if (done) SrGreen else Color.Transparent)
                .border(1.5.dp, if (done) SrGreen else SrMute, RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (done) Text("✓", color = Color(0xFF04251A), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, color = SrText, fontSize = 14.sp)
    }
}

@Composable
fun SrButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    amber: Boolean = false,
    active: Boolean = false,
    enabled: Boolean = true,
    pill: Boolean = false,
    compact: Boolean = false,
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    val bg = when {
        primary -> SrGreen
        danger -> SrRed.copy(alpha = 0.14f)
        amber -> SrAmber.copy(alpha = 0.10f)
        active -> SrGreen.copy(alpha = 0.16f)
        else -> SrTile
    }
    val fg = when {
        primary -> Color(0xFF04251A)
        danger -> SrRed
        amber -> SrAmber
        active -> SrGreen
        else -> SrText
    }
    val border = when {
        primary -> SrGreen
        danger -> SrRed
        amber -> SrAmber.copy(alpha = 0.4f)
        active -> SrGreen
        else -> SrLine
    }
    val pad = if (compact) PaddingValues(horizontal = 12.dp, vertical = 6.dp) else PaddingValues(horizontal = 12.dp, vertical = 11.dp)
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = if (compact) modifier.defaultMinSize(minWidth = 1.dp, minHeight = 32.dp) else modifier,
        shape = RoundedCornerShape(if (pill) 99.dp else 10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = bg,
            contentColor = fg,
            disabledContainerColor = bg.copy(alpha = 0.35f),
            disabledContentColor = fg.copy(alpha = 0.35f)
        ),
        border = BorderStroke(1.dp, border),
        contentPadding = pad
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(if (compact) 15.dp else 17.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text,
            fontWeight = if (primary || danger || amber || active) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = if (compact) 12.5.sp else 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
