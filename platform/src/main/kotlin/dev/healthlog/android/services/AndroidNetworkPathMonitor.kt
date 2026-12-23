package dev.healthlog.android.services

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network

/** `NWPathMonitor` of iOS: whether there is a network, not whether it leads anywhere. */
class AndroidNetworkPathMonitor(context: Context) : NetworkPathMonitor {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override fun start(onUpdate: (online: Boolean) -> Unit) {
        onUpdate(connectivity.activeNetwork != null)
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onUpdate(true)
            override fun onLost(network: Network) = onUpdate(false)
        })
    }
}
