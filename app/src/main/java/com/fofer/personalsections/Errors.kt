package com.fofer.personalsections

import android.content.Context
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object Errors {
    fun friendly(c: Context, e: Throwable, server: String = Prefs.server(c)): String = when (e) {
        is ConnectException, is SocketTimeoutException, is NoRouteToHostException, is UnknownHostException ->
            "Can't reach the Channels server at $server. Make sure Tailscale is on for this TV and the address is right."
        else -> e.message ?: e.javaClass.simpleName
    }
}
