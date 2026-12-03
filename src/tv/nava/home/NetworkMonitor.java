package tv.nava.home;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;

final class NetworkMonitor {
    private final ConnectivityManager connectivity;

    NetworkMonitor(Context context) {
        connectivity = context.getSystemService(ConnectivityManager.class);
    }

    String status() {
        if (connectivity == null) return "Network unavailable";
        NetworkCapabilities network;
        try {
            network = connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        } catch (SecurityException unavailable) {
            return "Network unavailable";
        }
        if (network == null) return "Disconnected";
        if (network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Connected";
        if (network.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
        return "Network settings";
    }
}
