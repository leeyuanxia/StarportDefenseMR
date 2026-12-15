package com.starport.defense.mr.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.starport.defense.mr.state.StarportViewModel
import com.starport.defense.mr.ui.theme.AppColors
import kotlin.math.roundToInt

/** Direct continuous control in the lobby and the in-game toolbar. */
@Composable
internal fun ImmersionChip(state: StarportViewModel.UiState, vm: StarportViewModel) {
    val percent = state.immersionLevel
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier.size(263.dp, 38.dp)
            .background(Color(0xE0112A38), shape)
            .border(1.dp, AppColors.shieldCyan.copy(alpha = 0.58f), shape)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("透视", color = AppColors.warmWhite, fontSize = 12.sp, maxLines = 1)
        Slider(
            value = percent / 100f,
            onValueChange = { vm.setLocalSky((it * 100f).roundToInt()) },
            modifier = Modifier.weight(1f),
        )
        Text("星空", color = AppColors.warmWhite, fontSize = 12.sp, maxLines = 1)
        Text("$percent%", modifier = Modifier.width(40.dp), color = AppColors.shieldCyan,
            fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}
