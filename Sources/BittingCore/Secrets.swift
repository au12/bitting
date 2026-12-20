import Foundation

/// The three sets of secrets Bitting can add to a repo. The names match the ones the au12 workflows read
/// (Siphon, Tidepool, Tearoff), so a repo built from those workflows needs nothing renamed.
public enum SecretGroup: String, CaseIterable, Codable, Sendable {
    case android
    case appStoreConnect
    case developerID

    public var title: String {
        switch self {
        case .android: return "Android"
        case .appStoreConnect: return "App Store Connect"
        case .developerID: return "Mac Developer ID"
        }
    }

    public var subtitle: String {
        switch self {
        case .android: return "Signs release APKs so an update installs over the last one."
        case .appStoreConnect: return "Uploads iPhone and iPad builds to TestFlight, and notarizes Mac builds."
        case .developerID: return "Signs Mac apps and installers that other people download."
        }
    }
}

public struct SecretSpec: Hashable, Sendable {
    public let name: String
    public let group: SecretGroup
    /// What the value is, in a few words, for the review list.
    public let summary: String
    /// True when the value is a file uploaded as base64.
    public let isFile: Bool
}

public enum SecretCatalog {
    public static let androidKeystore = SecretSpec(name: "ANDROID_KEYSTORE_BASE64", group: .android, summary: "Release keystore (.jks), base64", isFile: true)
    public static let androidStorePassword = SecretSpec(name: "ANDROID_KEYSTORE_PASSWORD", group: .android, summary: "Keystore password", isFile: false)
    public static let androidAlias = SecretSpec(name: "ANDROID_KEY_ALIAS", group: .android, summary: "Key alias", isFile: false)
    public static let androidKeyPassword = SecretSpec(name: "ANDROID_KEY_PASSWORD", group: .android, summary: "Key password", isFile: false)

    public static let appleTeamID = SecretSpec(name: "APPLE_TEAM_ID", group: .appStoreConnect, summary: "Team ID", isFile: false)
    public static let appleKeyID = SecretSpec(name: "APPLE_API_KEY_ID", group: .appStoreConnect, summary: "API key ID", isFile: false)
    public static let appleIssuerID = SecretSpec(name: "APPLE_API_ISSUER_ID", group: .appStoreConnect, summary: "Issuer ID", isFile: false)
    public static let appleKeyP8 = SecretSpec(name: "APPLE_API_KEY_P8", group: .appStoreConnect, summary: "API key (.p8), base64", isFile: true)

    public static let devIDApp = SecretSpec(name: "DEVELOPER_ID_APP_P12", group: .developerID, summary: "Developer ID Application (.p12), base64", isFile: true)
    public static let devIDInstaller = SecretSpec(name: "DEVELOPER_ID_INSTALLER_P12", group: .developerID, summary: "Developer ID Installer (.p12), base64", isFile: true)
    public static let devIDPassword = SecretSpec(name: "DEVELOPER_ID_P12_PASSWORD", group: .developerID, summary: ".p12 password", isFile: false)

    public static let all: [SecretSpec] = [
        androidKeystore, androidStorePassword, androidAlias, androidKeyPassword,
        appleTeamID, appleKeyID, appleIssuerID, appleKeyP8,
        devIDApp, devIDInstaller, devIDPassword,
    ]

    public static func specs(in group: SecretGroup) -> [SecretSpec] { all.filter { $0.group == group } }
}

/// Where a secret's value comes from. Text goes up as is; a file goes up base64-encoded on one line,
/// which is what `base64 --decode` in the workflows expects.
public enum SecretValue: Equatable, Sendable {
    case text(String)
    case file(URL)

    public func payload() throws -> Data {
        switch self {
        case .text(let s):
            return Data(s.utf8)
        case .file(let url):
            let data = try Data(contentsOf: url)
            guard !data.isEmpty else { throw BittingError.emptyFile(url.lastPathComponent) }
            return Data(data.base64EncodedString().utf8)
        }
    }

    public var isEmpty: Bool {
        if case .text(let s) = self { return s.isEmpty }
        return false
    }
}

public struct PlannedSecret: Equatable, Sendable {
    public let spec: SecretSpec
    public let value: SecretValue
    /// When GitHub last saw this secret, if the repo already has it.
    public let existingUpdatedAt: Date?

    public init(spec: SecretSpec, value: SecretValue, existingUpdatedAt: Date?) {
        self.spec = spec
        self.value = value
        self.existingUpdatedAt = existingUpdatedAt
    }

    public var replacesExisting: Bool { existingUpdatedAt != nil }
}

public enum BittingError: LocalizedError, Equatable {
    case emptyFile(String)
    case invalidRepo(String)
    case ghNotFound
    case keytoolNotFound
    case commandFailed(String)

    public var errorDescription: String? {
        switch self {
        case .emptyFile(let n): return "\(n) is empty."
        case .invalidRepo(let r): return "“\(r)” isn't a repo. Use owner/name, like au12/Siphon."
        case .ghNotFound: return "GitHub CLI (gh) isn't installed. Install it with: brew install gh"
        case .keytoolNotFound: return "keytool wasn't found. Install Android Studio or a JDK (brew install openjdk)."
        case .commandFailed(let m): return m
        }
    }
}
