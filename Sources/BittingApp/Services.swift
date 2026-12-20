import AppKit
import BittingCore
import Foundation
import Security

/// Finds gh and keytool. Apps opened from Finder don't inherit the shell's PATH, so this looks in the usual
/// Homebrew places and then asks a login shell.
enum Tools {
    static func findGH() -> String? {
        if let p = Runner.firstExecutable(GH.candidatePaths) { return p }
        return loginShellWhich("gh")
    }

    static func findKeytool() -> String? {
        var javaHome: String?
        if let r = try? Runner.run("/usr/libexec/java_home", Command(arguments: []), timeout: 10), r.ok {
            javaHome = r.out.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        // /usr/bin/keytool is only a stub that asks to install Java unless java_home found a JDK.
        let candidates = Keytool.candidatePaths(javaHome: javaHome).filter { $0 != "/usr/bin/keytool" || javaHome != nil }
        if let p = Runner.firstExecutable(candidates) { return p }
        return loginShellWhich("keytool")
    }

    private static func loginShellWhich(_ tool: String) -> String? {
        guard let r = try? Runner.run("/bin/zsh", Command(arguments: ["-lc", "command -v \(tool)"]), timeout: 10), r.ok else { return nil }
        let p = r.out.trimmingCharacters(in: .whitespacesAndNewlines)
        return FileManager.default.isExecutableFile(atPath: p) ? p : nil
    }
}

/// Small wrapper over the login Keychain for Bitting's own items.
enum Keychain {
    static let service = "com.au12.bitting"

    static func get(_ account: String) -> String? {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                kSecAttrAccount as String: account, kSecReturnData as String: true,
                                kSecMatchLimit as String: kSecMatchLimitOne]
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }

    @discardableResult
    static func set(_ account: String, _ value: String?) -> Bool {
        let base: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                   kSecAttrAccount as String: account]
        guard let value, !value.isEmpty else {
            SecItemDelete(base as CFDictionary)
            return true
        }
        let data = Data(value.utf8)
        let status = SecItemUpdate(base as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if status == errSecItemNotFound {
            var add = base
            add[kSecValueData as String] = data
            add[kSecAttrLabel as String] = "Bitting: \(account)"
            return SecItemAdd(add as CFDictionary, nil) == errSecSuccess
        }
        return status == errSecSuccess
    }
}

/// A keystore Bitting made or was given for a repo, remembered in the Keychain so the same key goes up next time.
struct AndroidRecord: Codable, Equatable {
    var path: String
    var alias: String
    var storePassword: String
    var keyPassword: String
    var created: Date?

    static func account(_ repo: String) -> String { "android:\(repo.lowercased())" }

    static func load(repo: String) -> AndroidRecord? {
        guard let s = Keychain.get(account(repo)), let d = s.data(using: .utf8) else { return nil }
        return try? JSONDecoder().decode(AndroidRecord.self, from: d)
    }

    func save(repo: String) {
        guard let d = try? JSONEncoder().encode(self), let s = String(data: d, encoding: .utf8) else { return }
        Keychain.set(Self.account(repo), s)
    }
}

/// Apple's files live in ~/Library/Application Support/Bitting/Credentials (folder 700, files 600), so they're
/// ready for the next repo without picking them again.
enum CredentialStore {
    enum Kind: String, CaseIterable {
        case p8, appP12, installerP12

        var fixedName: String? {
            switch self {
            case .p8: return nil   // keeps Apple's AuthKey_<ID>.p8 name, which carries the key ID
            case .appP12: return "DeveloperID-Application.p12"
            case .installerP12: return "DeveloperID-Installer.p12"
            }
        }

        var label: String {
            switch self {
            case .p8: return "API key (.p8)"
            case .appP12: return "Application (.p12)"
            case .installerP12: return "Installer (.p12)"
            }
        }

        var fileExtension: String { self == .p8 ? "p8" : "p12" }
    }

    static var folder: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return base.appendingPathComponent("Bitting/Credentials", isDirectory: true)
    }

    static func ensureFolder() throws {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true,
                                                attributes: [.posixPermissions: 0o700])
        try FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: folder.path)
    }

    static func current(_ kind: Kind) -> URL? {
        let fm = FileManager.default
        if let name = kind.fixedName {
            let u = folder.appendingPathComponent(name)
            return fm.fileExists(atPath: u.path) ? u : nil
        }
        let items = (try? fm.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.contentModificationDateKey])) ?? []
        return items.filter { $0.pathExtension.lowercased() == "p8" }
            .max { (mod($0) ?? .distantPast) < (mod($1) ?? .distantPast) }
    }

    /// Copies (never moves) the picked file in. Apple lets you download a .p8 only once, so the original stays put.
    static func importFile(_ source: URL, as kind: Kind) throws -> URL {
        try ensureFolder()
        let fm = FileManager.default
        if kind == .p8 {
            for old in (try? fm.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] where old.pathExtension.lowercased() == "p8" {
                try? fm.removeItem(at: old)
            }
        }
        let dest = folder.appendingPathComponent(kind.fixedName ?? source.lastPathComponent)
        if source.standardizedFileURL == dest.standardizedFileURL { return dest }
        let tmp = folder.appendingPathComponent(".import-\(UUID().uuidString)")
        try fm.copyItem(at: source, to: tmp)
        try fm.setAttributes([.posixPermissions: 0o600], ofItemAtPath: tmp.path)
        if fm.fileExists(atPath: dest.path) { try fm.removeItem(at: dest) }
        try fm.moveItem(at: tmp, to: dest)
        return dest
    }

    static func remove(_ kind: Kind) {
        if let u = current(kind) { try? FileManager.default.removeItem(at: u) }
    }

    private static func mod(_ u: URL) -> Date? {
        (try? u.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
    }
}

/// Opens a .p12 in memory only (nothing is added to the Keychain) and reports the certificate's name.
enum P12Inspector {
    enum Outcome: Equatable {
        case ok(String)
        case wrongPassword
        case failed(String)
    }

    static func inspect(_ url: URL, password: String) -> Outcome {
        guard let data = try? Data(contentsOf: url) else { return .failed("Can't read \(url.lastPathComponent).") }
        let options: [String: Any] = [kSecImportExportPassphrase as String: password,
                                      kSecImportToMemoryOnly as String: true]
        var items: CFArray?
        let status = SecPKCS12Import(data as CFData, options as CFDictionary, &items)
        if status == errSecAuthFailed || status == errSecPkcs12VerifyFailure { return .wrongPassword }
        guard status == errSecSuccess, let arr = items as? [[String: Any]], let first = arr.first else {
            let msg = (SecCopyErrorMessageString(status, nil) as String?) ?? "error \(status)"
            return .failed(msg)
        }
        guard let identityRef = first[kSecImportItemIdentity as String] else {
            return .failed("No private key in this .p12. Export the certificate *with* its key from Keychain Access.")
        }
        let identity = identityRef as! SecIdentity
        var cert: SecCertificate?
        SecIdentityCopyCertificate(identity, &cert)
        guard let cert, let name = SecCertificateCopySubjectSummary(cert) as String? else { return .failed("No certificate in this .p12.") }
        return .ok(name)
    }
}

enum Panels {
    @MainActor
    static func chooseFolder(title: String, start: URL?) -> URL? {
        let p = NSOpenPanel()
        p.title = title
        p.canChooseDirectories = true
        p.canChooseFiles = false
        p.canCreateDirectories = true
        p.allowsMultipleSelection = false
        p.prompt = "Choose"
        if let start { p.directoryURL = start }
        return p.runModal() == .OK ? p.url : nil
    }

    @MainActor
    static func chooseFile(title: String, extensions: [String], start: URL? = nil) -> URL? {
        let p = NSOpenPanel()
        p.title = title
        p.canChooseDirectories = false
        p.canChooseFiles = true
        p.allowsMultipleSelection = false
        p.allowedContentTypes = []
        p.allowsOtherFileTypes = true
        p.directoryURL = start ?? FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask).first
        p.delegate = ExtensionFilter.shared(extensions)
        return p.runModal() == .OK ? p.url : nil
    }

    /// Filters by extension so .jks/.keystore/.p8 work without registered file types.
    final class ExtensionFilter: NSObject, NSOpenSavePanelDelegate {
        let exts: Set<String>
        init(_ e: [String]) { exts = Set(e.map { $0.lowercased() }) }
        nonisolated(unsafe) private static var current: ExtensionFilter?
        static func shared(_ e: [String]) -> ExtensionFilter { let f = ExtensionFilter(e); current = f; return f }
        func panel(_ sender: Any, shouldEnable url: URL) -> Bool {
            if (try? url.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) == true { return true }
            return exts.isEmpty || exts.contains(url.pathExtension.lowercased())
        }
    }
}

extension URL {
    /// ~/Keys/Siphon-release.jks rather than /Users/adam/Keys/…
    var tildePath: String { (path as NSString).abbreviatingWithTildeInPath }
}
