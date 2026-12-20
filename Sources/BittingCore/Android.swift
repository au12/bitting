import Foundation

public enum Keytool {
    /// Where keytool usually is on a Mac, best first. `/usr/bin/keytool` is last because without a JDK it's a stub
    /// that pops up "install Java". `javaHome` is what `/usr/libexec/java_home` printed, if anything.
    public static func candidatePaths(javaHome: String?) -> [String] {
        var paths: [String] = []
        if let h = javaHome?.trimmingCharacters(in: .whitespacesAndNewlines), !h.isEmpty { paths.append("\(h)/bin/keytool") }
        paths += [
            "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/keytool",
            "/opt/homebrew/opt/openjdk/bin/keytool",
            "/usr/local/opt/openjdk/bin/keytool",
            "/usr/bin/keytool",
        ]
        return paths
    }

    static let storePassEnv = "BITTING_STOREPASS"
    static let keyPassEnv = "BITTING_KEYPASS"

    public struct NewKey: Equatable, Sendable {
        public var output: URL
        public var alias: String
        public var password: String
        public var commonName: String
        public var organization: String
        public var validityDays: Int

        public init(output: URL, alias: String, password: String, commonName: String, organization: String, validityDays: Int = 10_000) {
            self.output = output
            self.alias = alias
            self.password = password
            self.commonName = commonName
            self.organization = organization
            self.validityDays = validityDays
        }

        /// A distinguished name for the certificate. Commas, plus signs and the like are escaped as RFC 2253 asks.
        public var distinguishedName: String {
            var parts = ["CN=\(Keytool.escapeDN(commonName.isEmpty ? alias : commonName))"]
            if !organization.isEmpty { parts.append("O=\(Keytool.escapeDN(organization))") }
            return parts.joined(separator: ", ")
        }
    }

    /// A PKCS12 keystore (keytool's default since Java 9 and what Android Gradle expects). PKCS12 has one password
    /// for the store and the key, so both get the same value. Passwords go in through the environment.
    public static func generate(_ key: NewKey) -> Command {
        Command(arguments: [
            "-J-Duser.language=en",
            "-genkeypair", "-noprompt",
            "-keystore", key.output.path,
            "-storetype", "PKCS12",
            "-keyalg", "RSA", "-keysize", "4096", "-sigalg", "SHA256withRSA",
            "-validity", String(key.validityDays),
            "-alias", key.alias,
            "-dname", key.distinguishedName,
            "-storepass:env", storePassEnv,
            "-keypass:env", keyPassEnv,
        ], environment: [storePassEnv: key.password, keyPassEnv: key.password])
    }

    /// Lists a keystore's entries, which also proves the password is right.
    public static func list(keystore: URL, password: String) -> Command {
        Command(arguments: ["-J-Duser.language=en", "-list", "-keystore", keystore.path, "-storepass:env", storePassEnv],
                environment: [storePassEnv: password])
    }

    /// Pulls the aliases of key entries out of `keytool -list`: lines like "upload, Dec 19, 2026, PrivateKeyEntry,".
    public static func parseAliases(_ output: String) -> [String] {
        output.split(whereSeparator: \.isNewline).compactMap { line in
            guard line.contains("PrivateKeyEntry") else { return nil }
            // The date itself contains a comma, so take everything before the first ", <Month>".
            let text = String(line)
            if let r = text.range(of: #",\s+[A-Z][a-z]{2}\s+\d{1,2},\s+\d{4},"#, options: .regularExpression) {
                return String(text[..<r.lowerBound])
            }
            return text.split(separator: ",").first.map { String($0).trimmingCharacters(in: .whitespaces) }
        }
    }

    public struct NotesFields: Equatable, Sendable {
        public let alias: String
        public let storePassword: String
        public let keyPassword: String
    }

    /// Reads a notes file back (this app's or the Android app's; they're the same format). Nil unless it has at
    /// least an alias and a store password.
    public static func parseNotes(_ text: String) -> NotesFields? {
        var fields: [String: String] = [:]
        for raw in text.split(whereSeparator: \.isNewline) {
            let line = String(raw)
            for label in ["Key alias", "Store password", "Key password"] {
                let prefix = label + ":"
                let trimmed = line.trimmingCharacters(in: .whitespaces)
                if trimmed.hasPrefix(prefix), fields[label] == nil {
                    fields[label] = String(trimmed.dropFirst(prefix.count)).trimmingCharacters(in: .whitespaces)
                }
            }
        }
        guard let alias = fields["Key alias"], !alias.isEmpty, let store = fields["Store password"], !store.isEmpty else { return nil }
        let key = fields["Key password"].flatMap { $0.isEmpty ? nil : $0 } ?? store
        return NotesFields(alias: alias, storePassword: store, keyPassword: key)
    }

    /// The notes file kept next to a keystore: Siphon-release.jks → Siphon-release.txt.
    public static func notesFileName(for keystoreFile: String) -> String {
        ((keystoreFile as NSString).deletingPathExtension) + ".txt"
    }

    static func escapeDN(_ s: String) -> String {
        var out = ""
        for (i, c) in s.enumerated() {
            if ",+\"\\<>;=".contains(c) || (i == 0 && (c == "#" || c == " ")) { out.append("\\") }
            out.append(c)
        }
        return out
    }

    /// Lower-case letters and digits only, so it's a safe Gradle and shell value: "Siphon" → "siphon".
    public static func defaultAlias(for repo: String) -> String {
        let a = Repo.shortName(repo).lowercased().filter { $0.isLetter || $0.isNumber }
        return a.isEmpty ? "release" : a
    }

    public static func defaultFileName(for repo: String) -> String {
        "\(Repo.shortName(repo))-release.jks"
    }

    /// The notes saved next to a new keystore. Losing the keystore or its password means no update to the app
    /// can ever be installed over an existing copy again, so this says so.
    public static func notes(repo: String, keystoreFile: String, alias: String, password: String, created: Date) -> String {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withFullDate]
        return """
        Android release keystore for \(repo)
        Created by Bitting on \(f.string(from: created))

        File:            \(keystoreFile)
        Key alias:       \(alias)
        Store password:  \(password)
        Key password:    \(password)

        GitHub secrets:
          ANDROID_KEYSTORE_BASE64    base64 of \(keystoreFile)
          ANDROID_KEYSTORE_PASSWORD  the store password
          ANDROID_KEY_ALIAS          \(alias)
          ANDROID_KEY_PASSWORD       the key password

        Keep this file and the keystore together, somewhere backed up and private.
        Every future update of the app must be signed with this exact key. If it is lost,
        installed copies can't be updated; people would have to uninstall and reinstall.

        """
    }
}

public enum Password {
    static let alphabet = Array("ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789")

    /// Letters and digits only (no look-alikes), so it survives Gradle properties, YAML and shells untouched.
    /// 28 characters from 57 is about 163 bits.
    public static func generate(length: Int = 28) -> String {
        var rng = SystemRandomNumberGenerator()
        return String((0..<length).map { _ in alphabet.randomElement(using: &rng)! })
    }
}
