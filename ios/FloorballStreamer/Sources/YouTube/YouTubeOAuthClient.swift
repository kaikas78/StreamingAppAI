import Foundation
import AuthenticationServices
import CryptoKit
import UIKit

enum YouTubeOAuthError: LocalizedError {
    case userCancelled
    case noAuthCode
    case sessionFailed(String)

    var errorDescription: String? {
        switch self {
        case .userCancelled: return "Sign-in was cancelled."
        case .noAuthCode: return "No authorization code was returned."
        case .sessionFailed(let message): return message
        }
    }
}

/// Google OAuth2 PKCE flow + YouTube Data API token exchange/refresh.
/// Mirrors `YouTubeApiAdapter`'s auth-URL/token methods and
/// `OAuthStateManager`'s verifier/challenge generation, but the browser
/// step itself is a genuinely different mechanism from Android's: this
/// uses `ASWebAuthenticationSession` (a system-provided, sandboxed browser
/// sheet with automatic redirect capture) instead of Android's
/// custom-URL-scheme Activity intent + `OAuthStateManager` singleton — a
/// platform-appropriate replacement, not a straight port. The custom URL
/// scheme still has to be registered (see `Info.plist`/`project.yml`), but
/// `ASWebAuthenticationSession` itself catches the redirect without the
/// app needing its own `onNewIntent`-equivalent handling.
final class YouTubeOAuthClient: NSObject {
    static let redirectScheme = "com.example.salibandystreamingapp.ios"
    static let redirectURI = "\(redirectScheme):/oauth2callback"
    private static let authBase = "https://accounts.google.com/o/oauth2/v2/auth"
    private static let tokenURL = URL(string: "https://oauth2.googleapis.com/token")!
    private static let scope = "https://www.googleapis.com/auth/youtube"

    private let session: URLSession
    private var authSession: ASWebAuthenticationSession?

    init(session: URLSession = .shared) {
        self.session = session
    }

    // MARK: - PKCE (mirrors OAuthStateManager.kt)

    /// 32 random bytes, base64url-no-padding encoded — matches Android's
    /// `SecureRandom` + `Base64.URL_SAFE or NO_PADDING or NO_WRAP`.
    func generateCodeVerifier() -> String {
        var bytes = [UInt8](repeating: 0, count: 32)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        return base64URLEncode(Data(bytes))
    }

    /// SHA-256 of the verifier, same encoding — matches Android's
    /// `MessageDigest.getInstance("SHA-256")` + the same base64url encoding.
    func buildCodeChallenge(verifier: String) -> String {
        let digest = SHA256.hash(data: Data(verifier.utf8))
        return base64URLEncode(Data(digest))
    }

    private func base64URLEncode(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    private func buildAuthURL(clientId: String, codeChallenge: String) -> URL {
        var components = URLComponents(string: Self.authBase)!
        components.queryItems = [
            URLQueryItem(name: "client_id", value: clientId),
            URLQueryItem(name: "redirect_uri", value: Self.redirectURI),
            URLQueryItem(name: "response_type", value: "code"),
            URLQueryItem(name: "scope", value: Self.scope),
            URLQueryItem(name: "code_challenge", value: codeChallenge),
            URLQueryItem(name: "code_challenge_method", value: "S256"),
            URLQueryItem(name: "access_type", value: "offline"),
            // Always show consent so refresh_token is returned, matching Android.
            URLQueryItem(name: "prompt", value: "consent"),
        ]
        return components.url!
    }

    // MARK: - Full flow

    /// Runs the whole PKCE flow: generates the verifier/challenge, presents
    /// the system auth sheet, and exchanges the returned code for tokens.
    /// Must be called from the main actor/thread (`ASWebAuthenticationSession`
    /// requirement).
    @MainActor
    func signIn(clientId: String) async throws -> (accessToken: String, refreshToken: String) {
        let verifier = generateCodeVerifier()
        let challenge = buildCodeChallenge(verifier: verifier)
        let authURL = buildAuthURL(clientId: clientId, codeChallenge: challenge)

        let code = try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<String, Error>) in
            let session = ASWebAuthenticationSession(url: authURL, callbackURLScheme: Self.redirectScheme) { callbackURL, error in
                if let error {
                    if case ASWebAuthenticationSessionError.canceledLogin = error {
                        continuation.resume(throwing: YouTubeOAuthError.userCancelled)
                    } else {
                        continuation.resume(throwing: YouTubeOAuthError.sessionFailed(error.localizedDescription))
                    }
                    return
                }
                guard let callbackURL,
                      let code = URLComponents(url: callbackURL, resolvingAgainstBaseURL: false)?
                        .queryItems?.first(where: { $0.name == "code" })?.value else {
                    continuation.resume(throwing: YouTubeOAuthError.noAuthCode)
                    return
                }
                continuation.resume(returning: code)
            }
            session.presentationContextProvider = self
            session.prefersEphemeralWebBrowserSession = false
            self.authSession = session
            session.start()
        }

        return try await exchangeCodeForTokens(code: code, codeVerifier: verifier, clientId: clientId)
    }

    // MARK: - Token exchange (mirrors YouTubeApiAdapter.kt)

    func exchangeCodeForTokens(code: String, codeVerifier: String, clientId: String) async throws -> (accessToken: String, refreshToken: String) {
        let body: [String: String] = [
            "code": code,
            "code_verifier": codeVerifier,
            "redirect_uri": Self.redirectURI,
            "client_id": clientId,
            "grant_type": "authorization_code",
        ]
        let response: TokenResponseDto = try await postForm(body)
        return (response.accessToken, response.refreshToken)
    }

    func refreshAccessToken(refreshToken: String, clientId: String) async throws -> String {
        let body: [String: String] = [
            "refresh_token": refreshToken,
            "client_id": clientId,
            "grant_type": "refresh_token",
        ]
        let response: TokenResponseDto = try await postForm(body)
        return response.accessToken
    }

    private func postForm<T: Decodable>(_ fields: [String: String]) async throws -> T {
        var request = URLRequest(url: Self.tokenURL)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        let bodyString = fields.map { key, value in
            "\(key)=\(value.addingPercentEncoding(withAllowedCharacters: .urlQueryValueAllowed) ?? value)"
        }.joined(separator: "&")
        request.httpBody = bodyString.data(using: .utf8)

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            let body = String(data: data, encoding: .utf8) ?? ""
            throw YouTubeOAuthError.sessionFailed("Token endpoint error: \(body)")
        }
        return try JSONDecoder().decode(T.self, from: data)
    }
}

extension YouTubeOAuthClient: ASWebAuthenticationPresentationContextProviding {
    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        // Best-effort lookup of the key window — matches the common
        // ASWebAuthenticationSession pattern for a single-window SwiftUI
        // app. Revisit if the app ever supports multiple scenes/windows.
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap { $0.windows }
            .first { $0.isKeyWindow } ?? ASPresentationAnchor()
    }
}

private extension CharacterSet {
    /// `application/x-www-form-urlencoded` needs `+`/`&`/`=` escaped beyond
    /// what `.urlQueryAllowed` does by default.
    static let urlQueryValueAllowed: CharacterSet = {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        return allowed
    }()
}
