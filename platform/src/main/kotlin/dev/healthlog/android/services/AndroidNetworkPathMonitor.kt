package dev.healthlog.android.services

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network

/** `NWPathMonitor` of iOS: whether there is a network, not whether it leads anywhere. */
class AndroidNetworkPathMonitor(context: Context) : NetworkPathMonitor {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override fun start(onUpdate: (path: NetworkPath) -> Unit) {
        val active = connectivity.activeNetwork
        onUpdate(NetworkPath(active != null, active?.toString()))
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onUpdate(NetworkPath(true, network.toString()))
            override fun onLost(network: Network) = onUpdate(NetworkPath(false))
        })
    }
}
