import Foundation

/// A command to run: an executable, its arguments, extra environment and what goes to its standard input.
/// Secret values only ever travel through `stdin` or `environment`, never the arguments, so they don't show
/// up in `ps` or a crash log.
public struct Command: Equatable, Sendable {
    public var arguments: [String]
    public var environment: [String: String]
    public var stdin: Data?

    public init(arguments: [String], environment: [String: String] = [:], stdin: Data? = nil) {
        self.arguments = arguments
        self.environment = environment
        self.stdin = stdin
    }
}

public enum Repo {
    private static let part = "[A-Za-z0-9_.-]+"

    /// Turns what someone typed or pasted into owner/name: accepts `owner/name`, a github.com URL
    /// (with or without `.git`, `www.` or a trailing path), or `git@github.com:owner/name.git`.
    public static func normalize(_ input: String) throws -> String {
        var s = input.trimmingCharacters(in: .whitespacesAndNewlines)
        for prefix in ["git@github.com:", "ssh://git@github.com/", "https://", "http://"] where s.lowercased().hasPrefix(prefix) {
            s = String(s.dropFirst(prefix.count))
        }
        for host in ["www.github.com/", "github.com/"] where s.lowercased().hasPrefix(host) {
            s = String(s.dropFirst(host.count))
        }
        let pieces = s.split(separator: "/", omittingEmptySubsequences: true).map(String.init)
        guard pieces.count >= 2 else { throw BittingError.invalidRepo(input) }
        var name = pieces[1]
        if name.lowercased().hasSuffix(".git") { name = String(name.dropLast(4)) }
        let result = "\(pieces[0])/\(name)"
        guard result.range(of: "^\(part)/\(part)$", options: .regularExpression) != nil,
              pieces[0] != ".", pieces[0] != "..", name != ".", name != ".." else {
            throw BittingError.invalidRepo(input)
        }
        return result
    }

    /// The part after the slash, for default file names and aliases: "au12/Siphon" → "Siphon".
    public static func shortName(_ repo: String) -> String {
        repo.split(separator: "/").last.map(String.init) ?? repo
    }
}

public enum GH {
    /// Where gh usually lives. Apps opened from Finder don't get the shell's PATH, so look here first.
    public static let candidatePaths = ["/opt/homebrew/bin/gh", "/usr/local/bin/gh", "/usr/bin/gh", "/run/current-system/sw/bin/gh"]

    public static let extraPATH = "/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin"

    public static func authStatus() -> Command {
        Command(arguments: ["auth", "status", "--hostname", "github.com"])
    }

    public static func currentUser() -> Command {
        Command(arguments: ["api", "user", "--jq", ".login"])
    }

    public static func listRepos(limit: Int = 300) -> Command {
        Command(arguments: ["repo", "list", "--limit", String(limit), "--json", "nameWithOwner,pushedAt", "--no-archived"])
    }

    /// Succeeds with the repo's full name; fails with "HTTP 404" when it doesn't exist or can't be seen.
    public static func viewRepo(_ repo: String) -> Command {
        Command(arguments: ["api", "repos/\(repo)", "--jq", ".full_name"])
    }

    public static func listOrgs() -> Command {
        Command(arguments: ["api", "user/orgs", "--jq", ".[].login"])
    }

    /// An empty repo (no README, licence or .gitignore). gh needs the visibility spelled out when nobody's at a prompt.
    public static func createRepo(_ repo: String, private isPrivate: Bool) -> Command {
        Command(arguments: ["repo", "create", repo, isPrivate ? "--private" : "--public"])
    }

    /// True when a failed gh call means "not found" rather than another problem.
    public static func isNotFound(_ message: String) -> Bool {
        message.contains("HTTP 404") || message.contains("Not Found") || message.contains("Could not resolve to a Repository")
    }

    public static func listSecrets(repo: String) -> Command {
        Command(arguments: ["secret", "list", "--repo", repo, "--app", "actions", "--json", "name,updatedAt"])
    }

    /// `gh secret set` reads the value from standard input when no --body is given.
    public static func setSecret(name: String, repo: String, payload: Data) -> Command {
        Command(arguments: ["secret", "set", name, "--repo", repo, "--app", "actions"], stdin: payload)
    }

    public struct RemoteSecret: Equatable, Sendable {
        public let name: String
        public let updatedAt: Date?
        public init(name: String, updatedAt: Date?) { self.name = name; self.updatedAt = updatedAt }
    }

    public static func parseSecretList(_ data: Data) throws -> [RemoteSecret] {
        struct Row: Decodable { let name: String; let updatedAt: String? }
        let rows = try JSONDecoder().decode([Row].self, from: data)
        return rows.map { RemoteSecret(name: $0.name, updatedAt: $0.updatedAt.flatMap(parseDate)) }
    }

    public struct RemoteRepo: Equatable, Sendable {
        public let nameWithOwner: String
        public let pushedAt: Date?
        public init(nameWithOwner: String, pushedAt: Date?) { self.nameWithOwner = nameWithOwner; self.pushedAt = pushedAt }
    }

    public static func parseRepoList(_ data: Data) throws -> [RemoteRepo] {
        struct Row: Decodable { let nameWithOwner: String; let pushedAt: String? }
        let rows = try JSONDecoder().decode([Row].self, from: data)
        return rows.map { RemoteRepo(nameWithOwner: $0.nameWithOwner, pushedAt: $0.pushedAt.flatMap(parseDate)) }
            .sorted { ($0.pushedAt ?? .distantPast) > ($1.pushedAt ?? .distantPast) }
    }

    static func parseDate(_ s: String) -> Date? {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let d = f.date(from: s) { return d }
        f.formatOptions = [.withInternetDateTime]
        return f.date(from: s)
    }

    /// Pairs each secret Bitting is about to set with what the repo already has.
    public static func plan(values: [(SecretSpec, SecretValue)], existing: [RemoteSecret]) -> [PlannedSecret] {
        let byName = Dictionary(existing.map { ($0.name, $0) }, uniquingKeysWith: { a, _ in a })
        return values.map { spec, value in
            let e = byName[spec.name]
            return PlannedSecret(spec: spec, value: value, existingUpdatedAt: e.map { $0.updatedAt ?? .distantPast })
        }
    }
}
