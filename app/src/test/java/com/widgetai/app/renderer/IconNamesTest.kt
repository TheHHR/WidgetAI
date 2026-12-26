package com.widgetai.app.renderer

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class IconNamesTest {
    private val names = File("src/main/assets/icons.txt").readLines()
    private val icons = IconNames(names)

    @Test fun guessesLandOnARealIcon() {
        val expected = mapOf("home" to "home", "dollar" to "attach_money", "bitcoin" to "currency_bitcoin", "cryptocurrency_bitcoin" to "currency_bitcoin", "check_circle_filled" to "check_circle",
            "cat" to "pets", "arrow_up" to "arrow_upward", "favorite_outline" to "favorite_outline", "zzgrblx" to null, "" to null)
        for ((asked, found) in expected) assertEquals(asked, found, icons.find(asked))
        for (asked in listOf("heart_filled", "trash_icon", "user_circle", "coffee_cup", "running_man")) assertTrue(asked, icons.find(asked) in names)
    }

    @Test fun everyIconInTheGuideAndStartersIsReal() {
        val text = File("src/main/assets/widget-guide.md").readText() + File("src/main/assets/starters").listFiles()!!.joinToString("") { it.readText() }
        val used = Regex("""Icon(?:Button)?\("([a-z_]+)"|icon: "([a-z_]+)"|Empty\("([a-z_]+)"""").findAll(text).map { it.groupValues.drop(1).first(String::isNotEmpty) }.toSet()
        assertTrue(used.size > 15)
        assertEquals(emptySet<String>(), used - names.toSet())
    }
}
