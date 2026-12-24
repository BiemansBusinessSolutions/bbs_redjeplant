import Foundation
import Synchronization
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Requests to the site. Nothing about the user or the device goes along.
public final class Site: Sendable {
    public static let url = "https://redjeplant.nl"

    public struct Answer: Sendable {
        public let status: Int
        public let body: Data
    }

    /// No answer, or one that is larger than it may be.
    public struct Unreachable: Error {
        public init() {}
    }

    /// What does the requests; a test has its own.
    public typealias Send = @Sendable (_ request: URLRequest, _ maxBytes: Int) async throws -> Answer

    private let session: URLSession
    private let answers = Answers()

    public init() {
        let config = URLSessionConfiguration.ephemeral
        config.httpCookieStorage = nil
        config.httpShouldSetCookies = false
        config.urlCache = nil
        config.timeoutIntervalForRequest = 15
        // The defaults name the app's build, the system's version and the languages of the phone.
        config.httpAdditionalHeaders = ["User-Agent": "redjeplant-ios", "Accept-Language": "*"]
        session = URLSession(configuration: config, delegate: answers, delegateQueue: nil)
    }

    public func send(_ request: URLRequest, maxBytes: Int) async throws -> Answer {
        let task = session.dataTask(with: request)
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                answers.expect(task, maxBytes, continuation)
                task.resume()
            }
        } onCancel: {
            task.cancel()
        }
    }

    /// Collects the answers, so that one that is too large stops on the way. Redirects are not followed.
    private final class Answers: NSObject, URLSessionDataDelegate {
        private struct Pending {
            let maxBytes: Int
            let continuation: CheckedContinuation<Answer, any Error>
            var body = Data()
        }

        private let pending = Mutex<[Int: Pending]>([:])

        func expect(_ task: URLSessionTask, _ maxBytes: Int, _ continuation: CheckedContinuation<Answer, any Error>) {
            pending.withLock { $0[task.taskIdentifier] = Pending(maxBytes: maxBytes, continuation: continuation) }
        }

        func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
            let fits = pending.withLock { all in
                guard var one = all[dataTask.taskIdentifier], one.body.count + data.count <= one.maxBytes else { return false }
                // Taken out while it grows, so that it is not copied for every piece.
                all[dataTask.taskIdentifier] = nil
                one.body.append(data)
                all[dataTask.taskIdentifier] = one
                return true
            }
            if !fits { dataTask.cancel() }
        }

        func urlSession(
            _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
            completionHandler: @escaping @Sendable (URLRequest?) -> Void,
        ) { completionHandler(nil) }

        func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: (any Error)?) {
            guard let one = pending.withLock({ $0.removeValue(forKey: task.taskIdentifier) }) else { return }
            if error == nil, let response = task.response as? HTTPURLResponse {
                one.continuation.resume(returning: Answer(status: response.statusCode, body: one.body))
            } else {
                one.continuation.resume(throwing: Unreachable())
            }
        }
    }
}
