package dev.healthlog.android.services

import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** A phone with Health Connect that notes what is asked of it. */
class FakeHealthSync : HealthSync {
    val calls = mutableListOf<String>()
    var readiness = HealthSync.Readiness.ready
    var connection = HealthSync.Connection.connected
    var owner: String? = null
    var offered: Set<String>? = setOf("steps", "weight")
    var hasSyncApp = false

    /** The server has taken the key away, and the phone learns it with its next question. */
    var takesKeyAway = false

    override fun readiness() = readiness
    override fun storePages(): List<Intent> = listOf(Intent("store"))
    override suspend fun isConnected(ownerID: String?): Boolean = owner != null && owner == ownerID

    override suspend fun connect(ownerID: String): HealthSync.Connection {
        calls += "connect $ownerID"
        if (connection == HealthSync.Connection.connected) owner = ownerID
        return connection
    }

    override suspend fun permissions(includingCycle: Boolean): Set<String>? {
        calls += "permissions cycle=$includingCycle"
        if (takesKeyAway) {
            takesKeyAway = false
            owner = null
            return null
        }
        return offered
    }

    override val permissionContract = object : ActivityResultContract<Set<String>, Set<String>>() {
        override fun createIntent(context: Context, input: Set<String>) = Intent()
        override fun parseResult(resultCode: Int, intent: Intent?): Set<String> = emptySet()
    }

    override suspend fun grantedPermissions(): Set<String> = emptySet()
    override fun readsAnything(granted: Set<String>): Boolean = granted.any { it in offered.orEmpty() }
    override fun readsInBackground(granted: Set<String>): Boolean = "background" in granted
    override fun settingsPage() = Intent("settings")

    override suspend fun begin(includingCycle: Boolean) {
        calls += "begin"
    }

    override suspend fun sessionBegan(ownerID: String) {
        calls += "session $ownerID"
        if (owner != null && owner != ownerID) disconnect(tellsServer = false)
    }

    override fun sessionEnded() {
        calls += "pause"
    }

    override suspend fun disconnect(tellsServer: Boolean) {
        calls += "disconnect tellsServer=$tellsServer"
        owner = null
    }

    override suspend fun appOpened() {
        calls += "opened"
    }

    override val progress: Flow<HealthSyncProgress> = MutableStateFlow(HealthSyncProgress())

    override suspend fun syncNow() {
        calls += "sync"
    }

    override suspend fun stop() {
        calls += "stop"
    }

    override suspend fun groups(): List<HealthSync.Group> = emptyList()
    override suspend fun isHistoryLimited() = false

    override suspend fun setGroup(kind: HealthSync.Group.Kind, isOn: Boolean) {
        calls += "$kind=$isOn"
    }

    override fun isSyncAppInstalled() = hasSyncApp
    override fun removeSyncAppPage() = Intent("remove")

    override suspend fun forgetSyncApp() {
        calls += "forget"
    }

    override suspend fun obstacle(): HealthSync.Obstacle? = null
    override fun fix(obstacle: HealthSync.Obstacle): List<Intent> = emptyList()
    override suspend fun putOff(obstacle: HealthSync.Obstacle) = Unit
}
