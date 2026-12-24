// Files on their way into the vault, what a model reads in them in the
// background, the conversation about one, and the reports of a laboratory.
import Foundation
@testable import HealthLogCore

/// What one address answers, in the order it is asked. The last answer stays.
private final class Turns: @unchecked Sendable {
    private var left: [(Int, String)]
    private let lock = NSLock()
    init(_ answers: (Int, String)...) { left = answers }
    func next() -> (Int, String) { lock.withLock { left.count > 1 ? left.removeFirst() : left[0] } }
}

private func stored(_ id: String) -> String {
    #"{"id":"\#(id)","kind":"LAB_RESULT","title":"Blood count","filename":"scan.pdf","mimeType":"application/pdf","byteSize":8,"status":"STORED","factCount":1,"createdAt":"2026-12-02T08:00:00.000Z","updatedAt":"2026-12-02T08:00:00.000Z"}"#
}

private let opened = #"{"document":\#(stored("doc-1")),"facts":[{"id":"fact-1","factType":"OBSERVATION","status":"PENDING","confidence":0.8,"needsReview":true,"data":{"name":"Ferritin","value":21.5}}]}"#

private func refused(_ status: Int, _ code: String, _ meta: String = "") -> (Int, String) {
    (status, #"{"data":null,"error":"refused","meta":{"errorCode":"\#(code)"\#(meta)}}"#)
}

private func accepted(_ run: String) -> (Int, String) { (202, #"{"data":{"runId":"\#(run)","pollAfterMs":100},"error":null}"#) }

/// The errors of these areas, in words both sides can say.
private func told(_ error: Error) -> String {
    if DocumentsRepository.isModuleDisabled(error) { return "module disabled" }
    if let refusal = DocumentsRepository.aiRefusalKind(error) { return "refused \(refusal)" }
    switch error {
    case let duplicate as DocumentUploadDuplicate: return "duplicate of \(duplicate.existingId)"
    case let DocumentUploadError.fileTooLarge(most): return "too large, \(most) at most"
    case let DocumentUploadError.quotaExceeded(quota, used): return "no room, \(used) of \(quota)"
    case DocumentUploadError.unsupportedType: return "unsupported type"
    case DocumentUploadError.rateLimited, HLError.rateLimited: return "rate limited"
    case let DocumentUploadError.generic(text): return "generic \(text)"
    case DocumentAIConsentError.consentRequired, DocumentChatError.consentRequired: return "consent required"
    case DocumentChatError.notIndexed: return "not indexed"
    case DocumentChatError.operatorDisabled: return "switched off"
    case DocumentChatError.limitReached: return "limit reached"
    case DocumentChatError.emptyReply: return "empty reply"
    case DocumentChatError.decode: return "no frames"
    case let DocumentChatError.provider(code): return "provider \(code)"
    case let HLError.server(status, code, _): return "server \(status) \(code ?? "-")"
    default: return "something else"
    }
}

@MainActor
private func attempt(_ body: () async throws -> Void) async {
    do { try await body() } catch { say(told(error)) }
}

private let agreed = DocumentAIConsentLeaseProvider { DocumentAIConsentLease(ownerUserID: "hermetic-user", bearerToken: "lease-1", scope: .serverManaged) }

@MainActor
func vaultFlows() async {
    let uploads = Turns(
        (201, #"{"data":\#(stored("doc-1")),"error":null,"meta":{"duplicate":false}}"#),
        (201, #"{"data":\#(stored("doc-2")),"error":null,"meta":{"duplicate":true}}"#),
        (200, #"{"data":\#(stored("doc-3")),"error":null}"#),
        refused(409, "documents.inbound.duplicate", #","reason":"duplicateExists","existingId":"doc-7""#),
        refused(409, "documents.inbound.conflict"),
        refused(413, "documents.inbound.fileTooLarge"),
        refused(415, "documents.inbound.unsupportedType"),
        refused(429, "documents.inbound.rateLimited"),
        refused(403, "module.disabled", #","module":"\#(ModuleKey.inboundDocuments.wireKey)""#),
        refused(500, "internal"),
        (201, #"{"data":null,"error":null}"#)
    )
    let usage = Turns(
        (200, #"{"data":{"usedBytes":95,"quotaBytes":100,"maxFileBytes":20,"acceptedExtensions":["pdf"]},"error":null}"#),
        (200, #"{"data":{"usedBytes":0,"quotaBytes":100,"maxFileBytes":4,"acceptedExtensions":["pdf"]},"error":null}"#)
    )
    await flow("body.uploads", answers: { method, path in
        switch (method, path) {
        case ("POST", "/api/documents/inbound"): uploads.next()
        case ("GET", "/api/documents/inbound/usage"): usage.next()
        case ("GET", "/api/documents/inbound/doc-1/original"): (200, "%PDF-1.4")
        default: nil
        }
    }) { w in
        let repo = DocumentsRepository(api: w.api)
        let plain = DocumentUploadDraft(data: Data("%PDF-1.4".utf8), filename: "scan.pdf", mimeType: "application/pdf")
        let described = DocumentUploadDraft(
            data: Data("%PDF-1.4".utf8), filename: "Befund März.pdf", mimeType: "application/pdf", title: "Blood count", kind: .labResult,
            documentDate: "2026-12-01", episodeIds: ["ep-1", "ep-2"], defersAIRead: true
        )
        let empty = DocumentUploadDraft(data: Data("%PDF-1.4".utf8), filename: "scan.pdf", mimeType: "application/pdf", title: "", documentDate: "")
        for draft in [plain, described, empty] + Array(repeating: plain, count: 8) {
            await attempt {
                let outcome = try await repo.upload(draft, usage: nil)
                say(outcome.document.id, outcome.isDuplicate)
            }
        }
        // Neither of the two leaves the device.
        for _ in 0 ..< 2 { await attempt { _ = try await repo.upload(plain, usage: repo.usage()) } }
        let (file, response) = try await repo.original(id: "doc-1")
        say(String(decoding: file, as: UTF8.self), response.statusCode)
    }

    let extracts = Turns(accepted("run-1"), (200, #"{"data":\#(opened),"error":null}"#))
    let indexes = Turns(accepted("run-2"), (200, #"{"data":{"documentId":"doc-1","indexed":true,"tokenCount":812.0},"error":null}"#))
    let summaries = Turns(accepted("run-3"), accepted("run-4"), accepted("run-5"))
    let suggestions = Turns(
        (200, #"{"suggestions":{"title":"Blood count","kind":"LATER_KIND"}}"#),
        refused(403, "assistant.disabled.documents"),
        refused(403, "ai.record.notPermitted"),
        refused(409, "ai.provider.none"),
        refused(422, "documents.inbound.providerUnsupported")
    )
    let first = Turns(
        (200, #"{"data":{"id":"run-1","status":"QUEUED","retryAfterMs":100},"error":null}"#),
        (200, #"{"data":{"id":"run-1","status":"LATER_WORD","retryAfterMs":100},"error":null}"#),
        (200, #"{"data":{"id":"run-1","status":"SUCCEEDED","result":{"documentId":"doc-1","factsStaged":2,"incomplete":true}},"error":null}"#)
    )
    await flow("body.reads", answers: { method, path in
        switch (method, path) {
        case ("POST", "/api/documents/inbound/doc-1/extract"): extracts.next()
        case ("POST", "/api/documents/inbound/doc-1/index"): indexes.next()
        case ("POST", "/api/documents/inbound/doc-1/summary"): summaries.next()
        case ("POST", "/api/documents/inbound/doc-1/suggest"): suggestions.next()
        case ("POST", "/api/documents/inbound/reindex"): sent(#"{"enqueued":3}"#)
        case (_, "/api/documents/inbound/doc-1"), (_, "/api/documents/inbound/doc-1/lab-values"): sent(opened)
        case (_, "/api/ai-runs/run-1"): first.next()
        case (_, "/api/ai-runs/run-2"): sent(#"{"id":"run-2","status":"FAILED","error":{"code":"aiRuns.readerBusy","message":"busy","status":409}}"#)
        case (_, "/api/ai-runs/run-3"): sent(#"{"id":"run-3","status":"SUCCEEDED","result":{"summary":"","text":"Ferritin 21,5"}}"#)
        case (_, "/api/ai-runs/run-4"): sent(#"{"id":"run-4","status":"FAILED","error":{"code":"documents.inbound.outputLimit","status":422}}"#)
        case (_, "/api/ai-runs/run-5"): sent(#"{"id":"run-5","status":"FAILED","error":{"code":"rate","message":"slow down","status":429}}"#)
        default: nil
        }
    }) { w in
        let repo = DocumentsRepository(api: w.api, externalAIConsent: agreed)
        for text in [nil, DocumentTextExtractRequest(text: "Ferritin 21,5", kind: .labResult)] {
            let read = try await repo.extract(id: "doc-1", text: text)
            say(read.document.id, read.facts.count, read.extractionIncomplete)
        }
        do { _ = try await repo.index(id: "doc-1") } catch { say(told(error), DocumentsRepository.isReaderBusy(error)) }
        let index = try await repo.index(id: "doc-1", text: DocumentAiTextRequest(text: "Ferritin 21,5"))
        say(index.documentId, index.indexed, index.tokenCount)
        try await say(repo.summary(id: "doc-1", mode: .text, preferRun: true).prose ?? "-")
        do { _ = try await repo.summary(id: "doc-1", preferRun: true) } catch { say(told(error), DocumentsRepository.isOutputLimit(error)) }
        await attempt { _ = try await repo.summary(id: "doc-1", text: DocumentAiTextRequest(text: "Ferritin 21,5", kind: .labResult), preferRun: true) }
        for _ in 0 ..< 5 {
            await attempt {
                let suggestion = try await repo.suggest(id: "doc-1", preferRun: true)
                say(suggestion.title ?? "-", suggestion.kind?.rawValue ?? "-", suggestion.hasAny)
            }
        }
        try await say(repo.reindexAll().enqueued)
        try await say(repo.readLabValues(id: "doc-1").facts.count)
        // Nobody agreed: nothing is sent.
        await attempt { _ = try await DocumentsRepository(api: w.api).extract(id: "doc-1") }
    }

    let answers = Turns(
        (200, ": hello\n\ndata: {\"type\":\"token\",\"token\":\"Iron \"}\n\nevent: message\ndata: {\"type\":\"token\",\n"
            + "data: \"token\":\"is low.\"}\n\ndata: {\"type\":\"later\"}\n\ndata: {\"type\":\"done\",\"conversationId\":\"chat-1\",\"messageId\":\"m-2\"}\n\n"),
        (200, "data: {\"type\":\"token\",\"token\":\"Iron\"}\n\ndata: {\"type\":\"error\",\"code\":\"documents.chat.budgetExceeded\"}\n\n"),
        (200, "data: {\"type\":\"error\",\"message\":\"the provider gave up\"}\n\n"),
        (200, "data: {\"type\":\"done\"}\n\n"),
        (200, "nothing in here\n"),
        refused(422, "documents.inbound.notIndexed"),
        refused(403, "consent.ai.required"),
        refused(403, "assistant.disabled.documents")
    )
    await flow("body.chat", answers: { method, path in
        switch (method, path) {
        case ("GET", "/api/documents/inbound/doc-1/chat"):
            sent(#"{"id":"chat-1","title":"Iron","messages":[{"id":"m-1","role":"user","content":"What about iron?","createdAt":"2026-12-22T08:00:00.000Z"},{"id":"m-2","role":"later","content":"It is low."}]}"#)
        case ("POST", "/api/documents/inbound/doc-1/chat"): answers.next()
        default: nil
        }
    }) { w in
        let repo = DocumentsRepository(api: w.api, externalAIConsent: agreed)
        let thread = try await repo.chatHistory(id: "doc-1", conversationId: "chat-1").detail
        for message in thread?.messages ?? [] { say(message.id, message.role.rawValue, message.content) }
        for turn in 0 ..< 8 {
            var heard = "", done = "-"
            do {
                for try await token in repo.chatStream(id: "doc-1", message: "What about iron?", conversationId: turn == 0 ? nil : "chat-1", locale: "en") {
                    switch token {
                    case let .token(part): heard += "[\(part)]"
                    case let .done(conversation, message): done = "\(conversation ?? "-") \(message ?? "-")"
                    }
                }
                say(heard, done)
            } catch { say(heard, done, told(error)) }
        }
    }

    let reads = Turns(
        (200, #"{"data":{"reportDate":"2026-12-01","rows":[{"analyte":"Ferritin","value":21.5,"valueText":" ","unit":" µg/L ","referenceLow":30,"takenAt":"2026-12-01","confidence":{"analyte":0.9,"value":0.5},"duplicateOf":"lab-1"},{"value":3},7,{"analyte":"Transferrin","value":"high","valueText":"negative"}],"truncated":{"pages":[3]},"unreadPages":[4],"stoppedBy":"budget","pageCoverage":{"read":2,"total":4},"rowsCapped":{"kept":1,"found":9}},"error":null}"#),
        accepted("run-6"), accepted("run-7"), accepted("run-8")
    )
    let sixth = Turns(
        (200, #"{"data":{"id":"run-6","status":"RUNNING","retryAfterMs":100},"error":null}"#),
        (200, #"{"data":{"id":"run-6","status":"SUCCEEDED","result":{"rows":[{"analyte":"Iron","value":70}],"stoppedBy":"later"}},"error":null}"#)
    )
    await flow("body.reports", answers: { method, path in
        switch (method, path) {
        case ("GET", "/api/labs/ocr/capability"): sent(#"{"available":true,"mode":"vision","pdfSupported":true}"#)
        case ("POST", "/api/labs/ocr/extract"): reads.next()
        case (_, "/api/ai-runs/run-6"): sixth.next()
        case (_, "/api/ai-runs/run-7"): sent(#"{"id":"run-7","status":"FAILED","error":{"code":"labs.ocr.budgetExceeded","status":429}}"#)
        case (_, "/api/ai-runs/run-8"): sent(#"{"id":"run-8","status":"FAILED","error":{"code":"rate","status":429}}"#)
        case ("POST", "/api/labs/ocr/commit"): sent(#"{"inserted":[{"id":"lab-9"},{}],"skipped":[{"analyte":"Iron","reason":"DUPLICATE"},{"analyte":"Zinc"}]}"#)
        default: nil
        }
    }) { w in
        let repo = LabsOCRRepository(api: w.api, consent: agreed)
        let capability = await repo.capability()
        say(capability?.mode?.rawValue ?? "-", capability?.offersServerRead ?? false, capability?.pdfSupported ?? false)
        let read = try await repo.extract(.text("Ferritin 21,5 µg/L"))
        for row in read.rows {
            say(row.analyte, row.value ?? -1, row.valueText ?? "-", row.unit ?? "-", row.referenceLow ?? -1, row.takenAt ?? "-", row.confidence?.isWeak ?? false, row.duplicateOf ?? "-")
        }
        say(read.reportDate ?? "-", read.truncatedPages ?? [], read.unreadPages, read.stoppedBy?.rawValue ?? "-", read.pageCoverage?.read ?? -1, read.rowsCapped?.found ?? -1)
        let picture = try await repo.extract(.jpeg(Data("JPEG".utf8))) { say("status", $0.rawValue) }
        say(picture.rows.first?.analyte ?? "-", picture.stoppedBy?.rawValue ?? "-")
        for _ in 0 ..< 2 { await attempt { _ = try await repo.extract(.pdf(Data("%PDF-1.4".utf8))) } }
        await attempt { _ = try await repo.extract(.jpeg(Data(count: LabsOCRRepository.maxUploadBytes + 1))) }
        await attempt { _ = try await LabsOCRRepository(api: w.api, consent: .denied).extract(.text("Ferritin")) }
        let row = LabsOCRCommitRequest.Row(
            analyte: "Ferritin", value: 21.5, valueText: nil, unit: "µg/L", referenceLow: 30, referenceHigh: nil, referenceText: nil,
            takenAt: "2026-12-01", biomarkerId: "bio-1"
        )
        let result = try await repo.commit(LabsOCRCommitRequest(rows: [row]), idempotencyKey: key)
        say(result.insertedCount, result.skipped.map { "\($0.analyte):\($0.reason)" }.joined(separator: ","))
    }
}
