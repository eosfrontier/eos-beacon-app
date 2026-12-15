package nl.eosfrontier.beacon

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One of Beacon's colour schemes (`eos-beacon/public/_includes/css/colors-*.scss`), as ARGB ints so
 * notifications and the widget can use them too.
 */
data class Scheme(
    val name: String,
    val bg: Int,
    val blocks: Int,
    val blocksMedium: Int,
    val blocksLight: Int,
    val border: Int,
    val title: Int,
    val alt: Int,
    @androidx.annotation.DrawableRes val widgetBackground: Int,
)

/** Beacon's colour schemes by the name a broadcast's `colorscheme` uses. */
object Schemes {
    const val TEXT = 0xFFFFFFFF.toInt()
    const val MUTED = 0xFFBFCFCF.toInt()
    const val GREEN = 0xFF4FE38B.toInt()
    const val RED = 0xFFFF6B5E.toInt()

    /** The sound mode's signs, the same in every scheme so they are always recognised. */
    const val AMBER = 0xFFF2A83B.toInt()

    val default = Scheme("0", 0xFF012324.toInt(), 0xFF042A34.toInt(), 0xFF053A47.toInt(), 0xFF0B5E66.toInt(), 0xFF39DBCC.toInt(), 0xFF39DBCC.toInt(), 0xFFF2A83B.toInt(), R.drawable.widget_bg_default)
    val attack = Scheme("attack", 0xFF222222.toInt(), 0xFF550000.toInt(), 0xFF660000.toInt(), 0xFFBC0000.toInt(), 0xFFBC0000.toInt(), 0xFFF2A83B.toInt(), 0xFFF2A83B.toInt(), R.drawable.widget_bg_attack)
    val hazard = Scheme("hazard", 0xFF012324.toInt(), 0xFF042A34.toInt(), 0xFF053A47.toInt(), 0xFF0B5E66.toInt(), 0xFFFFCC00.toInt(), 0xFFFFCC00.toInt(), 0xFFFFCC00.toInt(), R.drawable.widget_bg_hazard)
    val psyhazard = Scheme("psyhazard", 0xFF240120.toInt(), 0xFF330033.toInt(), 0xFF470047.toInt(), 0xFF660066.toInt(), 0xFFFFCC00.toInt(), 0xFFFFCC00.toInt(), 0xFFFFCC00.toInt(), R.drawable.widget_bg_psyhazard)
    val gray = Scheme("gray", 0xFF222222.toInt(), 0xFF333333.toInt(), 0xFF3A3A3A.toInt(), 0xFF3F3F3F.toInt(), 0xFFCCCCCC.toInt(), 0xFFDDDDDD.toInt(), 0xFFDDDDDD.toInt(), R.drawable.widget_bg_gray)

    /** The scheme for a broadcast's `colorscheme`; unknown names and `default` give the default. */
    fun of(name: String): Scheme = when (name.lowercase()) {
        "attack" -> attack
        "hazard" -> hazard
        "psyhazard" -> psyhazard
        "gray", "grey" -> gray
        else -> default
    }

    /** The colour for an alert level's tone, e.g. green for Code Green. */
    fun tone(tone: LevelTone, scheme: Scheme): Int = when (tone) {
        LevelTone.GREEN -> GREEN
        LevelTone.RED -> RED
        LevelTone.AMBER -> scheme.alt
    }
}

/** Beacon's fonts, bundled from `eos-beacon/public/_includes/fonts`. */
object BeaconFonts {
    val titillium = FontFamily(Font(R.font.titillium_regular), Font(R.font.titillium_bold, FontWeight.Bold))
    val profont = FontFamily(Font(R.font.profont))
}

/** A Compose colour from an ARGB int. */
val Int.color: Color get() = Color(this)

/** A Beacon block: a coloured left border, a header strip and a body. */
@Composable
fun Panel(scheme: Scheme, header: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Row(modifier = modifier.height(IntrinsicSize.Min).background(scheme.blocks.color)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(scheme.border.color))
        Column(Modifier.fillMaxWidth()) {
            Text(
                header.uppercase(),
                modifier = Modifier.fillMaxWidth().background(scheme.blocksMedium.color).padding(horizontal = 10.dp, vertical = 4.dp),
                color = scheme.title.color,
                fontFamily = BeaconFonts.titillium,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 1.5.sp,
            )
            Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp), content = content)
        }
    }
}

/** A small outlined label such as "● ONLINE" or "PRIORITY 8". */
@Composable
fun Pill(text: String, color: Color) {
    Text(
        text,
        modifier = Modifier.border(1.dp, color).padding(horizontal = 8.dp, vertical = 3.dp),
        color = color,
        fontFamily = BeaconFonts.profont,
        fontSize = 11.sp,
    )
}

/** A Beacon button: outlined, or filled with the scheme's light block colour. */
@Composable
fun BeaconButton(text: String, scheme: Scheme, filled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // As in the mock: the hazard schemes fill their main button with their yellow, with dark text.
    val yellow = scheme.name == "hazard" || scheme.name == "psyhazard"
    val fill = if (yellow) scheme.border else scheme.blocksLight
    val background = if (filled) fill.color else Color.Transparent
    val outline = if (filled) fill.color else scheme.title.color
    val label = when {
        !filled -> scheme.title
        yellow -> scheme.bg
        else -> Schemes.TEXT
    }
    Box(
        modifier = modifier
            .height(52.dp)
            .background(background)
            .border(2.dp, outline)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text.uppercase(),
            color = label.color,
            fontFamily = BeaconFonts.profont,
            fontSize = 16.sp,
            letterSpacing = 2.sp,
        )
    }
}
