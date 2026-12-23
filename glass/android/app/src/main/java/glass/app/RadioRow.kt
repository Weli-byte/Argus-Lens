package glass.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Radyo düğmesi + yazı: satırın tamamı tıklanır (yalnızca küçük daire değil). */
@Composable
fun RadioRow(selected: Boolean, label: String, onSelect: () -> Unit) {
    Row(
        Modifier.selectable(selected = selected, onClick = onSelect, role = Role.RadioButton).padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label)
    }
}
