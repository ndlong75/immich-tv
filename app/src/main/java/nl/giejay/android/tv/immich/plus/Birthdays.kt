package nl.giejay.android.tv.immich.plus

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.giejay.android.tv.immich.api.model.Person
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.util.Date

/** "age 45", "8 mo", "newborn" for a person in a photo taken at [taken]; null if unknown. */
fun ageLabel(birthDate: String?, taken: Date?): String? {
    val birth = parseDate(birthDate) ?: return null
    val day = taken?.toInstant()?.atZone(ZoneId.systemDefault())?.toLocalDate() ?: LocalDate.now()
    if (day.isBefore(birth)) return null
    val p = Period.between(birth, day)
    return when {
        p.years >= 2 -> "age ${p.years}"
        p.toTotalMonths() >= 1 -> "${p.toTotalMonths()} mo"
        else -> "newborn"
    }
}

/** Age today, for name labels. */
fun currentAge(birthDate: String?): Int? = parseDate(birthDate)?.let { Period.between(it, LocalDate.now()).years }

private fun parseDate(s: String?): LocalDate? = s?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }

/** D-pad friendly date picker that saves the person's birthday on the Immich server. */
fun Fragment.editBirthday(person: Person, onSaved: (String?) -> Unit) {
    val ctx = requireContext()
    val start = parseDate(person.birthDate) ?: LocalDate.now().minusYears(30)
    val save: (String?) -> Unit = { value ->
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { PlusApi.get().setBirthDate(person.id.toString(), value) }
            if (!isAdded) return@launch
            result.fold(
                { Toast.makeText(ctx, "Could not save: $it", Toast.LENGTH_LONG).show() },
                {
                    Toast.makeText(ctx, if (value == null) "Birthday removed" else "Birthday saved", Toast.LENGTH_SHORT).show()
                    onSaved(value)
                }
            )
        }
    }
    @Suppress("DEPRECATION")
    val dialog = DatePickerDialog(
        ctx, AlertDialog.THEME_HOLO_DARK,
        { _, y, m, d -> save(LocalDate.of(y, m + 1, d).toString()) },
        start.year, start.monthValue - 1, start.dayOfMonth
    )
    dialog.setTitle("Birthday of ${person.name?.takeIf { it.isNotBlank() } ?: "this person"}")
    dialog.datePicker.maxDate = System.currentTimeMillis()
    if (person.birthDate != null) {
        dialog.setButton(DatePickerDialog.BUTTON_NEUTRAL, "Remove") { _, _ -> save(null) }
    }
    dialog.show()
}

/** Small pill at the bottom of a page telling which remote button does what. */
fun Fragment.showHint(text: String, hideAfterMs: Long = 0) {
    val root = view as? android.widget.FrameLayout ?: return
    val ctx = root.context
    root.findViewWithTag<android.view.View>("plus_hint")?.let { root.removeView(it) }
    root.addView(android.widget.TextView(ctx).apply {
        tag = "plus_hint"
        this.text = text
        textSize = 15f
        setTextColor(android.graphics.Color.parseColor("#E8EAED"))
        setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), ctx.dp(8))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(android.graphics.Color.parseColor("#CC2A2A2E"))
            cornerRadius = ctx.dp(20).toFloat()
        }
    }, android.widget.FrameLayout.LayoutParams(
        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
        android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
    ).apply { bottomMargin = ctx.dp(20) })
    if (hideAfterMs > 0) root.findViewWithTag<android.view.View>("plus_hint")?.let { hint ->
        hint.postDelayed({ hint.animate().alpha(0f).setDuration(400).withEndAction { (hint.parent as? android.view.ViewGroup)?.removeView(hint) } }, hideAfterMs)
    }
}
