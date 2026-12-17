package app.pakka.core.model

/** Named CommandIntent so it never clashes with android.content.Intent. */
enum class CommandIntent {
    ROUTINE_SLEEP, ROUTINE_WAKE, AC_ON, AC_OFF, AC_SET_TEMP, AC_COOLER, AC_WARMER,
    AC_SLEEP_ON, AC_OFF_AT, AC_STATUS, FAN_SPEED, FAN_OFF, FAN_ON, TV_OFF, TV_ON, TV_VOL_UP,
    TV_VOL_DOWN, TV_FAV, TV_FIX, YES, NO, REPEAT, HELP
}