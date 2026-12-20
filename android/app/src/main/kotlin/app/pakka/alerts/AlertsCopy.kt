package app.pakka.alerts

/**
 * G1: the notes the Alerts screen shows after a change, in one place so the copy check reads them. The registration
 * notes are in [RelaySetup]. ConsentScreen draws a note as done when it starts with "Saved", "Registered" or
 * "Alerts are off", so those prefixes stay.
 */
object AlertsCopy {
    const val REGISTER_FIRST = "Register first."
    const val NOT_TAKEN = "The alert server didn't take the change; nothing changed. Try again."
    const val SAVED = "Saved."
    const val OFF = "Alerts are off. Nothing is sent."
    const val OFF_NOT_DELETED = "Alerts are off on this phone and nothing is sent. The alert server couldn't be reached to delete this home."

    /**
     * What an alert carries, on the child's Alerts screen. By day an alert goes out when the fault happens, so its
     * arrival time shows roughly when the parent pressed: the line says so rather than promise that no time is revealed.
     */
    const val PRIVACY = "An alert says only what went wrong. It never carries voice, video or a photo. By day it goes out " +
        "when the fault happens, so the time it arrives shows roughly when that was."
}
