package com.widgetai.app.renderer

/** Finds the bundled icon a model meant. Small models guess names such as "bitcoin" or "check_circle_filled". */
internal class IconNames(names: Collection<String>) {
    private val all = names.toHashSet()
    private val byWord: Map<String, List<String>> = names.flatMap { name -> name.split('_').map { it to name } }.groupBy({ it.first }, { it.second })

    /** Null when nothing is close. */
    fun find(name: String): String? {
        if (name in all) return name
        MEANT[name]?.let { return it }
        val words = name.split('_').filter { it.isNotEmpty() && it !in NOISE }
        val plain = words.joinToString("_")
        if (plain in all) return plain
        MEANT[plain]?.let { return it }
        // The icon sharing the most words wins, then the one with the fewest extra words.
        val best = words.flatMap { byWord[it].orEmpty() }.groupingBy { it }.eachCount().entries
            .minWithOrNull(compareBy({ -it.value }, { it.key.length }, { it.key }))?.key
        return words.firstNotNullOfOrNull { MEANT[it] }?.takeIf { best == null || words.size > 1 && best.split('_').count { w -> w in words } < 2 } ?: best
    }

    private companion object {
        val NOISE = setOf("outline", "outlined", "filled", "fill", "rounded", "round", "sharp", "icon", "o", "alt", "solid", "regular")
        val MEANT = """dollar attach_money,money attach_money,cash payments,coin paid,coins paid,crypto currency_bitcoin,ethereum diamond,cat pets,dog pets,pet pets,paw pets,fish set_meal,
            trash delete,bin delete,gear settings,cog settings,calendar event,clock schedule,alarm_clock alarm,sun wb_sunny,sunny wb_sunny,weather wb_sunny,rain water_drop,rainy water_drop,drop water_drop,water water_drop,snow ac_unit,
            moon bedtime,night bedtime,sleep bedtime,wind air,heart favorite,bell notifications,coffee local_cafe,tea emoji_food_beverage,food restaurant,meal restaurant,drink local_drink,glass local_drink,
            run directions_run,running directions_run,walk directions_walk,steps directions_walk,gym fitness_center,workout fitness_center,dumbbell fitness_center,reading menu_book,books library_books,user person,users group,
            location place,pin place,plus add,minus remove,play play_arrow,stopwatch timer,reset restart_alt,fire local_fire_department,flame local_fire_department,streak local_fire_department,plant local_florist,flower local_florist,
            tree park,car directions_car,plane flight,airplane flight,bike directions_bike,bus directions_bus,pill medication,medicine medication,baby child_care,graph show_chart,chart bar_chart,stats bar_chart,arrow_up arrow_upward,
            arrow_down arrow_downward,up arrow_upward,down arrow_downward,battery battery_full,torch flashlight_on,flashlight flashlight_on,trophy emoji_events,medal military_tech,smile mood,happy mood,sad mood_bad,news newspaper,
            message chat,email mail,envelope mail,todo checklist,tasks checklist,tick check,cross close,x close,gift card_giftcard,game sports_esports,dice casino,football sports_soccer,soccer sports_soccer,globe public,world public,
            speaker volume_up,sound volume_up,mute volume_off,picture image,photo image,home_screen home,idea lightbulb,bulb lightbulb,percent percent,tip payments,bill receipt,left chevron_left,right chevron_right"""
            .split(',').associate { it.trim().split(' ').let { (from, to) -> from to to } }
    }
}
