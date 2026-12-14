package app.linesikeep.android

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

internal enum class IconTheme(@param:StringRes val title: Int) {
    Daily(R.string.icons_daily),
    Making(R.string.icons_making),
    Steps(R.string.icons_steps),
    Wild(R.string.icons_wild),
    Travel(R.string.icons_travel),
    Work(R.string.icons_work)
}

// Only the key crosses the API boundary. Display order and names belong to this picker.
internal enum class JournalIcon(
    val key: String, val theme: IconTheme, @param:StringRes val label: Int, @param:DrawableRes val drawable: Int,
) {
    House("house", IconTheme.Daily, R.string.journal_icon_house, R.drawable.ic_journal_house),
    Coffee("coffee", IconTheme.Daily, R.string.journal_icon_coffee, R.drawable.ic_journal_coffee),
    Utensils("utensils", IconTheme.Daily, R.string.journal_icon_utensils, R.drawable.ic_journal_utensils),
    Users("users", IconTheme.Daily, R.string.journal_icon_users, R.drawable.ic_journal_users),
    Baby("baby", IconTheme.Daily, R.string.journal_icon_baby, R.drawable.ic_journal_baby),
    Cat("cat", IconTheme.Daily, R.string.journal_icon_cat, R.drawable.ic_journal_cat),
    Dog("dog", IconTheme.Daily, R.string.journal_icon_dog, R.drawable.ic_journal_dog),
    CalendarHeart("calendar-heart", IconTheme.Daily, R.string.journal_icon_calendar_heart, R.drawable.ic_journal_calendar_heart),
    NotebookPen("notebook-pen", IconTheme.Making, R.string.journal_icon_notebook_pen, R.drawable.ic_journal_notebook_pen),
    BookOpen("book-open", IconTheme.Making, R.string.journal_icon_book_open, R.drawable.ic_journal_book_open),
    PenLine("pen-line", IconTheme.Making, R.string.journal_icon_pen_line, R.drawable.ic_journal_pen_line),
    Feather("feather", IconTheme.Making, R.string.journal_icon_feather, R.drawable.ic_journal_feather),
    BookMarked("book-marked", IconTheme.Making, R.string.journal_icon_book_marked, R.drawable.ic_journal_book_marked),
    Lightbulb("lightbulb", IconTheme.Making, R.string.journal_icon_lightbulb, R.drawable.ic_journal_lightbulb),
    Palette("palette", IconTheme.Making, R.string.journal_icon_palette, R.drawable.ic_journal_palette),
    Music("music", IconTheme.Making, R.string.journal_icon_music, R.drawable.ic_journal_music),
    Camera("camera", IconTheme.Making, R.string.journal_icon_camera, R.drawable.ic_journal_camera),
    Heart("heart", IconTheme.Steps, R.string.journal_icon_heart, R.drawable.ic_journal_heart),
    HeartPulse("heart-pulse", IconTheme.Steps, R.string.journal_icon_heart_pulse, R.drawable.ic_journal_heart_pulse),
    Brain("brain", IconTheme.Steps, R.string.journal_icon_brain, R.drawable.ic_journal_brain),
    Sparkles("sparkles", IconTheme.Steps, R.string.journal_icon_sparkles, R.drawable.ic_journal_sparkles),
    Footprints("footprints", IconTheme.Steps, R.string.journal_icon_footprints, R.drawable.ic_journal_footprints),
    Bike("bike", IconTheme.Steps, R.string.journal_icon_bike, R.drawable.ic_journal_bike),
    Dumbbell("dumbbell", IconTheme.Steps, R.string.journal_icon_dumbbell, R.drawable.ic_journal_dumbbell),
    Leaf("leaf", IconTheme.Wild, R.string.journal_icon_leaf, R.drawable.ic_journal_leaf),
    Flower("flower", IconTheme.Wild, R.string.journal_icon_flower, R.drawable.ic_journal_flower),
    Sprout("sprout", IconTheme.Wild, R.string.journal_icon_sprout, R.drawable.ic_journal_sprout),
    TreePine("tree-pine", IconTheme.Wild, R.string.journal_icon_tree_pine, R.drawable.ic_journal_tree_pine),
    Sun("sun", IconTheme.Wild, R.string.journal_icon_sun, R.drawable.ic_journal_sun),
    Moon("moon", IconTheme.Wild, R.string.journal_icon_moon, R.drawable.ic_journal_moon),
    Star("star", IconTheme.Wild, R.string.journal_icon_star, R.drawable.ic_journal_star),
    Waves("waves", IconTheme.Wild, R.string.journal_icon_waves, R.drawable.ic_journal_waves),
    Mountain("mountain", IconTheme.Wild, R.string.journal_icon_mountain, R.drawable.ic_journal_mountain),
    MapPin("map-pin", IconTheme.Travel, R.string.journal_icon_map_pin, R.drawable.ic_journal_map_pin),
    Plane("plane", IconTheme.Travel, R.string.journal_icon_plane, R.drawable.ic_journal_plane),
    Anchor("anchor", IconTheme.Travel, R.string.journal_icon_anchor, R.drawable.ic_journal_anchor),
    Tent("tent", IconTheme.Travel, R.string.journal_icon_tent, R.drawable.ic_journal_tent),
    Compass("compass", IconTheme.Travel, R.string.journal_icon_compass, R.drawable.ic_journal_compass),
    Globe("globe", IconTheme.Travel, R.string.journal_icon_globe, R.drawable.ic_journal_globe),
    Target("target", IconTheme.Work, R.string.journal_icon_target, R.drawable.ic_journal_target),
    GraduationCap("graduation-cap", IconTheme.Work, R.string.journal_icon_graduation_cap, R.drawable.ic_journal_graduation_cap),
    Briefcase("briefcase", IconTheme.Work, R.string.journal_icon_briefcase, R.drawable.ic_journal_briefcase);

    companion object {
        val byTheme = entries.groupBy { it.theme }
        private val byKey = entries.associateBy { it.key }
        fun resolve(key: String?): JournalIcon? = byKey[key]
    }
}
