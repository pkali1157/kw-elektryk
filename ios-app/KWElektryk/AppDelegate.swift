import UIKit
import WebKit
import LocalAuthentication
import Security

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = WebViewController()
        window.makeKeyAndVisible()
        self.window = window
        return true
    }
}

final class WebViewController: UIViewController, WKNavigationDelegate, WKScriptMessageHandler {
    private let appURL = URL(string: "https://kw-elektryk-rejestr-pracy.pkalinowski027.chatgpt.site")!
    private var webView: WKWebView!

    override func viewDidLoad() {
        super.viewDidLoad()
        let controller = WKUserContentController()
        controller.add(self, name: "biometric")
        if let path = Bundle.main.path(forResource: "native-biometric", ofType: "js"),
           let source = try? String(contentsOfFile: path, encoding: .utf8) {
            controller.addUserScript(WKUserScript(source: source, injectionTime: .atDocumentEnd, forMainFrameOnly: true))
        }
        let configuration = WKWebViewConfiguration()
        configuration.userContentController = controller
        configuration.websiteDataStore = .default()
        webView = WKWebView(frame: .zero, configuration: configuration)
        webView.navigationDelegate = self
        webView.allowsBackForwardNavigationGestures = true
        view = webView
        webView.load(URLRequest(url: appURL))
    }

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let url = action.request.url else { decisionHandler(.cancel); return }
        if url.host == appURL.host { decisionHandler(.allow) }
        else { UIApplication.shared.open(url); decisionHandler(.cancel) }
    }

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard message.name == "biometric", let body = message.body as? [String: Any], let action = body["action"] as? String else { return }
        let userId = body["userId"] as? String ?? ""
        switch action {
        case "enable": authenticate(action: action, userId: userId, token: body["token"] as? String ?? "")
        case "login": authenticate(action: action, userId: userId, token: nil)
        case "disable": KeychainStore.delete(userId)
        case "status":
            let users = body["users"] as? [String] ?? []
            let enabled = users.filter { KeychainStore.read($0) != nil }
            callback("status", success: true, payload: enabled)
        default: break
        }
    }

    private func authenticate(action: String, userId: String, token: String?) {
        let context = LAContext()
        var error: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &error) else {
            callback(action, success: false, payload: error?.localizedDescription ?? "Skonfiguruj Face ID, Touch ID lub kod telefonu."); return
        }
        context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Zaloguj się do KW Elektryk") { [weak self] success, authError in
            DispatchQueue.main.async {
                guard success else { self?.callback(action, success: false, payload: authError?.localizedDescription ?? "Nie potwierdzono tożsamości."); return }
                if action == "enable" {
                    guard let token, !token.isEmpty, KeychainStore.save(userId, value: token) else {
                        self?.callback(action, success: false, payload: "Nie udało się zabezpieczyć sesji."); return
                    }
                    self?.callback(action, success: true, payload: "")
                } else {
                    self?.callback(action, success: true, payload: KeychainStore.read(userId) ?? "")
                }
            }
        }
    }

    private func callback(_ action: String, success: Bool, payload: Any) {
        let object: [String: Any] = ["action": action, "success": success, "payload": payload]
        guard let data = try? JSONSerialization.data(withJSONObject: object), let json = String(data: data, encoding: .utf8) else { return }
        webView.evaluateJavaScript("window.kwIOSBiometricResult(\(json))")
    }
}

enum KeychainStore {
    static func save(_ key: String, value: String) -> Bool {
        delete(key)
        let data = Data(value.utf8)
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "KW-Elektryk", kSecAttrAccount as String: key, kSecValueData as String: data, kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
        return SecItemAdd(query as CFDictionary, nil) == errSecSuccess
    }
    static func read(_ key: String) -> String? {
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "KW-Elektryk", kSecAttrAccount as String: key, kSecReturnData as String: true, kSecMatchLimit as String: kSecMatchLimitOne]
        var result: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess, let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }
    static func delete(_ key: String) {
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "KW-Elektryk", kSecAttrAccount as String: key]
        SecItemDelete(query as CFDictionary)
    }
}
