import Foundation
@testable import HealthLogCore

/// Answers every request from the world of the iOS UI tests and writes down
/// what was asked. "*" stands for what is random on every run.
final class Recorder: URLProtocol, @unchecked Sendable {
    struct Exchange { let method: String, path: String, query: [[String]], headers: [String: String], body: Any, status: Int, response: Any }
    nonisolated(unsafe) static var exchanges: [Exchange] = []
    nonisolated(unsafe) static var answers: (_ method: String, _ path: String) -> (Int, String)? = { _, _ in nil }
    static let lock = NSLock()

    override class func canInit(with _: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let url = request.url!
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        let method = request.httpMethod ?? "GET"
        let body = request.httpBody ?? request.httpBodyStream.map(Self.read) ?? Data()
        // The same address, but another question.
        let asked = url.path + (items.contains { $0.name == "partOfDay" } ? "?partOfDay" : "")
        var (status, data) = Self.answers(method, asked).map { ($0.0, Data($0.1.utf8)) }
            ?? HermeticFixtures.response(forPath: url.path, method: method, query: items)
        // A page of 400 readings says no more than one of twelve.
        if var page = Self.json(data) as? [String: Any], let rows = page["measurements"] as? [Any], rows.count > 12 {
            page["measurements"] = Array(rows.prefix(12))
            data = try! JSONSerialization.data(withJSONObject: page)
        }
        Self.lock.withLock {
            Self.exchanges.append(Exchange(
                method: method, path: url.path,
                query: items.map { [$0.name, $0.name == "code_challenge" ? "*" : $0.value ?? ""] },
                headers: (request.allHTTPHeaderFields ?? [:])
                    .filter { $0.key != "User-Agent" && $0.key != "Content-Length" }
                    .reduce(into: [:]) { $0[$1.key] = $1.key == "Idempotency-Key" && $1.value != key.raw ? "*" : Self.withoutBoundary($1.value) },
                body: Self.json(body), status: status, response: Self.json(data)
            ))
        }
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": data.starts(with: Data("%PDF".utf8)) ? "application/pdf" : "application/json"])!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: data)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}

    static func json(_ data: Data) -> Any {
        data.isEmpty ? NSNull() : (try? JSONSerialization.jsonObject(with: data, options: .fragmentsAllowed)) ?? withoutBoundary(String(decoding: data, as: UTF8.self))
    }

    /// The line between the parts of an upload.
    static func withoutBoundary(_ text: String) -> String {
        text.replacingOccurrences(of: "(HLDocBoundary|HLLabReport)-[0-9A-F-]{36}", with: "$1-*", options: .regularExpression)
    }

    static func read(_ stream: InputStream) -> Data {
        stream.open(); defer { stream.close() }
        var out = Data(); var buffer = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable { let n = stream.read(&buffer, maxLength: buffer.count); if n <= 0 { break }; out.append(buffer, count: n) }
        return out
    }
}

final class MemoryKeychain: KeychainStoring, @unchecked Sendable {
    private var store: [String: Data] = [:]
    private let lock = NSLock()
    func setString(_ value: String, forKey key: String) throws { try setData(Data(value.utf8), forKey: key) }
    func getString(forKey key: String) -> String? { getData(forKey: key).map { String(decoding: $0, as: UTF8.self) } }
    func setData(_ data: Data, forKey key: String) throws { lock.withLock { store[key] = data } }
    func getData(forKey key: String) -> Data? { lock.withLock { store[key] } }
    func remove(forKey key: String) throws { lock.withLock { _ = store.removeValue(forKey: key) } }
    func removeAll() throws { lock.withLock { store.removeAll() } }
}

struct NoPasskey: PasskeyServiceProtocol {
    @MainActor func register(challenge _: String, rpId _: String, rpName _: String, userID _: String, userName _: String, displayName _: String, anchor _: ASPresentationAnchorProvider) async throws -> PasskeyRegistration { fatalError() }
    @MainActor func assert(challenge _: String, rpId _: String, allowCredentialIDs _: [String], anchor _: ASPresentationAnchorProvider) async throws -> PasskeyAssertion { fatalError() }
}
