package app.questline

import org.lsposed.hiddenapibypass.HiddenApiBypass

/** The iPhone part talks to Bluetooth features Android hides from normal apps. */
object Bypass { fun open() { HiddenApiBypass.addHiddenApiExemptions("") } }
