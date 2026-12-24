// The settings of the account: who may sign in, what reaches it from outside,
// where its values come from, and what the assistant may do.
import Foundation
@testable import HealthLogCore

private let ladders = #"{"steps":["APPLE_HEALTH","MANUAL"],"metricPriority":{"steps":["APPLE_HEALTH","MANUAL"],"laterMetric":["WITHINGS"]},"deviceTypePriority":{"steps":["watch","phone"]},"laterWord":["A"]}"#

private let settingsAnswers: (String, String) -> (Int, String)? = { method, path in
    switch (method, path) {
    case ("GET", "/api/auth/me/sessions"):
        sent(#"{"sessions":[{"id":"s1","device":"Firefox","ipMasked":"203.0.113.x","location":"Leipzig","lastActiveAt":"2026-12-22T08:00:00.000Z","createdAt":"2026-12-01T08:00:00.000Z","isCurrent":true},{"id":"s2","device":"Phone","createdAt":"2026-12-01T08:00:00.000Z"}]}"#)
    case ("DELETE", "/api/auth/me/sessions"):
        sent(#"{"sessionsRevoked":2,"accessTokensRevoked":1,"connectorsRevoked":0,"shareLinksRevoked":0,"grantsKept":[{"id":"g1","account":{"username":"kim","displayName":" Kim "}},{"nobody":true}]}"#)
    case ("GET", "/api/auth/passkeys"):
        sent(#"[{"id":"p1","name":"Laptop","credentialDeviceType":"multiDevice","credentialBackedUp":true,"createdAt":"2026-12-01T08:00:00.000Z","lastUsedAt":null}]"#)
    case ("GET", "/api/auth/me/mfa"):
        sent(#"{"totp":{"enabled":true},"recoveryCodesRemaining":7,"webauthn":[{"id":"k1","name":"Blue key","createdAt":"2026-12-01T08:00:00.000Z"}],"passkeyNudgeDismissed":false,"proofMethods":["totp"]}"#)
    case ("POST", "/api/auth/step-up"):
        sent(#"{"elevation":"proof-1","expiresAt":"2026-12-23T08:05:00.000Z","expiresInSeconds":300,"method":"totp","satisfiesFreshFactor":true}"#)
    case ("POST", "/api/auth/me/mfa/totp/setup"): sent(#"{"otpauthUri":"otpauth://totp/HealthLog?secret=ABC","totpSecret":"ABC"}"#)
    case ("POST", "/api/auth/me/mfa/totp/confirm"): sent(#"{"enabled":true,"recoveryCodes":["a-1","b-2"],"recoveryCodesRemaining":2}"#)
    case ("POST", "/api/auth/me/mfa/recovery-codes/regenerate"): sent(#"{"recoveryCodes":["c-3"],"recoveryCodesRemaining":1}"#)
    case ("GET", "/api/mcp/connections"):
        sent(#"[{"id":"c1","clientName":"Desk","scope":"health:read health:write","createdAt":"2026-12-01T08:00:00.000Z","lastUsedAt":null}]"#)
    case ("GET", "/api/mcp/tokens"), ("GET", "/api/tokens"):
        sent(#"[{"id":"t1","name":"Kitchen","permissions":["health:read"],"lastUsedAt":null,"expiresAt":"2027-01-01T00:00:00.000Z","createdAt":"2026-12-01T08:00:00.000Z","revoked":false}]"#)
    case ("POST", "/api/mcp/tokens"): sent(#"{"token":"hlk_shown_once","name":"Kitchen","expiresAt":null}"#)
    case ("GET", "/api/auth/me/health-score-config"), ("PATCH", "/api/auth/me/health-score-config"), ("PUT", "/api/auth/me/health-score-config"):
        sent(#"{"pillars":["SLEEP","LATER_WORD"],"excludedPillars":["ACTIVITY"],"hasSelection":true,"version":3,"updatedAt":"2026-12-20T08:00:00.000Z"}"#)
    case ("PATCH", "/api/auth/me/modules"), ("GET", "/api/auth/me/modules"): sent(#"{"modules":{"labs":false,"mood":true},"updatedAt":"2026-12-20T08:00:00.000Z"}"#)
    case ("GET", "/api/auth/me/source-priority"), ("PUT", "/api/auth/me/source-priority"): sent(ladders)
    case ("DELETE", "/api/settings/data"): sent(#"{"deleted":true,"restorableUntil":"2027-01-22T08:00:00.000Z"}"#)
    case ("PATCH", "/api/user/profile"):
        sent(#"{"username":"robin","displayName":"Kim","insuranceNumberCountry":"US","insuranceGroupNumber":"G-1","rejectedFields":[{"path":"heightCm","code":"too_big","message":"no"}]}"#)
    case ("GET", "/api/user/ai-provider"): sent(#"{"provider":"OPENAI","model":"gpt-5","hasAnthropicKey":false,"hasOpenaiKey":true,"hasLocalKey":false,"openaiKeyPreview":"f7a1","aiAvailable":true}"#)
    case ("PATCH", "/api/user/ai-provider"): sent(#"{"updated":true}"#)
    case ("PUT", "/api/auth/me/ai-usage"): sent(#"{"level":"frugal","preference":"frugal","source":"user","options":[{"level":"frugal","allowed":true,"estimatedTokensPerDay":4000},{"level":"later"}]}"#)
    case ("GET", "/api/auth/me/coach-prefs"), ("PUT", "/api/auth/me/coach-prefs"): sent(#"{"reasoning":"low","tone":"warm","updatedAt":"2026-12-20T08:00:00.000Z"}"#)
    case ("GET", "/api/consent/ai/latest"): sent(#"{"ai_full":null}"#)
    case ("POST", "/api/consent/ai"): sent(#"{"id":"r1","receipt":{"id":"r1","kind":"ai_full","signedAt":"2026-12-23T08:00:00.000Z"}}"#)
    case ("GET", "/api/withings/status"): sent(#"{"connected":true,"lastSyncedAt":"2026-12-23T07:00:00.000Z","health":{"state":"degraded","reason":"sync_stalled","action":"resume"}}"#)
    case ("GET", "/api/whoop/status"): sent(#"{"connected":true,"configured":true,"tokenExpired":true,"scope":"read:sleep"}"#)
    case ("POST", "/api/integrations/whoop/test"): sent(#"{"ok":true,"latencyMs":12}"#)
    case ("POST", "/api/integrations/whoop/resume"), ("POST", "/api/integrations/withings/resume"): sent(#"{"resumed":true}"#)
    case ("GET", "/api/oura/status"), ("GET", "/api/nightscout/status"): sent(#"{"connected":true,"lastSuccessAt":"2026-12-23T07:00:00.000Z"}"#)
    case ("GET", "/api/oura/credentials"): sent(#"{"hasCredentials":true}"#)
    case ("POST", "/api/oura/sync"), ("POST", "/api/nightscout/sync"): sent(#"{"imported":3,"failed":false,"outcome":"success"}"#)
    case ("POST", "/api/oura/test"), ("POST", "/api/nightscout/test"): sent(#"{"ok":true,"latencyMs":12}"#)
    case ("GET", "/api/integrations/overview"):
        sent(#"{"items":[{"key":"withings","group":"source","setUp":true,"status":"active","lastAt":"2026-12-23T07:00:00.000Z","offered":true},{"group":"nobody"},{"key":"later","group":"later","setUp":false}]}"#)
    case ("DELETE", _), ("POST", _), ("PUT", _), ("PATCH", _): sent("{}")
    default: reads(method, path)
    }
}

func settingsFlows() async {
    await flow("settings.security", answers: settingsAnswers) { w in
        let sessions = SessionsRepository(api: w.api)
        for row in try await sessions.list() { say(row.id, row.device, row.locationLine ?? "-", wire(row.effectiveActivityDate), row.isCurrent) }
        try await sessions.revoke(id: "s2")
        let ended = try await sessions.revokeOthers(keepShareLinks: true)
        say(ended.sessionsRevoked, ended.shareLinksRevoked ?? -1, ended.grantsKept.compactMap(\.label).joined(separator: ","))
        _ = try await sessions.revokeOthers()
        let passkeys = PasskeyRepository(api: w.api)
        for row in try await passkeys.list() { say(row.id, row.name ?? "-", row.credentialDeviceType ?? "-", wire(row.createdAt), wire(row.lastUsedAt)) }
        try await passkeys.rename(id: "p1", name: "  Work laptop ")
        try await passkeys.delete(id: "p1")
        let security = AccountSecurityRepository(api: w.api)
        _ = try await security.changePassword(current: "old", new: "new password", confirm: "new password")
        let status = try await security.mfaStatus()
        say(status.totp.enabled, status.recoveryCodesRemaining, status.webauthn.map(\.name).joined(separator: ","), status.proofMethods?.joined(separator: ",") ?? "-")
        say(try await security.stepUpMint(.password("old")).elevation)
        say(try await security.stepUpMint(.totp("123456")).satisfiesFreshFactor)
        say(try await security.totpSetup(elevation: "proof-1").totpSecret)
        say(try await security.totpConfirm(code: "123456", elevation: "proof-1").recoveryCodes.joined(separator: ","))
        say(try await security.regenerateRecoveryCodes(elevation: "proof-1").recoveryCodes.joined(separator: ","))
        try await security.disableTotp(code: "a-1", method: .recovery, elevation: "proof-1")
        try await security.renameSecurityKey(id: "k1", name: " Red key ", elevation: "proof-1")
        try await security.deleteSecurityKey(id: "k1", elevation: "proof-1")
    }
    await flow("settings.access", answers: settingsAnswers) { w in
        let mcp = McpRepository(api: w.api)
        for row in try await mcp.listConnections() { say(row.id, row.displayName, row.grantsWrite, wire(row.lastUsedAt)) }
        for row in try await mcp.listTokens() { say(row.id, row.displayName, row.permissions.joined(separator: ","), row.isLive(now: now), wire(row.expiresAt)) }
        say(try await mcp.mintToken(name: "Kitchen", scope: .readWrite, elevation: "proof-1").token)
        say(try await mcp.mintToken(name: "Kitchen", scope: .read).name)
        try await mcp.revokeConnection(id: "c1")
        try await mcp.revokeToken(id: "t1")
        let tokens = ApiTokenRepository(api: w.api)
        say(try await tokens.list().count)
        try await tokens.revoke(id: "t1")
    }
    await flow("settings.account", answers: settingsAnswers) { w in
        let settings = SettingsRepository(api: w.api)
        var patch = ProfilePatch(displayName: .some("Kim"), heightCm: .some(178), insuranceNumber: .some(nil))
        let result = try await settings.patchProfile(patch)
        say(result.profile.displayName ?? "-", result.rejectedFields.map { "\($0.path) \($0.code)" }.joined(separator: ","))
        patch = ProfilePatch(dateOfBirth: .some(Date(timeIntervalSince1970: 453_636_000)), gender: .some(nil), insuranceNumberCountry: .some("US"), insuranceGroupNumber: .some("G-1"))
        _ = try await settings.patchProfile(patch)
        _ = try? await settings.setUnitPreference("imperial")
        _ = try? await settings.setGlucoseUnit("mmol/L")
        let score = HealthScoreConfigRepository(api: w.api)
        let config = try await score.fetch()
        say(config.pillars.map(\.rawValue).joined(separator: ","), config.hasSelection, config.version)
        _ = try await score.update(pillars: [.sleep, .activity])
        say(try await ModuleGateRepository(api: w.api).updateModules(changes: ["labs": false]).map { "\($0.key)=\($0.value)" }.sorted().joined(separator: ","))
        let sources = SourcePriorityRepository(api: w.api)
        let ladder = try await sources.fetch()
        say(ladder.ladder(forMetric: "steps")?.joined(separator: ",") ?? "-", ladder.ladder(forMetric: "weight")?.joined(separator: ",") ?? "-")
        _ = try await sources.update(ladder.replacingLadder(forMetric: "weight", to: ["WITHINGS", "MANUAL"]))
        say(wire(try await AccountDataResetRepository(api: w.api).resetAllData().restorableUntil))
    }
    await flow("settings.integrations", answers: settingsAnswers) { w in
        for row in try await IntegrationOverviewRepository(api: w.api).overview().items { say(row.key, row.setUp, row.status ?? "-", wire(row.lastAt), row.offered) }
        let withings = WithingsRepository(api: w.api)
        let status = try await withings.status()
        say(status.connected, wire(status.lastSyncedAt), status.health.map { "\($0.state.wireValue) \($0.reason.wireValue)" } ?? "-")
        try await withings.sync()
        try await withings.resume()
        try await withings.disconnect()
        let whoop = WhoopRepository(api: w.api)
        say(try await whoop.status().needsReconnect)
        try await whoop.saveCredentials(clientId: "id", clientSecret: "secret")
        try await whoop.sync()
        say(try await whoop.test().latencyMs ?? -1)
        _ = try await whoop.resume()
        try await whoop.disconnect()
        try await whoop.deleteCredentials()
        let oura = OAuthIntegrationRepository(api: w.api, provider: .oura)
        say(wire(try await oura.status().lastSync), try await oura.credentialsStatus().hasCredentials)
        try await oura.saveCredentials(clientId: "id", clientSecret: "secret")
        say(try await oura.sync().imported, try await oura.test().ok)
        try await oura.disconnect()
        try await oura.deleteCredentials()
        let nightscout = NightscoutRepository(api: w.api)
        try await nightscout.connect(url: "https://glucose.example.org", token: "t", allowPrivateHost: true)
        say(try await nightscout.status().connected, try await nightscout.sync().outcome, try await nightscout.test().ok)
        try await nightscout.disconnect()
    }
    await flow("settings.assistant", answers: settingsAnswers) { w in
        let providers = AIProviderRepository(api: w.api)
        let config = try await providers.config()
        say(config.resolvedProvider.rawValue, config.isFullyConfigured, config.activeKeyPreview ?? "-")
        _ = try await providers.update(AIProviderUpdate(provider: .some("LOCAL"), model: .some(nil), baseUrl: .some("http://10.0.0.2:11434")))
        _ = try await providers.update(AIProviderUpdate(openaiKey: .some(nil)))
        let usage = try await SettingsRepository(api: w.api).setAIUsage(.frugal)
        say(usage.level.rawValue, usage.options.count)
        _ = try await SettingsRepository(api: w.api).setAIUsage(nil)
        _ = try await AICoachSettingsRepository(api: w.api).setCoachReasoning(.medium)
        let consent = ConsentReceiptRepository(api: w.api)
        say(await consent.recordAcceptedConsent(artefact: "seen", checkExisting: true))
        await consent.revokeAll()
    }
}
