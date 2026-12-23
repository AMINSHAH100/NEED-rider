package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

class LocationStreamingManager(private val context: Context) {
    private val TAG = "LocationStreamingManager"

    // Default coordinates: Collesalvetti, Tuscany, Italy
    private val defaultLat = 43.5933
    private val defaultLng = 10.4735

    private val geoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _currentLocation = MutableStateFlow<Pair<Double, Double>>(Pair(defaultLat, defaultLng))
    val currentLocation: StateFlow<Pair<Double, Double>> = _currentLocation.asStateFlow()

    private val _locationAddress = MutableStateFlow("Collesalvetti, Livorno, Italy")
    val locationAddress: StateFlow<String> = _locationAddress.asStateFlow()

    private val _hasRealLocationFix = MutableStateFlow(false)
    val hasRealLocationFix: StateFlow<Boolean> = _hasRealLocationFix.asStateFlow()

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    @Volatile
    var activeOrderIds: List<String> = emptyList()

    var activeOrderId: String?
        get() = activeOrderIds.firstOrNull()
        set(value) {
            activeOrderIds = if (value.isNullOrBlank()) emptyList() else listOf(value)
        }

    @Volatile
    private var isLiveGpsTrackingEnabled: Boolean = true
    @Volatile
    private var isTracking: Boolean = false
    @Volatile
    private var activeProvider: String? = null
    @Volatile
    private var lastGeocodedLat: Double = Double.NaN
    @Volatile
    private var lastGeocodedLng: Double = Double.NaN
    @Volatile
    private var lastGeocodedAtMs: Long = 0L

    fun setLiveGpsTrackingEnabled(enabled: Boolean) {
        isLiveGpsTrackingEnabled = enabled
        if (!enabled) {
            stopLocationUpdates()
        }
    }

    fun isLiveGpsStreamingEnabled(): Boolean = isLiveGpsTrackingEnabled

    private fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val out = FloatArray(1)
        Location.distanceBetween(lat1, lng1, lat2, lng2, out)
        return out[0]
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (!isLiveGpsTrackingEnabled) return
            val lat = location.latitude
            val lng = location.longitude
            val prev = _currentLocation.value
            if (_hasRealLocationFix.value && distanceMeters(prev.first, prev.second, lat, lng) < 3f) {
                return
            }
            Log.i(TAG, "GPS location updated: $lat, $lng")
            _currentLocation.value = Pair(lat, lng)
            _hasRealLocationFix.value = true
            resolveAddress(lat, lng)
            FirebaseRiderService.updateLiveLocation(lat, lng, activeOrderIds)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private fun resolveAddress(lat: Double, lng: Double) {
        val now = System.currentTimeMillis()
        val movedEnough = lastGeocodedLat.isNaN() ||
            distanceMeters(lastGeocodedLat, lastGeocodedLng, lat, lng) >= 50f
        if (!movedEnough && (now - lastGeocodedAtMs) < 30_000L) {
            return
        }
        lastGeocodedLat = lat
        lastGeocodedLng = lng
        lastGeocodedAtMs = now
        geoScope.launch {
            try {
                val geocoder = Geocoder(context, Locale.ITALY)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    geocoder.getFromLocation(lat, lng, 1) { addresses ->
                        if (addresses.isNotEmpty()) {
                            val addr = addresses[0]
                            val street = addr.thoroughfare ?: ""
                            val number = addr.subThoroughfare ?: ""
                            val city = addr.locality ?: addr.subAdminArea ?: "Collesalvetti"
                            val formatted = listOf(listOf(street, number).filter { it.isNotBlank() }.joinToString(" "), city, "Italy")
                                .filter { it.isNotBlank() }.joinToString(", ")
                            _locationAddress.value = formatted.ifBlank { "Collesalvetti, Livorno, Italy" }
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val list = geocoder.getFromLocation(lat, lng, 1)
                    if (!list.isNullOrEmpty()) {
                        val addr = list[0]
                        val street = addr.thoroughfare ?: ""
                        val city = addr.locality ?: addr.subAdminArea ?: "Collesalvetti"
                        _locationAddress.value = "$street, $city, Italy".trim().removePrefix(", ")
                    }
                }
            } catch (e: Exception) {
                _locationAddress.value = "Lat: %.4f, Lng: %.4f (Collesalvetti, Italy)".format(lat, lng)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startLocationUpdates() {
        if (!isLiveGpsTrackingEnabled) {
            stopLocationUpdates()
            return
        }
        try {
            val hasGps = locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) ?: false
            val hasNetwork = locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ?: false
            val targetProvider = when {
                hasGps -> LocationManager.GPS_PROVIDER
                hasNetwork -> LocationManager.NETWORK_PROVIDER
                else -> null
            }

            if (isTracking && targetProvider != null && activeProvider == targetProvider) {
                return
            }

            if (hasGps) {
                locationManager?.removeUpdates(locationListener)
                locationManager?.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    5000L,
                    10f,
                    locationListener
                )
                isTracking = true
                activeProvider = LocationManager.GPS_PROVIDER
                val lastGps = locationManager?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                if (lastGps != null) {
                    _currentLocation.value = Pair(lastGps.latitude, lastGps.longitude)
                    _hasRealLocationFix.value = true
                    resolveAddress(lastGps.latitude, lastGps.longitude)
                    FirebaseRiderService.updateLiveLocation(lastGps.latitude, lastGps.longitude, activeOrderIds)
                }
            } else if (hasNetwork) {
                locationManager?.removeUpdates(locationListener)
                locationManager?.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    8000L,
                    15f,
                    locationListener
                )
                isTracking = true
                activeProvider = LocationManager.NETWORK_PROVIDER
                val lastNet = locationManager?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                if (lastNet != null) {
                    _currentLocation.value = Pair(lastNet.latitude, lastNet.longitude)
                    _hasRealLocationFix.value = true
                    resolveAddress(lastNet.latitude, lastNet.longitude)
                    FirebaseRiderService.updateLiveLocation(lastNet.latitude, lastNet.longitude, activeOrderIds)
                }
            } else {
                isTracking = false
                activeProvider = null
                Log.w(TAG, "No GPS or Network location provider available. Using default coordinates.")
                FirebaseRiderService.updateLiveLocation(defaultLat, defaultLng, activeOrderIds)
            }
        } catch (e: SecurityException) {
            isTracking = false
            activeProvider = null
            Log.w(TAG, "Location permission not granted: ${e.message}")
        } catch (e: Throwable) {
            isTracking = false
            activeProvider = null
            Log.e(TAG, "Error starting location updates: ${e.message}", e)
        }
    }

    fun stopLocationUpdates() {
        isTracking = false
        activeProvider = null
        try {
            locationManager?.removeUpdates(locationListener)
        } catch (e: Exception) {
            Log.w(TAG, "Error removing location updates: ${e.message}")
        }
    }
}
