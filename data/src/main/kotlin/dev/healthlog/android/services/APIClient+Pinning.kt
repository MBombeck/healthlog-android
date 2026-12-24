package dev.healthlog.android.services

import okhttp3.OkHttpClient

/**
 * One session for the question "is this a HealthLog server?", asked before the
 * address is stored. It checks the same pins as the client.
 */
// omitted: guarded: the demonstration keeps every request on the device; it has its own package
internal fun healthLogProbeSession(pinner: CertificatePinner, httpClient: OkHttpClient = OkHttpClient()): URLSession = URLSession(
    httpClient.newBuilder().certificatePinner(pinner.okHttpPinner()).build(),
    URLSessionConfiguration(timeoutIntervalForRequest = 10.0, timeoutIntervalForResource = 60.0, waitsForConnectivity = false),
    isOnline = null,
)
