package io.github.fr_ost.hisab.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.fr_ost.hisab.ui.icons.Lucide
import io.github.fr_ost.hisab.ui.kit.GroupTitle
import io.github.fr_ost.hisab.ui.kit.HSheet
import io.github.fr_ost.hisab.ui.kit.TextInput
import io.github.fr_ost.hisab.ui.theme.Hisab
import io.github.fr_ost.hisab.ui.theme.PALETTE_KEYS

// How an account or a category looks: its colour and its icon.

/** One icon a person can choose: what a screen reader calls it, and the words that find it. */
private class Glyph(val key: String, val name: String, val words: String)

private class GlyphGroup(val title: String, val glyphs: List<Glyph>)

private val GLYPHS = listOf(
    GlyphGroup(
        "Home and family",
        listOf(
            Glyph("house", "House", "home rent flat housing property basha bari"),
            Glyph("users", "People", "family parents relatives household friends"),
            Glyph("user", "Person", "me personal myself self care"),
            Glyph("baby", "Baby", "child children kids diaper"),
            Glyph("paw-print", "Paw print", "pet pets cat dog animal"),
            Glyph("wrench", "Spanner", "repair maintenance service tools fix"),
        ),
    ),
    GlyphGroup(
        "Food and shopping",
        listOf(
            Glyph("utensils", "Knife and fork", "food eating meal lunch dinner restaurant khabar"),
            Glyph("coffee", "Cup", "tea coffee cafe snacks breakfast cha nasta"),
            Glyph("shopping-cart", "Trolley", "groceries grocery bazaar bazar market supermarket"),
            Glyph("shopping-bag", "Shopping bag", "shopping online order shop"),
            Glyph("shirt", "Shirt", "clothes clothing fashion tailor laundry dress"),
            Glyph("gift", "Gift", "present gifts eid wedding birthday"),
        ),
    ),
    GlyphGroup(
        "Getting around",
        listOf(
            Glyph("bus", "Bus", "transport metro train rickshaw cng fare commute"),
            Glyph("car", "Car", "taxi ride uber pathao parking"),
            Glyph("fuel", "Fuel pump", "petrol octane diesel gas"),
            Glyph("plane", "Plane", "travel trip flight holiday tour vacation"),
        ),
    ),
    GlyphGroup(
        "Bills",
        listOf(
            Glyph("receipt", "Receipt", "bill bills tax vat fee charge"),
            Glyph("lightbulb", "Light bulb", "electricity power utilities utility desco dpdc"),
            Glyph("wifi", "Wi-Fi", "internet broadband wifi data"),
            Glyph("phone", "Phone", "mobile recharge call telephone"),
            Glyph("repeat", "Repeat", "subscription subscriptions monthly membership"),
        ),
    ),
    GlyphGroup(
        "Health, learning and fun",
        listOf(
            Glyph("heart-pulse", "Heartbeat", "medical health doctor hospital"),
            Glyph("pill", "Pill", "medicine pharmacy drugs"),
            Glyph("dumbbell", "Dumbbell", "gym fitness sport exercise"),
            Glyph("graduation-cap", "Graduation cap", "education school tuition college university course"),
            Glyph("book-open", "Open book", "books reading study library"),
            Glyph("laptop", "Laptop", "technology computer gadget software electronics"),
            Glyph("clapperboard", "Clapperboard", "entertainment film films cinema movie tv"),
            Glyph("gamepad", "Game pad", "games gaming play"),
            Glyph("hand-heart", "Hand with a heart", "charity donation zakat sadaqah help"),
        ),
    ),
    GlyphGroup(
        "Work and money",
        listOf(
            Glyph("briefcase", "Briefcase", "salary work job office wage"),
            Glyph("store", "Shop", "business sales shop trade"),
            Glyph("pen-tool", "Pen", "freelance design writing art"),
            Glyph("trending-up", "Rising line", "investment profit shares dividend stocks"),
            Glyph("piggy-bank", "Piggy bank", "savings saving dps fdr deposit"),
            Glyph("coins", "Coins", "change interest money"),
            Glyph("banknote", "Banknote", "cash money notes"),
            Glyph("wallet", "Wallet", "purse money"),
        ),
    ),
    GlyphGroup(
        "Accounts",
        listOf(
            Glyph("landmark", "Bank building", "bank savings current"),
            Glyph("smartphone", "Smartphone", "mobile wallet bkash nagad rocket upay"),
            Glyph("credit-card", "Card", "credit debit visa mastercard"),
            Glyph("arrow-left-right", "Two arrows", "exchange transfer currency"),
            Glyph("vault", "Safe", "locker vault deposit"),
            Glyph("scale", "Scales", "balance"),
        ),
    ),
    GlyphGroup("Other", listOf(Glyph("circle-dashed", "Dashed circle", "other misc anything none"))),
)

private val ALL_GLYPHS = GLYPHS.flatMap { it.glyphs }

/** Icons that say "an account" and so aren't offered for categories (as on the website). */
private val ACCOUNT_ONLY = setOf("landmark", "smartphone", "credit-card", "arrow-left-right", "vault", "scale")

/** What the icons are chosen for. */
internal enum class IconUse(val usual: List<String>, val without: Set<String> = emptySet()) {
    ACCOUNT(listOf("wallet", "landmark", "smartphone", "credit-card", "banknote", "piggy-bank", "vault", "coins")),
    SPENDING(listOf("utensils", "shopping-cart", "bus", "house", "receipt", "heart-pulse", "gift", "coffee"), ACCOUNT_ONLY),
    INCOME(listOf("briefcase", "store", "pen-tool", "trending-up", "gift", "coins", "piggy-bank", "hand-heart"), ACCOUNT_ONLY),
}

/** Whether every word typed starts one of the icon's own words. */
private fun Glyph.answers(typed: List<String>): Boolean {
    val own = "$name $words".lowercase().split(' ')
    return typed.all { word -> own.any { it.startsWith(word) } }
}

private fun wordsOf(text: String): List<String> = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

/** The icons that suit a name ("Rickshaw" → a bus), then the usual ones. */
internal fun suggestedIcons(name: String, use: IconUse, count: Int): List<String> {
    val typed = wordsOf(name).filter { it.length > 2 }
    val fitting = ALL_GLYPHS.filter { glyph -> glyph.key !in use.without && typed.any { glyph.answers(listOf(it)) } }.map { it.key }
    return (fitting + use.usual).distinct().take(count)
}

/** A choice of the 15 colours, a tick on the one it is. */
@Composable
internal fun ColourInput(value: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = Hisab.colors
    Column(modifier.fillMaxWidth()) {
        Text("Colour", style = Hisab.type.label, color = c.text, modifier = Modifier.padding(bottom = 4.dp))
        Cells(PALETTE_KEYS, columns = 8, wide = PALETTE_KEYS.size, Modifier.selectableGroup()) { key ->
            val on = key == value
            val color = c.palette(key)
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .selectable(selected = on, role = Role.RadioButton) { onPick(key) }
                    .semantics { contentDescription = if (key == "gray") "Grey" else key.replaceFirstChar(Char::uppercase) }
                    .height(44.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(36.dp).then(if (on) Modifier.border(2.dp, color, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                        if (on) Icon(Lucide.Check, contentDescription = null, tint = if (c.isDark) Color(0xFF0E0E12) else Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

/**
 * The icon: one row of those that suit the name, and all of them behind the
 * last button. `own` is one that comes first whatever the name (an account
 * type's own).
 */
@Composable
internal fun IconInput(value: String, onPick: (String) -> Unit, use: IconUse, name: String, color: Color, modifier: Modifier = Modifier, own: String? = null) {
    val c = Hisab.colors
    var all by rememberSaveable { mutableStateOf(false) }
    val shown = remember(value, use, name, own) {
        val suggested = (listOfNotNull(own) + suggestedIcons(name, use, COLUMNS)).distinct().take(COLUMNS - 1)
        if (value in suggested) suggested else listOf(value) + suggested.dropLast(1)
    }
    Column(modifier.fillMaxWidth()) {
        Text("Icon", style = Hisab.type.label, color = c.text, modifier = Modifier.padding(bottom = 4.dp))
        Cells(shown + ALL, columns = COLUMNS, wide = COLUMNS, Modifier.selectableGroup()) { key ->
            if (key == ALL) {
                Box(
                    Modifier.fillMaxWidth().height(44.dp).clip(Hisab.small).background(c.surfaceMuted).clickable(role = Role.Button) { all = true }.semantics { contentDescription = "All icons" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Lucide.Ellipsis, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(19.dp)) }
            } else {
                IconCell(key, key == value, color) { onPick(key) }
            }
        }
    }
    if (all) IconSheet(value, use, color, { onPick(it) }, { all = false })
}

private const val COLUMNS = 8
private const val ALL = "all"

/** Every icon in its group; a search finds them by what they are used for. */
@Composable
private fun IconSheet(value: String, use: IconUse, color: Color, onPick: (String) -> Unit, onClose: () -> Unit) {
    val c = Hisab.colors
    var query by rememberSaveable { mutableStateOf("") }
    val groups = remember(query, use) {
        val typed = wordsOf(query)
        GLYPHS.mapNotNull { group ->
            val glyphs = group.glyphs.filter { it.key !in use.without && it.answers(typed) }
            if (glyphs.isEmpty()) null else group.title to glyphs.map { it.key }
        }.let { found -> if (use == IconUse.ACCOUNT) found.sortedByDescending { it.first == "Accounts" } else found }
    }
    HSheet("Icon", onClose, scrolls = false) { close ->
        TextInput(query, { query = it }, Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 10.dp), placeholder = "Search: food, rent, school…", icon = Lucide.Search)
        LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            groups.forEach { (title, keys) ->
                item(key = title) {
                    Column {
                        GroupTitle(title)
                        Spacer(Modifier.height(4.dp))
                        Cells(keys, columns = 6, wide = 12, Modifier.selectableGroup()) { key ->
                            IconCell(key, key == value, color) {
                                onPick(key)
                                close()
                            }
                        }
                    }
                }
            }
            if (groups.isEmpty()) item { Text("Nothing matches “${query.trim()}”.", style = Hisab.type.body, color = c.textTertiary, modifier = Modifier.padding(vertical = 12.dp)) }
            item { Spacer(Modifier.height(10.dp)) }
        }
    }
}

@Composable
private fun IconCell(key: String, on: Boolean, color: Color, onPick: () -> Unit) {
    val c = Hisab.colors
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(Hisab.small)
            .then(if (on) Modifier.background(color.copy(alpha = if (c.isDark) 0.18f else 0.1f)).border(1.5.dp, color, Hisab.small) else Modifier)
            .selectable(selected = on, role = Role.RadioButton, onClick = onPick)
            .semantics { contentDescription = ALL_GLYPHS.firstOrNull { it.key == key }?.name ?: key },
        contentAlignment = Alignment.Center,
    ) { Icon(Lucide.ledger(key), contentDescription = null, tint = if (on) color else c.textSecondary, modifier = Modifier.size(20.dp)) }
}

/** Things to tap in even columns; `wide` columns where there is room for them (a phone held sideways, a tablet). */
@Composable
private fun <T> Cells(items: List<T>, columns: Int, wide: Int, modifier: Modifier = Modifier, cell: @Composable (T) -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val across = if (maxWidth >= 44.dp * wide) wide else columns
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items.chunked(across).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { Box(Modifier.weight(1f)) { cell(it) } }
                    repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
