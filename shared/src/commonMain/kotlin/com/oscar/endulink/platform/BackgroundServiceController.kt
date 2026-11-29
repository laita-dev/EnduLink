package com.oscar.endulink.platform

expect object BackgroundServiceController {
    fun startKeepAlive(highPower: Boolean = true)
    fun stopKeepAlive()
}

