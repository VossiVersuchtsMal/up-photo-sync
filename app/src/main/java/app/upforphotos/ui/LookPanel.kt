package app.upforphotos.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.upforphotos.R
import androidx.compose.foundation.border

@Composable
internal fun Logo(profile: ColorProfile, size: Dp, modifier: Modifier = Modifier) =
    Image(painterResource(profile.logo), null, modifier.size(size).clip(RoundedCornerShape(24)))

/** Brightness and colour profile; the logo and the launcher icon follow the profile. */
@Composable
internal fun LookPanel(brightness: Brightness, profile: ColorProfile, onChange: (Brightness, ColorProfile) -> Unit) = Panel {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        Brightness.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == brightness, onClick = { onChange(option, profile) },
                shape = SegmentedButtonDefaults.itemShape(index, Brightness.entries.size),
                icon = {},
            ) { Text(stringResource(option.label)) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).selectableGroup(), Arrangement.SpaceBetween) {
        ColorProfile.entries.forEach { option ->
            val selected = option == profile
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .selectable(selected, role = Role.RadioButton) { onChange(brightness, option) }.padding(4.dp),
                Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
            ) {
                val ring = if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier
                Logo(option, 52.dp, ring.padding(6.dp))
                Text(
                    stringResource(option.label), style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else null,
                )
            }
        }
    }
    Hint(stringResource(R.string.look_hint))
}
