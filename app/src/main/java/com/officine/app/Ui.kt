package com.officine.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.Normalizer
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

object C {
    val bg = Color.parseColor("#F7F7F6")
    val card = Color.WHITE
    val raised = Color.parseColor("#ECEDEB")
    val line = Color.parseColor("#E6E6E4")
    val lineStrong = Color.parseColor("#D3D4D1")
    val text = Color.parseColor("#171717")
    val text2 = Color.parseColor("#525252")
    val text3 = Color.parseColor("#6B6B6B")
    val accent = Color.parseColor("#16754A")
    val warn = Color.parseColor("#8F5300")
    val bad = Color.parseColor("#B42318")
}

val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

// ---------- Textes et dates ----------

private const val NBSP = ' '

fun number(n: Long): String = n.toString().reversed().chunked(3).joinToString(NBSP.toString()).reversed()
fun money(n: Long): String = number(n) + NBSP + "FCFA"
fun plural(n: Int, word: String) = "$n $word" + if (n > 1) "s" else ""

fun fold(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.FRENCH)

private val dayFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
private val dateFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH)
private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)
val hourFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun longDate(d: LocalDate): String = d.format(dateFormat)
fun monthName(m: YearMonth): String = m.format(monthFormat).replaceFirstChar { it.uppercase() }
fun dayName(d: LocalDate): String = when (d) {
    LocalDate.now() -> "Aujourd'hui"
    LocalDate.now().minusDays(1) -> "Hier"
    else -> d.format(dayFormat).replaceFirstChar { it.uppercase() }
}

/** Nombre de mois d'avance pour signaler une péremption. */
const val ALERT_MONTHS = 3L

fun expText(exp: String): String = YearMonth.parse(exp).let { "EXP %02d/%d".format(it.monthValue, it.year) }

fun expColor(exp: String): Int {
    val m = YearMonth.parse(exp)
    val now = YearMonth.now()
    return when {
        m < now -> C.bad
        m <= now.plusMonths(ALERT_MONTHS) -> C.warn
        else -> C.text2
    }
}

fun expDelay(exp: String): String {
    val n = ChronoUnit.MONTHS.between(YearMonth.now(), YearMonth.parse(exp)).toInt()
    return when {
        n < 0 -> "Périmé"
        n == 0 -> "Fin de ce mois"
        n == 1 -> "Le mois prochain"
        else -> "Dans $n mois"
    }
}

/** « 0327 », « 03/27 » ou « 03/2027 » donnent mars 2027. Null si incomplet ou impossible. */
fun parseExp(text: String): YearMonth? {
    val d = text.filter { it.isDigit() }
    val month = d.take(2).toIntOrNull() ?: return null
    if (month !in 1..12) return null
    val year = when (d.length) {
        4 -> 2000 + d.drop(2).toInt()
        6 -> d.drop(2).toInt()
        else -> return null
    }
    return if (year in 2000..2099) YearMonth.of(year, month) else null
}

// ---------- Briques d'interface ----------

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun lp(w: Int = MATCH_PARENT, h: Int = WRAP_CONTENT, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

fun LinearLayout.LayoutParams.margins(l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) =
    apply { setMargins(l, t, r, b) }

fun Context.column(build: LinearLayout.() -> Unit = {}) =
    LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; build() }

fun Context.rowBox(build: LinearLayout.() -> Unit = {}) =
    LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false; build() }

fun Context.text(s: CharSequence = "", size: Float = 15f, color: Int = C.text, bold: Boolean = false) =
    TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = medium
    }

fun Context.shape(fill: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
    if (stroke != null) setStroke(dp(1), stroke)
}

fun Context.pressable(base: Drawable?, radius: Int = 10, onDark: Boolean = false): Drawable = RippleDrawable(
    ColorStateList.valueOf(if (onDark) 0x33FFFFFF else 0x14000000), base, shape(Color.WHITE, radius)
)

fun Context.icon(res: Int, color: Int = C.text2, size: Int = 22) = ImageView(this).apply {
    setImageDrawable(getDrawable(res)!!.mutate().apply { setTint(color) })
    layoutParams = lp(dp(size), dp(size))
}

fun Context.iconButton(res: Int, label: String, color: Int = C.text2, onClick: () -> Unit) = ImageView(this).apply {
    setImageDrawable(getDrawable(res)!!.mutate().apply { setTint(color) })
    val p = dp(11)
    setPadding(p, p, p, p)
    background = pressable(null, 10)
    contentDescription = label
    layoutParams = lp(dp(44), dp(44))
    setOnClickListener { onClick() }
}

enum class Look { PRIMARY, PLAIN, DANGER }

fun Context.button(label: String, look: Look = Look.PLAIN, onClick: () -> Unit) = text(label, 15f, bold = true).apply {
    gravity = Gravity.CENTER
    minHeight = dp(48)
    setPadding(dp(16), 0, dp(16), 0)
    maxLines = 1
    isClickable = true
    setTextColor(when (look) { Look.PRIMARY -> Color.WHITE; Look.PLAIN -> C.text; Look.DANGER -> C.bad })
    background = when (look) {
        Look.PRIMARY -> pressable(shape(C.accent, 10), onDark = true)
        else -> pressable(shape(C.card, 10, C.lineStrong))
    }
    setOnClickListener { onClick() }
}

fun Context.hairline() = View(this).apply { setBackgroundColor(C.line); layoutParams = lp(MATCH_PARENT, dp(1)) }

fun EditText.onChange(block: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun afterTextChanged(s: Editable) = block(s.toString())
})

fun Activity.hideKeyboard() {
    val v = currentFocus ?: return
    getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
    v.clearFocus()
}

class SearchBox(ctx: Context, hint: String, onTyped: (String) -> Unit = {}, onQuery: (String) -> Unit) : FrameLayout(ctx) {
    private val input = EditText(ctx).apply {
        this.hint = hint
        setHintTextColor(C.text3)
        setTextColor(C.text)
        textSize = 16f
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        background = ctx.shape(C.card, 10, C.lineStrong)
        setPadding(ctx.dp(44), 0, ctx.dp(44), 0)
    }

    init {
        addView(input, LayoutParams(MATCH_PARENT, ctx.dp(48)))
        addView(ctx.icon(R.drawable.ic_search, C.text3, 20), LayoutParams(ctx.dp(20), ctx.dp(20), Gravity.CENTER_VERTICAL)
            .apply { leftMargin = ctx.dp(14) })
        val clear = ctx.iconButton(R.drawable.ic_x, "Effacer la recherche") { input.setText("") }
        clear.visibility = View.GONE
        addView(clear, LayoutParams(ctx.dp(44), ctx.dp(44), Gravity.END or Gravity.CENTER_VERTICAL))
        input.onChange {
            clear.visibility = if (it.isEmpty()) View.GONE else View.VISIBLE
            onTyped(it)
            onQuery(fold(it.trim()))
        }
    }

    fun clear() { if (input.text.isNotEmpty()) input.setText("") }
}

/** Deux choix côte à côte. */
class Segments(ctx: Context, private val onPick: (Int) -> Unit) : LinearLayout(ctx) {
    private val items = List(2) { i ->
        ctx.text(size = 14f, bold = true).apply {
            gravity = Gravity.CENTER
            setOnClickListener { select(i); onPick(i) }
        }
    }
    var selected = 0
        private set

    init {
        background = ctx.shape(C.raised, 10)
        val p = ctx.dp(4)
        setPadding(p, p, p, p)
        items.forEach { addView(it, lp(0, ctx.dp(40), 1f)) }
        select(0)
    }

    fun labels(a: String, b: String) { items[0].text = a; items[1].text = b }

    fun select(i: Int) {
        selected = i
        items.forEachIndexed { n, t ->
            t.isSelected = n == i
            t.background = if (n == i) context.shape(C.card, 6) else null
            t.setTextColor(if (n == i) C.text else C.text2)
        }
    }
}

/** Ligne commune à toutes les listes : nom, détail, marquage EXP, valeur à droite. */
class RowView(ctx: Context) : LinearLayout(ctx) {
    private val name = ctx.text(size = 16f, bold = true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    private val sub = ctx.text(size = 14f, color = C.text2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val exp = ctx.text(size = 12f).apply { typeface = Typeface.MONOSPACE; setPadding(ctx.dp(6), ctx.dp(1), ctx.dp(6), ctx.dp(1)) }
    private val end = ctx.text(size = 16f, bold = true).apply { gravity = Gravity.END }
    private val endSub = ctx.text(size = 13f, color = C.text3).apply { gravity = Gravity.END }
    private val endBox = ctx.column { gravity = Gravity.END; addView(end, lp(WRAP_CONTENT)); addView(endSub, lp(WRAP_CONTENT)) }
    private val stepper by lazy { Stepper(context).also { addView(it, lp(WRAP_CONTENT)) } }
    private var stepperUsed = false

    init {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ctx.dp(68)
        setPadding(ctx.dp(16), ctx.dp(10), ctx.dp(16), ctx.dp(10))
        addView(ctx.column {
            addView(name)
            addView(ctx.rowBox {
                addView(sub, lp(WRAP_CONTENT).margins(r = ctx.dp(8)))
                addView(exp, lp(WRAP_CONTENT))
            }, lp().margins(t = ctx.dp(2)))
        }, lp(0, WRAP_CONTENT, 1f).margins(r = ctx.dp(12)))
        addView(endBox, lp(WRAP_CONTENT))
    }

    fun set(
        name: String, sub: String = "", exp: String? = null,
        end: String = "", endSub: String = "", endColor: Int = C.text, dim: Boolean = false, subColor: Int = C.text2,
    ) {
        this.name.text = name
        this.name.setTextColor(if (dim) C.text3 else C.text)
        this.sub.text = sub
        this.sub.setTextColor(subColor)
        this.sub.visibility = if (sub.isEmpty()) GONE else VISIBLE
        this.exp.visibility = if (exp == null) GONE else VISIBLE
        if (exp != null) {
            val color = expColor(exp)
            this.exp.text = expText(exp)
            this.exp.setTextColor(color)
            this.exp.background = context.shape(Color.TRANSPARENT, 4, if (color == C.text2) C.lineStrong else color)
        }
        this.end.text = end
        this.end.setTextColor(if (dim) C.text3 else endColor)
        this.endSub.text = endSub
        this.endSub.visibility = if (endSub.isEmpty()) GONE else VISIBLE
        endBox.visibility = VISIBLE
        if (stepperUsed) stepper.visibility = GONE
        remeasure(this)
    }

    /**
     * Une ligne recyclée pendant que la liste se met en page peut garder l'ancienne
     * largeur et couper le nouveau prix. On force donc le recalcul de toute la ligne.
     */
    private fun remeasure(v: View) {
        v.forceLayout()
        if (v is ViewGroup) for (i in 0 until v.childCount) remeasure(v.getChildAt(i))
    }

    fun showStepper(qty: Int, max: Int, onChange: (Int) -> Unit, onType: () -> Unit) {
        stepperUsed = true
        endBox.visibility = GONE
        stepper.visibility = VISIBLE
        stepper.bind(qty, max, onChange, onType)
        remeasure(this)
    }
}

class Stepper(ctx: Context) : LinearLayout(ctx) {
    private val less = side(R.drawable.ic_minus, "Un de moins")
    private val more = side(R.drawable.ic_plus, "Un de plus")
    private val value = ctx.text(size = 17f, bold = true).apply {
        gravity = Gravity.CENTER
        minWidth = ctx.dp(40)
        minHeight = ctx.dp(44)
        isFocusable = false
    }

    init {
        gravity = Gravity.CENTER_VERTICAL
        addView(less); addView(value, lp(WRAP_CONTENT)); addView(more)
    }

    private fun side(res: Int, label: String) = context.iconButton(res, label, C.text) {}.apply {
        isFocusable = false
        background = context.pressable(context.shape(C.card, 10, C.lineStrong))
    }

    fun bind(qty: Int, max: Int, onChange: (Int) -> Unit, onType: () -> Unit) {
        value.text = qty.toString()
        value.setOnClickListener { onType() }
        value.isFocusable = false
        less.setOnClickListener { onChange(qty - 1) }
        more.setOnClickListener { onChange(qty + 1) }
        more.isEnabled = qty < max
        more.alpha = if (qty < max) 1f else 0.35f
    }
}

class RowAdapter<T>(private val bind: (RowView, T) -> Unit) : BaseAdapter() {
    var items: List<T> = emptyList()
        set(value) { field = value; notifyDataSetChanged() }

    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun getItemId(position: Int) = position.toLong()
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = convertView as? RowView ?: RowView(parent.context)
        bind(row, items[position])
        return row
    }
}

// ---------- Formulaires ----------

class Field(ctx: Context, label: String, private val help: String = "", type: Int, max: Int) : LinearLayout(ctx) {
    val input = EditText(ctx).apply {
        textSize = 16f
        setTextColor(C.text)
        setHintTextColor(C.text3)
        inputType = type
        isSingleLine = true
        filters = arrayOf(InputFilter.LengthFilter(max))
        background = ctx.shape(C.card, 10, C.lineStrong)
        setPadding(ctx.dp(12), 0, ctx.dp(12), 0)
        contentDescription = label
        // Un nombre déjà rempli est remplacé dès qu'on tape, sans avoir à l'effacer.
        // setSelectAllOnFocus sélectionne parfois trop tard et fait perdre le premier chiffre tapé.
        if (type == InputType.TYPE_CLASS_NUMBER) setOnFocusChangeListener { _, focused ->
            val before = text.toString()
            if (focused && before.isNotEmpty()) post { if (text.toString() == before) selectAll() }
        }
    }
    private val note = ctx.text(size = 13f, color = C.text3)

    init {
        orientation = VERTICAL
        layoutParams = lp().margins(b = ctx.dp(16))
        addView(ctx.text(label, 14f, C.text2, bold = true).apply {
            setOnClickListener {
                input.requestFocus()
                ctx.getSystemService(InputMethodManager::class.java).showSoftInput(input, 0)
            }
            isFocusable = false
        }, lp().margins(b = ctx.dp(4)))
        addView(input, lp(MATCH_PARENT, ctx.dp(48)))
        addView(note, lp().margins(t = ctx.dp(4)))
        note(help)
        input.onChange { input.background = ctx.shape(C.card, 10, C.lineStrong); note(help) }
    }

    var value: String
        get() = input.text.toString().trim()
        set(v) { input.setText(v); input.setSelection(input.text.length) }

    fun note(s: String, color: Int = C.text3) {
        note.text = s
        note.setTextColor(color)
        note.visibility = if (s.isEmpty()) GONE else VISIBLE
    }

    fun error(s: String): Nothing? {
        input.background = context.shape(C.card, 10, C.bad)
        note(s, C.bad)
        input.requestFocus()
        return null
    }
}

fun Context.textField(label: String, help: String = "") = Field(
    this, label, help, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 60
)

fun Context.numberField(label: String, help: String = "", max: Int = 5) =
    Field(this, label, help, InputType.TYPE_CLASS_NUMBER, max)

/** Champ de péremption : on tape 0327, la barre s'ajoute et le mois s'affiche en toutes lettres. */
fun Context.expField(): Field {
    val help = "Vide si pas de date"
    val f = Field(this, "Péremption", help, InputType.TYPE_CLASS_NUMBER, 7)
    // Pavé numérique, mais le champ accepte aussi la barre qu'on ajoute.
    f.input.keyListener = DigitsKeyListener.getInstance("0123456789/")
    f.input.setRawInputType(InputType.TYPE_CLASS_NUMBER)
    f.input.hint = "MM/AA"
    f.input.typeface = Typeface.MONOSPACE
    var before = ""
    f.input.onChange { s ->
        val digits = s.filter { it.isDigit() }.take(6)
        val erasing = s.length < before.length
        val wanted = if (digits.length > 2 || (digits.length == 2 && !erasing)) digits.take(2) + "/" + digits.drop(2) else digits
        before = wanted
        if (wanted != s) {
            // Modifié sur place : setText() relancerait le clavier et ferait perdre le chiffre suivant.
            f.input.text.replace(0, f.input.text.length, wanted)
            f.input.setSelection(f.input.text.length)
        } else {
            val m = parseExp(s)
            if (m != null) {
                if (m < YearMonth.now()) f.note("${monthName(m)}, déjà périmé", C.bad) else f.note(monthName(m), C.text2)
            }
        }
    }
    return f
}

/** Lit le champ : Pair(ok, valeur). Affiche l'erreur dans le champ si besoin. */
fun Field.readExp(): Pair<Boolean, String?> {
    if (value.isEmpty()) return true to null
    val m = parseExp(value) ?: run { error("Écrire le mois et l'année, par exemple 03/27"); return false to null }
    return true to m.toString()
}

fun Field.readInt(emptyMessage: String): Int? = value.toIntOrNull() ?: error(emptyMessage)

/** Quantités et dates : autant de lignes que de dates différentes sur les boîtes. */
class LotsEditor(ctx: Context, private val qtyLabel: String) : LinearLayout(ctx) {
    private val rows = ArrayList<Pair<Field, Field>>()
    private val rowBox = ctx.column()
    private val more = ctx.text("Ajouter une autre date", 15f, C.accent, bold = true).apply {
        gravity = Gravity.CENTER_VERTICAL
        minHeight = ctx.dp(44)
        background = ctx.pressable(null, 10)
        setOnClickListener { addRow().input.requestFocus() }
    }
    val first get() = rows[0].first

    init {
        orientation = VERTICAL
        layoutParams = lp().margins(b = ctx.dp(12))
        addView(rowBox)
        addView(more, lp(WRAP_CONTENT))
        addRow()
    }

    private fun addRow(): Field {
        val qty = context.numberField(qtyLabel)
        val exp = context.expField()
        rows += qty to exp
        rowBox.addView(LinearLayout(context).apply {
            addView(qty, lp(0, WRAP_CONTENT, 1f).margins(r = context.dp(6), b = context.dp(8)))
            addView(exp, lp(0, WRAP_CONTENT, 1f).margins(l = context.dp(6), b = context.dp(8)))
        })
        return qty
    }

    /** Les lots saisis, ou null si une ligne est à corriger (l'erreur est alors affichée). */
    fun read(): List<Pair<Int, String?>>? {
        val out = ArrayList<Pair<Int, String?>>()
        for ((qty, exp) in rows) {
            if (qty.value.isEmpty() && exp.value.isEmpty()) continue
            val n = qty.value.toIntOrNull() ?: 0
            if (n == 0) return qty.error("Écrire la quantité")
            val (ok, date) = exp.readExp()
            if (!ok) return null
            out += n to date
        }
        return out
    }

    fun reset() {
        rows.clear()
        rowBox.removeAllViews()
        addRow()
    }
}

/** Page plein écran, avec un retour en haut à gauche. */
class Page(act: Activity, title: String) : Dialog(act, R.style.Page) {
    val body = act.column()
    var search: SearchBox? = null

    init {
        setContentView(act.column {
            setBackgroundColor(C.bg)
            addView(act.rowBox {
                setPadding(act.dp(4), act.dp(8), act.dp(16), 0)
                minimumHeight = act.dp(56)
                addView(act.iconButton(R.drawable.ic_left, "Retour", C.text) { dismiss() })
                addView(act.text(title, 22f, bold = true), lp(0, WRAP_CONTENT, 1f).margins(l = act.dp(4)))
            })
            addView(body, lp(MATCH_PARENT, 0, 1f))
        })
        window!!.setLayout(MATCH_PARENT, MATCH_PARENT)
    }
}

/** Panneau qui monte du bas de l'écran. */
class Sheet(private val act: Activity, title: String) : Dialog(act, R.style.Sheet) {
    val body = act.column { setPadding(act.dp(16), 0, act.dp(16), act.dp(16)) }

    init {
        val panel = act.column {
            isClickable = true
            background = GradientDrawable().apply {
                setColor(C.bg)
                val r = act.dp(16).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            addView(act.rowBox {
                setPadding(act.dp(16), act.dp(8), act.dp(4), act.dp(8))
                addView(act.text(title, 19f, bold = true).apply { maxLines = 2 }, lp(0, WRAP_CONTENT, 1f))
                addView(act.iconButton(R.drawable.ic_x, "Fermer") { dismiss() })
            })
            addView(ScrollView(act).apply { addView(body) }, lp())
        }
        val root = FrameLayout(act).apply {
            setOnClickListener { dismiss() }
            addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { topMargin = act.dp(40) })
        }
        setContentView(root)
        window!!.setLayout(MATCH_PARENT, MATCH_PARENT)
    }

    fun add(v: View, top: Int = 0): Sheet {
        val p = (v.layoutParams as? LinearLayout.LayoutParams) ?: lp()
        if (top > 0) p.topMargin = act.dp(top)
        body.addView(v, p)
        return this
    }

    fun open(focus: Field? = null) {
        if (focus != null) {
            window!!.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
            )
            focus.input.requestFocus()
        }
        show()
    }
}
