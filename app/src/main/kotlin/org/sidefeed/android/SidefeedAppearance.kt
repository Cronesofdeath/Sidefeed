package org.sidefeed.android

import android.content.res.Configuration
import android.content.Context
import android.os.Build
import androidx.core.graphics.ColorUtils

internal enum class SidefeedTheme(val title: String) {
    SYSTEM("System"), LIGHT("Light"), DARK("Dark"), BLACK("OLED Black");

    fun resolve(configuration: Configuration): SidefeedTheme =
        if (this != SYSTEM) this
        else if ((configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES) DARK else LIGHT

    companion object {
        fun fromPreference(value: String?) = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

internal enum class SidefeedAccent(val title: String, val color: Int) {
    ANDROID("Match Android", 0xff008469.toInt()), MINT("Mint", 0xff008469.toInt()),
    BLUE("Blue", 0xff326bb8.toInt()), AMBER("Amber", 0xff9f6200.toInt()),
    GRAY("Grayscale", 0xff676b70.toInt());

    fun resolve(context: Context): Int = if (this == ANDROID && Build.VERSION.SDK_INT >= 31)
        context.getColor(android.R.color.system_accent1_600) else color

    companion object {
        fun fromPreference(value: String?) = entries.firstOrNull { it.name == value } ?: ANDROID
    }
}

internal data class SidefeedPalette(
    val night: Boolean,
    val ink: Int,
    val muted: Int,
    val paper: Int,
    val card: Int,
    val accent: Int,
    val onAccent: Int,
    val selected: Int,
    val outline: Int,
) {
    val surface get() = paper
    val surfaceElevated get() = card
    val inkSecondary get() = muted
    val accentContainer get() = selected
    val onAccentContainer get() = ink
    val hairline get() = if (night) 0xff363639.toInt() else 0xffcbdad2.toInt()
    val scrim get() = 0x88000000.toInt()
    val danger get() = if (night) 0xffffb4ab.toInt() else 0xffa52220.toInt()
    val dangerContainer get() = if (night) 0xff5c1817.toInt() else 0xffffdad5.toInt()

    fun withAccent(context: Context, choice: SidefeedAccent): SidefeedPalette {
        val target = if (night) 0xffffffff.toInt() else 0xff000000.toInt()
        var shade = choice.resolve(context)
        for (step in 1..20) {
            if (ColorUtils.calculateContrast(shade, paper) >= 5.5 &&
                ColorUtils.calculateContrast(shade, card) >= 4.5) break
            shade = ColorUtils.blendARGB(choice.resolve(context), target, step / 20f)
        }
        return copy(accent = shade, onAccent = if (night) 0xff101013.toInt() else 0xffffffff.toInt(),
            selected = ColorUtils.blendARGB(card, shade, if (night) .19f else .15f))
    }
    companion object {
        fun of(theme: SidefeedTheme): SidefeedPalette = when (theme) {
            SidefeedTheme.DARK -> SidefeedPalette(
                true, 0xfff0f0f2.toInt(), 0xffb7b7bd.toInt(), 0xff171719.toInt(),
                0xff252528.toInt(), 0xffabc7ff.toInt(), 0xff172642.toInt(),
                0xff303441.toInt(), 0xff515156.toInt(),
            )
            SidefeedTheme.BLACK -> SidefeedPalette(
                true, 0xfff1f1f3.toInt(), 0xffb9b9bf.toInt(), 0xff000000.toInt(),
                0xff171719.toInt(), 0xffabc7ff.toInt(), 0xff172642.toInt(),
                0xff252936.toInt(), 0xff444449.toInt(),
            )
            else -> SidefeedPalette(
                false, 0xff14201e.toInt(), 0xff4b625c.toInt(), 0xfff7faf8.toInt(),
                0xffe8f0ec.toInt(), 0xff006b58.toInt(), 0xffffffff.toInt(),
                0xffcdeee1.toInt(), 0xff97ada5.toInt(),
            )
        }
    }
}
