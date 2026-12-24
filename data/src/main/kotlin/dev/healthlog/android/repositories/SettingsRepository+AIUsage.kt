package dev.healthlog.android.repositories

import dev.healthlog.android.models.AIUsageLevel
import dev.healthlog.android.models.AIUsagePutRequest
import dev.healthlog.android.models.AIUsageState
import dev.healthlog.android.services.APIRequest

/** Null follows the server again. */
suspend fun SettingsRepository.setAIUsage(level: AIUsageLevel?): AIUsageState = api.send(APIRequest.put<AIUsageState, _>("/api/auth/me/ai-usage", AIUsagePutRequest(level)))
