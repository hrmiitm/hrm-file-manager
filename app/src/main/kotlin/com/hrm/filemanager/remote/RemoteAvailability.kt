package com.hrm.filemanager.remote

import com.hrm.filemanager.server.EventHub

/** Tells the web page whether the phone screen can be opened, so it can show or hide its button. */
object RemoteAvailability {
    @Volatile
    var enabled = false
        set(value) {
            if (field == value) return
            field = value
            EventHub.publish("info")
        }
}
