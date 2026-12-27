package com.simpleopen.music.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.simpleopen.music.domain.model.MetadataNetworkPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

interface NetworkStateProvider {
    fun isNetworkAvailable(): Boolean
    fun isUnmeteredOrWifi(): Boolean
    fun canFetchMetadata(policy: MetadataNetworkPolicy): Boolean
}

@Singleton
class NetworkStateMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
) : NetworkStateProvider {

    private val connectivityManager: ConnectivityManager? by lazy {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }

    override fun isNetworkAvailable(): Boolean {
        val cm = connectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
    }

    override fun isUnmeteredOrWifi(): Boolean {
        val cm = connectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    override fun canFetchMetadata(policy: MetadataNetworkPolicy): Boolean = when (policy) {
        MetadataNetworkPolicy.NEVER -> false
        MetadataNetworkPolicy.ALWAYS -> isNetworkAvailable()
        MetadataNetworkPolicy.WIFI_ONLY -> isNetworkAvailable() && isUnmeteredOrWifi()
    }
}
