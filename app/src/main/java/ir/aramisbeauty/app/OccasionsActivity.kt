package ir.aramisbeauty.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * v1.6.24: "یادآور مناسبت‌ها" — the user registers birthdays and
 * anniversaries as Jalali month+day; the list is sorted by how soon
 * each occasion is, and [OccasionAlarmReceiver] reminds them on the
 * day itself and (optionally) 3 days before.
 * v1.6.25: tapping a card opened the edit sheet. v1.6.27 (Mahdi's
 * order): tapping the card body opens the gift finder instead (so a
 * gift can be picked as the occasion approaches), with the matching
 * occasion chip pre-selected; the edit sheet moved to a pencil
 * button on the card (vector symbol, never an emoji); the × on a
 * card still deletes it.
 */
class OccasionsActivity : AppCompatActivity() {

    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var content: LinearLayout

    private var occasions: List<OccasionAlarmReceiver.Occasion> =
        emptyList()

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_occasions)
        supportActionBar?.hide()
        // Light Telegram-style glass screen, like the lens guide.
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        content = findViewById(R.id.occasions_content)
        findViewById<View>(R.id.occasions_close).setOnClickListener { finish() }

        render()
    }

    private fun render() {
        occasions = OccasionAlarmReceiver.loadOccasions(this)
            .sortedBy { OccasionAlarmReceiver.daysUntil(it.day, it.month) }
        content.removeAllViews()

        if (occasions.isEmpty()) {
            val empty = TextView(this).apply {
                text = "هنوز مناسبتی ثبت نکردی — با دکمه‌ی زیر اولین مناسبت رو اضافه کن"
                setTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.gray_text))
                textSize = 14f
                typeface = quizFont
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(32)
                    bottomMargin = dp(16)
                }
            }
            content.addView(empty)
        } else {
            occasions.forEach { occasion ->
                content.addView(occasionCard(occasion))
            }
        }

        val addButton = AppCompatButton(this).apply {
            text = "+ افزودن مناسبت"
            background = ContextCompat.getDrawable(
                this@OccasionsActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            ).apply { topMargin = dp(4) }
            setOnClickListener { showAddSheet() }
        }
        content.addView(addButton)
    }

    /** One occasion row: type emoji in a gold circle, name + Jalali
     * date, a pink countdown chip, a pencil edit button (vector
     * symbol, never an emoji) and a delete button. Tapping the card
     * body opens the gift finder with the matching occasion chip
     * pre-selected; tapping the pencil opens the edit sheet. */
    private fun occasionCard(
        occasion: OccasionAlarmReceiver.Occasion
    ): LinearLayout {
        val days = OccasionAlarmReceiver.daysUntil(occasion.day, occasion.month)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(
                this@OccasionsActivity, R.drawable.lens_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                // Card body → gift finder, so a gift can be picked
                // as the occasion approaches. The occasion type
                // travels along so the matching chip is pre-selected.
                val intent = Intent(
                    this@OccasionsActivity, GiftGuideActivity::class.java
                ).apply {
                    putExtra(GiftGuideActivity.EXTRA_OCCASION_TYPE, occasion.type)
                }
                startActivity(intent)
            }
        }

        val emoji = when (occasion.type) {
            OccasionAlarmReceiver.TYPE_BIRTHDAY -> "🎂"
            OccasionAlarmReceiver.TYPE_ANNIVERSARY -> "❤️"
            else -> "🎁"
        }
        val circle = TextView(this).apply {
            text = emoji
            textSize = 22f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F7E8C3"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }
        card.addView(circle)

        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(12) }
        }
        val name = TextView(this).apply {
            text = occasion.name
            setTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.burgundy_dark))
            textSize = 16f
            typeface = quizFontBold
        }
        val date = TextView(this).apply {
            text = "${faDigits(occasion.day)} ${OccasionAlarmReceiver.MONTHS[occasion.month - 1]}"
            setTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.gray_text))
            textSize = 13f
            typeface = quizFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        middle.addView(name)
        middle.addView(date)
        card.addView(middle)

        val chip = TextView(this).apply {
            text = when (days) {
                0 -> "امروزه! 🎉"
                1 -> "فردا"
                else -> "${faDigits(days)} روز مانده"
            }
            background = ContextCompat.getDrawable(
                this@OccasionsActivity, R.drawable.lens_cta_button
            )
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = quizFontBold
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
        }
        card.addView(chip)

        // Pencil edit button (v1.6.27): a vector symbol, never an
        // emoji. Clickable children consume the tap, so this does
        // not trigger the card body's gift-finder click.
        val edit = ImageView(this).apply {
            setImageResource(R.drawable.ic_edit)
            setColorFilter(
                ContextCompat.getColor(this@OccasionsActivity, R.color.gray_text)
            )
            contentDescription = "ویرایش"
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                marginStart = dp(10)
            }
            setPadding(dp(2), dp(2), dp(2), dp(2))
            isClickable = true
            isFocusable = true
            setOnClickListener { showAddSheet(occasion) }
        }
        card.addView(edit)

        val delete = TextView(this).apply {
            text = "✕"
            setTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.gray_text))
            textSize = 18f
            typeface = quizFont
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(4), dp(4))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val updated = OccasionAlarmReceiver.loadOccasions(this@OccasionsActivity)
                    .filter { it.id != occasion.id }
                OccasionAlarmReceiver.saveOccasions(this@OccasionsActivity, updated)
                OccasionAlarmReceiver.schedule(this@OccasionsActivity)
                render()
            }
        }
        card.addView(delete)
        return card
    }

    /** Bottom sheet for adding one occasion (or editing an existing
     * one, when [editing] is given): name, Jalali day+month
     * spinners, type chips, a "remind 3 days before" switch, save.
     *
     * v1.6.25: the sheet background is forced to light cream
     * (#FDF6F0, same as the list screen) — the app theme is
     * DayNight, so on a phone in dark mode the dialog's default
     * surface is near-black while every label is dark burgundy,
     * i.e. unreadable. Both the sheet layout and the dialog's
     * container get the light background explicitly; nothing here
     * relies on the system theme. */
    private fun showAddSheet(editing: OccasionAlarmReceiver.Occasion? = null) {
        val dialog = BottomSheetDialog(this)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FDF6F0"))
            setPadding(dp(20), dp(20), dp(20), dp(24))
        }

        val title = TextView(this).apply {
            text = if (editing == null) "افزودن مناسبت" else "ویرایش مناسبت"
            setTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.burgundy_dark))
            textSize = 18f
            typeface = quizFontBold
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }
        sheet.addView(title)

        val nameLabel = TextView(this).apply {
            text = "نام"
            setTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        sheet.addView(nameLabel)
        val nameInput = EditText(this).apply {
            hint = "مثلاً سارا"
            setTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.burgundy_dark))
            setHintTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.gray_text))
            textSize = 15f
            typeface = quizFont
            background = ContextCompat.getDrawable(
                this@OccasionsActivity, R.drawable.quiz_option_default
            )
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setSingleLine()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        if (editing != null) nameInput.setText(editing.name)
        sheet.addView(nameInput)
        val errorHint = TextView(this).apply {
            text = "اول اسم رو بنویس"
            setTextColor(Color.parseColor("#C62828"))
            textSize = 12f
            typeface = quizFont
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        sheet.addView(errorHint)

        val dateLabel = TextView(this).apply {
            text = "تاریخ"
            setTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
                bottomMargin = dp(6)
            }
        }
        sheet.addView(dateLabel)

        val dateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val monthSpinner = Spinner(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        }
        val daySpinner = Spinner(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(8) }
        }
        val monthAdapter = ArrayAdapter(
            this, R.layout.spinner_item_light,
            OccasionAlarmReceiver.MONTHS.toList()
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        monthSpinner.adapter = monthAdapter
        // Default the date to today (Jalali), or to the occasion
        // being edited.
        val todayCal = android.icu.util.Calendar.getInstance(
            android.icu.util.ULocale("fa_IR@calendar=persian")
        )
        val initialMonth = editing?.month
            ?: (todayCal.get(android.icu.util.Calendar.MONTH) + 1)
        val initialDay = editing?.day
            ?: todayCal.get(android.icu.util.Calendar.DAY_OF_MONTH)

        fun maxDayFor(month: Int): Int = when (month) {
            in 1..6 -> 31
            in 7..11 -> 30
            else -> 29
        }

        fun refreshDaySpinner(selectedDay: Int) {
            val month = monthSpinner.selectedItemPosition + 1
            val maxDay = maxDayFor(month)
            val days = (1..maxDay).map { faDigits(it) }
            daySpinner.adapter = ArrayAdapter(
                this, R.layout.spinner_item_light, days
            ).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            daySpinner.setSelection((selectedDay.coerceIn(1, maxDay)) - 1)
        }

        monthSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?, view: View?, position: Int, id: Long
            ) {
                val currentDay = if (daySpinner.adapter == null) initialDay
                else daySpinner.selectedItemPosition + 1
                refreshDaySpinner(currentDay)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        dateRow.addView(monthSpinner)
        dateRow.addView(daySpinner)
        sheet.addView(dateRow)
        monthSpinner.setSelection(initialMonth - 1)
        refreshDaySpinner(initialDay)

        val typeLabel = TextView(this).apply {
            text = "نوع مناسبت"
            setTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
                bottomMargin = dp(6)
            }
        }
        sheet.addView(typeLabel)

        val typeOptions = listOf(
            OccasionAlarmReceiver.TYPE_BIRTHDAY to "تولد",
            OccasionAlarmReceiver.TYPE_ANNIVERSARY to "سالگرد",
            OccasionAlarmReceiver.TYPE_OTHER to "دیگر"
        )
        var selectedType = editing?.type
            ?: OccasionAlarmReceiver.TYPE_BIRTHDAY
        val typeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val typeChips = typeOptions.mapIndexed { index, (type, label) ->
            AppCompatButton(this).apply {
                text = label
                textSize = 14f
                typeface = quizFontBold
                isAllCaps = false
                setPadding(0, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, dp(48), 1f
                ).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
            }
        }
        fun refreshTypeChips() {
            typeChips.forEachIndexed { i, chip ->
                val selected = typeOptions[i].first == selectedType
                chip.background = ContextCompat.getDrawable(
                    this,
                    if (selected) R.drawable.lens_chip_selected
                    else R.drawable.quiz_option_default
                )
                chip.setTextColor(
                    if (selected) Color.WHITE
                    else ContextCompat.getColor(this, R.color.burgundy_dark)
                )
            }
        }
        typeChips.forEachIndexed { index, chip ->
            chip.setOnClickListener {
                selectedType = typeOptions[index].first
                refreshTypeChips()
            }
            typeRow.addView(chip)
        }
        refreshTypeChips()
        sheet.addView(typeRow)

        val remindSwitch = SwitchCompat(this).apply {
            text = "یادآوری ۳ روز قبل"
            isChecked = editing?.remind3 ?: true
            setTextColor(ContextCompat.getColor(this@OccasionsActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = quizFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
                bottomMargin = dp(16)
            }
        }
        sheet.addView(remindSwitch)

        val saveButton = AppCompatButton(this).apply {
            text = "ذخیره"
            background = ContextCompat.getDrawable(
                this@OccasionsActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            )
            setOnClickListener {
                val name = nameInput.text.toString().trim()
                if (name.isEmpty()) {
                    errorHint.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                val occasion = OccasionAlarmReceiver.Occasion(
                    id = editing?.id ?: System.currentTimeMillis(),
                    name = name,
                    day = daySpinner.selectedItemPosition + 1,
                    month = monthSpinner.selectedItemPosition + 1,
                    type = selectedType,
                    remind3 = remindSwitch.isChecked
                )
                val saved = OccasionAlarmReceiver.loadOccasions(this@OccasionsActivity)
                val updated = if (editing == null) {
                    saved + occasion
                } else {
                    // Edit in place: same id, so the reminder state
                    // (deduped notification keys) is kept.
                    saved.map { if (it.id == editing.id) occasion else it }
                }
                OccasionAlarmReceiver.saveOccasions(this@OccasionsActivity, updated)
                OccasionAlarmReceiver.schedule(this@OccasionsActivity)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        this@OccasionsActivity, Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                dialog.dismiss()
                render()
                Toast.makeText(
                    this@OccasionsActivity,
                    if (editing == null) "مناسبت ذخیره شد 🎉" else "مناسبت ویرایش شد",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        sheet.addView(saveButton)

        // The dialog's own container (design_bottom_sheet) also gets
        // the light background explicitly — the sheet layout's
        // background alone does not cover the container's rounded
        // corners, and the container follows the DayNight theme.
        dialog.setOnShowListener {
            dialog.findViewById<View>(
                com.google.android.material.R.id.design_bottom_sheet
            )?.background = ContextCompat.getDrawable(
                this, R.drawable.bottom_sheet_light_bg
            )
        }
        dialog.setContentView(sheet)
        dialog.show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun faDigits(value: Int): String =
        value.toString().map { c ->
            if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c
        }.joinToString("")
}
