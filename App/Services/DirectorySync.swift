import Foundation
import MeowerCore

/// Reads the extension list from companion/meower-directory.php on the phone system.
enum DirectorySync {
    enum Failure: String, Error {
        case address, token, notFound, certificate, unreachable, response
    }

    /// Sends a request to one of the Meower scripts and explains what went wrong.
    static func send(_ request: URLRequest) async throws(Failure) -> Data {
        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await URLSession.shared.data(for: request, delegate: NoRedirects())
        } catch let error as URLError {
            switch error.code {
            case .serverCertificateUntrusted, .serverCertificateHasBadDate, .serverCertificateHasUnknownRoot,
                 .serverCertificateNotYetValid, .secureConnectionFailed:
                throw .certificate
            default:
                throw .unreachable
            }
        } catch {
            throw .unreachable
        }

        switch (response as? HTTPURLResponse)?.statusCode {
        case 200: break
        case 401, 403: throw .token
        case 404: throw .notFound
        default: throw .response
        }
        return data
    }

    static func fetch(address: String, token: String) async throws(Failure) -> [DirectoryPayload.User] {
        guard let url = DirectoryAddress.url(from: address) else { throw .address }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.setValue(token, forHTTPHeaderField: "X-Meower-Token")

        let data = try await send(request)
        guard data.count < 2_000_000,
              let payload = try? JSONDecoder().decode(DirectoryPayload.self, from: data),
              payload.version == 1
        else { throw .response }
        return payload.users
    }
}

/// A redirect would carry the token to wherever the server points.
private final class NoRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest
    ) async -> URLRequest? {
        nil
    }
}
