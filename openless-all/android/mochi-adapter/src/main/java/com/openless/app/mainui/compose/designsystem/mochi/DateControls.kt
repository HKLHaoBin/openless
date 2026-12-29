package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.time.LocalDate
import ui.feice.mochi.picker.MochiDate
import ui.feice.mochi.picker.MochiDatePicker
import ui.feice.mochi.picker.toLocalDate

/** Product-facing seam for the pinned fork's real wheel date picker. */
@Composable
fun OpenLessDatePicker(
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    min: LocalDate = LocalDate.of(1900, 1, 1),
    max: LocalDate = LocalDate.of(2100, 12, 31),
) {
    MochiDatePicker(
        date = MochiDate.fromLocalDate(date),
        onDateChange = { onDateChange(it.toLocalDate()) },
        modifier = modifier,
        min = MochiDate.fromLocalDate(min),
        max = MochiDate.fromLocalDate(max),
    )
}
