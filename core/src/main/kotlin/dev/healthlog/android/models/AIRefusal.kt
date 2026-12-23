package dev.healthlog.android.models

import dev.healthlog.android.util.fromRawValue

/** An AI action the server refused because its capability is unavailable. */
data class AIRefusal(
    val errorCode: String,
    val capability: AICapabilityKey? = null,
    val reason: AIUnavailableReason? = null,
    val module: String? = null,
    val httpStatus: Int = 403,
) {
    sealed interface Kind {
        data class OperatorDisabled(val operatorSwitch: String) : Kind
        data object RecordNotPermitted : Kind
        data object NoProvider : Kind
        data object ModuleDisabled : Kind
        data object ConsentRequired : Kind

        /** Also for a code this app does not know. */
        data object Unavailable : Kind
    }

    /** From the code alone, which is the stable part. */
    val kind: Kind
        get() = when {
            errorCode.startsWith(operatorDisabledPrefix) -> Kind.OperatorDisabled(errorCode.removePrefix(operatorDisabledPrefix))
            errorCode == recordNotPermittedCode -> Kind.RecordNotPermitted
            errorCode == providerNoneCode -> Kind.NoProvider
            errorCode == "module.disabled" -> Kind.ModuleDisabled
            errorCode == consentRequiredCode -> Kind.ConsentRequired
            else -> Kind.Unavailable
        }

    /** The named one, or all the operator's switch covers when an older server names only the switch. */
    val affectedCapabilities: List<AICapabilityKey>
        get() {
            if (capability != null) return listOf(capability)
            val kind = kind as? Kind.OperatorDisabled ?: return emptyList()
            return AICapabilityKey.covered(byOperatorSwitch = kind.operatorSwitch)
        }

    /** What this refusal says about the capability until the account is read again. */
    val impliedState: AICapabilityState
        get() {
            val resolvedReason = reason ?: when (kind) {
                is Kind.OperatorDisabled -> AIUnavailableReason.operatorDisabled
                is Kind.RecordNotPermitted -> AIUnavailableReason.notPermittedForRecord
                is Kind.NoProvider -> AIUnavailableReason.noProvider
                is Kind.ModuleDisabled -> AIUnavailableReason.moduleDisabled
                is Kind.ConsentRequired -> AIUnavailableReason.consentRequired
                is Kind.Unavailable -> AIUnavailableReason.checkFailed
            }
            val onDevice = resolvedReason == AIUnavailableReason.noProvider || resolvedReason == AIUnavailableReason.consentRequired
            return AICapabilityState(available = false, reason = resolvedReason, onDeviceAllowed = onDevice)
        }

    companion object {
        const val operatorDisabledPrefix = "assistant.disabled."
        const val recordNotPermittedCode = "ai.record.notPermitted"
        const val providerNoneCode = "ai.provider.none"
        const val unavailableCode = "ai.unavailable"
        const val consentRequiredCode = "consent.ai.required"
        const val usageLevelTooLowCode = "ai.usage.levelTooLow"

        /** Null when the envelope is something else. */
        fun from(status: Int, meta: APIEnvelopeMeta?, topLevelCode: String?): AIRefusal? {
            val code = (meta?.errorCode ?: topLevelCode)?.ifEmpty { null } ?: return null
            val isOperator = code.startsWith(operatorDisabledPrefix) && code.length > operatorDisabledPrefix.length
            val isAICode = code in listOf(recordNotPermittedCode, providerNoneCode, unavailableCode, usageLevelTooLowCode)
            if (!(isOperator && status == 403) && !isAICode) return null
            return AIRefusal(
                errorCode = code,
                capability = AICapabilityKey.entries.fromRawValue(meta?.capability),
                reason = meta?.reason?.ifEmpty { null }?.let { AIUnavailableReason.Serializer.of(wireValue = it) },
                module = meta?.module?.ifEmpty { null },
                httpStatus = status,
            )
        }

        /** What the server would answer, for a page refused before any request. */
        fun implied(by: AICapabilityState, capability: AICapabilityKey): AIRefusal {
            val reason = by.reason ?: AIUnavailableReason.unknown
            val code = when (reason) {
                AIUnavailableReason.operatorDisabled -> operatorDisabledPrefix + capability.operatorSwitch
                AIUnavailableReason.notPermittedForRecord -> recordNotPermittedCode
                AIUnavailableReason.moduleDisabled, AIUnavailableReason.userDisabled -> "module.disabled"
                AIUnavailableReason.noProvider -> providerNoneCode
                AIUnavailableReason.consentRequired -> consentRequiredCode
                AIUnavailableReason.usageLevel -> usageLevelTooLowCode
                AIUnavailableReason.checkFailed, AIUnavailableReason.unknown -> unavailableCode
            }
            return AIRefusal(errorCode = code, capability = capability, reason = reason, httpStatus = 0)
        }

        /** The AI side of `403 module.disabled` when it names a capability. */
        fun moduleRefusal(meta: APIEnvelopeMeta): AIRefusal? {
            val capability = AICapabilityKey.entries.fromRawValue(meta.capability) ?: return null
            return AIRefusal(
                errorCode = "module.disabled",
                capability = capability,
                reason = meta.reason?.ifEmpty { null }?.let { AIUnavailableReason.Serializer.of(wireValue = it) }
                    ?: AIUnavailableReason.moduleDisabled,
                module = meta.module,
                httpStatus = 403,
            )
        }
    }
}
