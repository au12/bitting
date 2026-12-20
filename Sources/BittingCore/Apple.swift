import Foundation

public enum AppleIDs {
    /// A Team ID is 10 upper-case letters and digits.
    public static func isTeamID(_ s: String) -> Bool {
        s.range(of: "^[A-Z0-9]{10}$", options: .regularExpression) != nil
    }

    /// An App Store Connect API key ID is 10 upper-case letters and digits.
    public static func isKeyID(_ s: String) -> Bool {
        s.range(of: "^[A-Z0-9]{10}$", options: .regularExpression) != nil
    }

    public static func isIssuerID(_ s: String) -> Bool {
        UUID(uuidString: s) != nil
    }

    /// Apple names downloaded keys `AuthKey_<KEYID>.p8`; read the key ID back out of the name.
    public static func keyID(fromFileName name: String) -> String? {
        let base = (name as NSString).deletingPathExtension
        guard base.hasPrefix("AuthKey_") else { return nil }
        let id = String(base.dropFirst("AuthKey_".count))
        return isKeyID(id) ? id : nil
    }

    /// A .p8 key is a PEM private key.
    public static func looksLikeP8(_ data: Data) -> Bool {
        guard let s = String(data: data, encoding: .utf8) else { return false }
        return s.contains("-----BEGIN PRIVATE KEY-----") && s.contains("-----END PRIVATE KEY-----")
    }

    /// Developer ID certificates are named like "Developer ID Application: Jane Doe (ABCDE12345)".
    /// Returns the kind ("Application" or "Installer") and the Team ID in the brackets.
    public static func parseDeveloperIDName(_ name: String) -> (kind: String, teamID: String)? {
        guard let r = name.range(of: #"^Developer ID (Application|Installer): .+ \(([A-Z0-9]{10})\)$"#, options: .regularExpression) else { return nil }
        let s = String(name[r])
        let kind = s.hasPrefix("Developer ID Application") ? "Application" : "Installer"
        let open = s.lastIndex(of: "(")!
        let team = String(s[s.index(after: open)..<s.index(before: s.endIndex)])
        return (kind, team)
    }
}

/// The text file written beside the Apple files in the backup folder: everything needed to set the
/// secrets up again by hand, apart from the .p12 password (which stays in the Keychain).
public enum AppleNotes {
    public static func text(teamID: String, keyID: String, issuerID: String, files: [String], created: Date) -> String {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withFullDate]
        let list = files.isEmpty ? "  (none)" : files.map { "  \($0)" }.joined(separator: "\n")
        return """
        Apple signing files
        Saved by Bitting on \(f.string(from: created))

        Team ID:     \(teamID.isEmpty ? "-" : teamID)
        API key ID:  \(keyID.isEmpty ? "-" : keyID)
        Issuer ID:   \(issuerID.isEmpty ? "-" : issuerID)

        Files:
        \(list)

        The .p12 password is not written here; it is in your login Keychain under "Bitting".
        Apple lets you download an App Store Connect .p8 key only once. Keep this folder private and backed up.

        """
    }
}
