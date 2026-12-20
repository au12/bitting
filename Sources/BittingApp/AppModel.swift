import AppKit
import BittingCore
import Foundation
import Observation

enum AndroidMode: String, CaseIterable, Identifiable {
    case create, existing
    var id: String { rawValue }
}

enum RowState: Equatable {
    case waiting, running, done, failed(String)
}

struct Review: Identifiable {
    let id = UUID()
    let repo: String
    var secrets: [PlannedSecret]
    /// Set when a new keystore is made before the upload.
    var newKeystore: URL?
    var states: [String: RowState] = [:]
    var keystoreState: RowState = .waiting
    var running = false
    var finished = false
    var error: String?

    var failures: Int { states.values.filter { if case .failed = $0 { return true } else { return false } }.count }
}

@MainActor
@Observable
final class AppModel {
    private let defaults = UserDefaults.standard
    let demo: Bool

    // MARK: Tools
    var ghPath: String?
    var ghUser: String?
    var ghProblem: String?
    var checkingTools = true
    var keytoolPath: String?

    // MARK: Repo
    var repoText: String { didSet { if !demo { defaults.set(repoText, forKey: "repo") } } }
    var repos: [String] = []
    var repo: String?
    var remoteSecrets: [GH.RemoteSecret] = []
    var loadingRepo = false
    var repoError: String?
    /// A typed repo that doesn't exist yet but can be created (owner is you or one of your organizations).
    var missingRepo: String?
    var showCreateRepo = false
    var creatingRepo = false
    private var orgs: [String] = []

    // MARK: Groups
    var includeAndroid: Bool { didSet { defaults.set(includeAndroid, forKey: "includeAndroid") } }
    var includeASC: Bool { didSet { defaults.set(includeASC, forKey: "includeASC") } }
    var includeDevID: Bool { didSet { defaults.set(includeDevID, forKey: "includeDevID") } }

    // MARK: Android
    var androidMode: AndroidMode = .create
    var androidFolder: URL? { didSet { if !demo { defaults.set(androidFolder?.path, forKey: "androidFolder") } } }
    var alias = ""
    var androidPassword = Password.generate()
    var showAndroidPassword = false
    var commonName = ""
    var organization: String { didSet { defaults.set(organization, forKey: "organization") } }
    var saveNotes: Bool { didSet { defaults.set(saveNotes, forKey: "saveNotes") } }
    var existingKeystore: URL?
    var existingStorePassword = ""
    var existingKeyPassword = ""
    var existingAlias = ""
    var existingAliases: [String] = []
    var existingCheck: String?
    var existingCheckOK = false
    /// The notes file the alias and passwords were read from, if any.
    var notesUsed: String?
    /// What Bitting remembers for this repo, if it set it up before.
    var record: AndroidRecord?

    // MARK: Apple
    var teamID: String { didSet { defaults.set(teamID, forKey: "teamID") } }
    var keyID: String { didSet { defaults.set(keyID, forKey: "keyID") } }
    var issuerID: String { didSet { defaults.set(issuerID, forKey: "issuerID") } }
    var p8: URL?
    var appP12: URL?
    var installerP12: URL?
    var p12Password: String = "" { didSet { if !demo { Keychain.set("developer-id-p12-password", p12Password) } } }
    var appP12Name: String?
    var installerP12Name: String?
    var p12Problem: String?
    var appleFolder: URL? { didSet { if !demo { defaults.set(appleFolder?.path, forKey: "appleFolder") } } }
    var appleSaveNote: String?

    // MARK: Run
    var review: Review?
    var banner: String?

    init(demo: Bool) {
        self.demo = demo
        let d = UserDefaults.standard
        repoText = demo ? "au12/Siphon" : (d.string(forKey: "repo") ?? "")
        includeAndroid = d.object(forKey: "includeAndroid") as? Bool ?? true
        includeASC = d.object(forKey: "includeASC") as? Bool ?? true
        includeDevID = d.object(forKey: "includeDevID") as? Bool ?? true
        organization = d.string(forKey: "organization") ?? ""
        saveNotes = d.object(forKey: "saveNotes") as? Bool ?? true
        teamID = d.string(forKey: "teamID") ?? ""
        keyID = d.string(forKey: "keyID") ?? ""
        issuerID = d.string(forKey: "issuerID") ?? ""
        if demo {
            loadDemo()
            return
        }
        androidFolder = d.string(forKey: "androidFolder").map { URL(fileURLWithPath: $0, isDirectory: true) }
        appleFolder = d.string(forKey: "appleFolder").map { URL(fileURLWithPath: $0, isDirectory: true) }
        p12Password = Keychain.get("developer-id-p12-password") ?? ""
        refreshStoredFiles()
        Task { await checkTools() }
    }

    // MARK: - Tools and repo

    func checkTools() async {
        checkingTools = true
        defer { checkingTools = false }
        let found = await Task.detached { (Tools.findGH(), Tools.findKeytool()) }.value
        ghPath = found.0
        keytoolPath = found.1
        guard let gh = ghPath else {
            ghProblem = "GitHub CLI isn’t installed. In Terminal: brew install gh, then gh auth login."
            return
        }
        let auth = await run(gh, GH.authStatus())
        guard auth?.ok == true else {
            ghProblem = "GitHub CLI isn’t signed in. In Terminal: gh auth login"
            return
        }
        ghProblem = nil
        if let u = await run(gh, GH.currentUser()), u.ok { ghUser = u.out.trimmingCharacters(in: .whitespacesAndNewlines) }
        if let r = await run(gh, GH.listRepos()), r.ok, let list = try? GH.parseRepoList(r.stdout) {
            repos = list.map(\.nameWithOwner)
        }
        if let o = await run(gh, GH.listOrgs()), o.ok {
            orgs = o.out.split(whereSeparator: \.isNewline).map { String($0).trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        }
        if !repoText.isEmpty { await loadRepo() }
    }

    func loadRepo() async {
        repoError = nil
        missingRepo = nil
        guard let name = try? Repo.normalize(repoText) else {
            repo = nil
            remoteSecrets = []
            repoError = repoText.isEmpty ? nil : BittingError.invalidRepo(repoText).errorDescription
            return
        }
        if repoText != name { repoText = name }
        let changed = repo?.lowercased() != name.lowercased()
        repo = name
        if changed { applyRepoDefaults(name) }
        guard !demo, let gh = ghPath, ghProblem == nil else { return }
        loadingRepo = true
        defer { loadingRepo = false }
        guard let r = await run(gh, GH.listSecrets(repo: name)) else { return }
        if r.ok, let list = try? GH.parseSecretList(r.stdout) {
            remoteSecrets = list
        } else {
            remoteSecrets = []
            guard GH.isNotFound(r.message) else { repoError = r.message; return }
            // Not found: offer to create it when it would be yours (or one of your organizations').
            let view = await run(gh, GH.viewRepo(name))
            if view?.ok != true, GH.isNotFound(view?.message ?? ""), canCreate(name) {
                missingRepo = name
                repoError = "\(name) isn’t on GitHub yet."
                showCreateRepo = true
            } else {
                repoError = "Can’t see \(name). Check the name, and that your gh login can admin it."
            }
        }
    }

    private func canCreate(_ repo: String) -> Bool {
        let owner = repo.split(separator: "/").first.map(String.init)?.lowercased() ?? ""
        return owner == ghUser?.lowercased() || orgs.contains { $0.lowercased() == owner }
    }

    /// Creates the missing repo, empty, then loads it so its secrets can be added straight away.
    func createRepo(private isPrivate: Bool) async {
        guard let name = missingRepo, let gh = ghPath else { return }
        creatingRepo = true
        defer { creatingRepo = false }
        guard let r = await run(gh, GH.createRepo(name, private: isPrivate)) else { banner = lastError; return }
        if r.ok {
            missingRepo = nil
            repoError = nil
            if !repos.contains(name) { repos.insert(name, at: 0) }
            let kind = isPrivate ? "private" : "public"
            banner = "Created \(name) (\(kind))."
            await loadRepo()
        } else {
            banner = "Couldn’t create \(name): \(r.message)"
        }
    }

    /// Making a new keystore for a repo that already has one would change the app's signing key.
    var wouldReplaceKeystore: Bool {
        includeAndroid && androidMode == .create && remote(SecretCatalog.androidKeystore.name) != nil
    }

    /// New repo picked: fill alias and names from it, and bring back the keystore Bitting made for it before.
    private func applyRepoDefaults(_ name: String) {
        alias = Keytool.defaultAlias(for: name)
        commonName = Repo.shortName(name)
        androidPassword = Password.generate()
        existingAliases = []
        existingCheck = nil
        existingCheckOK = false
        record = demo ? nil : AndroidRecord.load(repo: name)
        if let rec = record, FileManager.default.fileExists(atPath: rec.path) {
            androidMode = .existing
            existingKeystore = URL(fileURLWithPath: rec.path)
            existingStorePassword = rec.storePassword
            existingKeyPassword = rec.keyPassword
            existingAlias = rec.alias
            existingAliases = [rec.alias]
            let when = rec.created.map { $0.formatted(date: .abbreviated, time: .omitted) }
            existingCheck = when.map { "Bitting made this for the repo on \($0)." } ?? "Bitting set this up for the repo before."
            existingCheckOK = true
        } else if !demo {
            androidMode = .create
            existingKeystore = nil
            existingStorePassword = ""
            existingKeyPassword = ""
            existingAlias = ""
        }
    }

    func remote(_ name: String) -> GH.RemoteSecret? { remoteSecrets.first { $0.name == name } }

    // MARK: - Android

    var newKeystoreURL: URL? {
        guard let folder = androidFolder, let repo else { return nil }
        return folder.appendingPathComponent(Keytool.defaultFileName(for: repo))
    }

    var newKeystoreExists: Bool {
        newKeystoreURL.map { FileManager.default.fileExists(atPath: $0.path) } ?? false
    }

    func chooseAndroidFolder() {
        if let u = Panels.chooseFolder(title: "Where should keystores be saved?", start: androidFolder) { androidFolder = u }
    }

    func chooseExistingKeystore() {
        guard let u = Panels.chooseFile(title: "Choose a keystore", extensions: ["jks", "keystore", "p12", "pfx"], start: androidFolder) else { return }
        adoptKeystore(u)
    }

    /// Uses a keystore, filling in the alias and passwords from its notes file (from either Bitting app) when one is beside it.
    private func adoptKeystore(_ u: URL) {
        existingKeystore = u
        existingAliases = []
        existingCheck = nil
        existingCheckOK = false
        notesUsed = nil
        let notesURL = u.deletingLastPathComponent().appendingPathComponent(Keytool.notesFileName(for: u.lastPathComponent))
        if let text = try? String(contentsOf: notesURL, encoding: .utf8), let f = Keytool.parseNotes(text) {
            existingAlias = f.alias
            existingStorePassword = f.storePassword
            existingKeyPassword = f.keyPassword
            notesUsed = notesURL.lastPathComponent
        }
        if !existingStorePassword.isEmpty { Task { await checkExistingKeystore() } }
    }

    /// Switch to the keystore that's already at the save location instead of overwriting it.
    func useKeystoreAtSaveLocation() {
        guard let u = newKeystoreURL else { return }
        androidMode = .existing
        existingAlias = alias
        adoptKeystore(u)
    }

    func checkExistingKeystore() async {
        guard let ks = existingKeystore else { return }
        guard let keytool = keytoolPath else { existingCheck = BittingError.keytoolNotFound.errorDescription; return }
        guard !existingStorePassword.isEmpty else { existingCheck = "Enter the keystore password first."; return }
        existingCheck = "Checking…"
        guard let r = await run(keytool, Keytool.list(keystore: ks, password: existingStorePassword)) else { return }
        if r.ok {
            existingAliases = Keytool.parseAliases(r.out)
            if existingAliases.isEmpty {
                existingCheck = "Password is right, but there’s no key in this keystore."
                existingCheckOK = false
            } else {
                if !existingAliases.contains(existingAlias) { existingAlias = existingAliases[0] }
                if existingKeyPassword.isEmpty { existingKeyPassword = existingStorePassword }
                existingCheck = existingAliases.count == 1 ? "Password is right. Key: \(existingAliases[0])." : "Password is right. \(existingAliases.count) keys."
                existingCheckOK = true
            }
        } else {
            existingAliases = []
            existingCheckOK = false
            existingCheck = r.message.lowercased().contains("password") ? "Wrong password." : r.message
        }
    }

    func copyAndroidPassword() {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(androidPassword, forType: .string)
        banner = "Password copied."
    }

    // MARK: - Apple

    func refreshStoredFiles() {
        p8 = CredentialStore.current(.p8)
        appP12 = CredentialStore.current(.appP12)
        installerP12 = CredentialStore.current(.installerP12)
        inspectP12s()
    }

    func importApple(_ kind: CredentialStore.Kind) {
        guard let src = Panels.chooseFile(title: "Choose the \(kind.label)", extensions: [kind.fileExtension]) else { return }
        do {
            if kind == .p8 {
                let data = try Data(contentsOf: src)
                guard AppleIDs.looksLikeP8(data) else { banner = "\(src.lastPathComponent) isn’t an App Store Connect .p8 key."; return }
            }
            let dest = try CredentialStore.importFile(src, as: kind)
            if kind == .p8, let id = AppleIDs.keyID(fromFileName: dest.lastPathComponent) { keyID = id }
            refreshStoredFiles()
            banner = "Imported \(src.lastPathComponent). The original is still in \(src.deletingLastPathComponent().lastPathComponent)."
            if appleFolder != nil { saveAppleCopies(quiet: true) }
        } catch {
            banner = "Couldn’t import: \(error.localizedDescription)"
        }
    }

    func forgetApple(_ kind: CredentialStore.Kind) {
        CredentialStore.remove(kind)
        refreshStoredFiles()
    }

    func inspectP12s() {
        p12Problem = nil
        appP12Name = nil
        installerP12Name = nil
        guard !demo else { return }
        for (kind, url) in [(CredentialStore.Kind.appP12, appP12), (.installerP12, installerP12)] {
            guard let url else { continue }
            guard !p12Password.isEmpty else { p12Problem = "Enter the .p12 password."; return }
            switch P12Inspector.inspect(url, password: p12Password) {
            case .ok(let name):
                if kind == .appP12 { appP12Name = name } else { installerP12Name = name }
                let parsed = AppleIDs.parseDeveloperIDName(name)
                let want = kind == .appP12 ? "Application" : "Installer"
                if parsed?.kind != want {
                    p12Problem = "The \(want.lowercased()) file holds “\(name)”, not a Developer ID \(want) certificate."
                }
                if let team = parsed?.teamID, teamID.isEmpty { teamID = team }
            case .wrongPassword:
                p12Problem = "Wrong password for \(url.lastPathComponent)."
                return
            case .failed(let m):
                p12Problem = "\(url.lastPathComponent): \(m)"
                return
            }
        }
    }

    func chooseAppleFolder() {
        if let u = Panels.chooseFolder(title: "Where should copies of the Apple files be kept?", start: appleFolder) {
            appleFolder = u
            saveAppleCopies(quiet: false)
        }
    }

    /// Copies the .p8 and .p12 files plus a notes file (IDs, file names; no password) into the backup folder.
    func saveAppleCopies(quiet: Bool) {
        guard let folder = appleFolder else { return }
        let fm = FileManager.default
        do {
            try fm.createDirectory(at: folder, withIntermediateDirectories: true)
            var names: [String] = []
            for src in [p8, appP12, installerP12].compactMap({ $0 }) {
                let dest = folder.appendingPathComponent(src.lastPathComponent)
                if fm.fileExists(atPath: dest.path) { try fm.removeItem(at: dest) }
                try fm.copyItem(at: src, to: dest)
                try? fm.setAttributes([.posixPermissions: 0o600], ofItemAtPath: dest.path)
                names.append(src.lastPathComponent)
            }
            let notes = folder.appendingPathComponent("Apple signing.txt")
            try AppleNotes.text(teamID: teamID, keyID: keyID, issuerID: issuerID, files: names, created: Date())
                .write(to: notes, atomically: true, encoding: .utf8)
            try? fm.setAttributes([.posixPermissions: 0o600], ofItemAtPath: notes.path)
            appleSaveNote = "Saved \(names.count) file\(names.count == 1 ? "" : "s") and notes to \(folder.tildePath)."
            if !quiet { banner = appleSaveNote }
        } catch {
            appleSaveNote = nil
            banner = "Couldn’t save the Apple files: \(error.localizedDescription)"
        }
    }

    // MARK: - Plan

    /// What still needs filling in before the button works, in the order the sections appear.
    var problems: [String] {
        var out: [String] = []
        if ghProblem != nil { out.append("Sign in to GitHub CLI") }
        if repo == nil { out.append("Choose a repo") }
        if !includeAndroid && !includeASC && !includeDevID { out.append("Turn on at least one section") }
        if includeAndroid {
            switch androidMode {
            case .create:
                if androidFolder == nil { out.append("Choose where to save the keystore") }
                if alias.isEmpty { out.append("Enter a key alias") }
                if androidPassword.count < 6 { out.append("Keystore password needs 6+ characters") }
                if newKeystoreExists { out.append("A keystore with that name is already in the folder") }
                if keytoolPath == nil && !demo { out.append("Install a JDK or Android Studio for keytool") }
            case .existing:
                if existingKeystore == nil { out.append("Choose the keystore") }
                if existingStorePassword.isEmpty { out.append("Enter the keystore password") }
                if existingAlias.isEmpty { out.append("Check the keystore to pick its key") }
            }
        }
        if includeASC {
            if !AppleIDs.isTeamID(teamID) { out.append("Enter the Team ID") }
            if !AppleIDs.isKeyID(keyID) { out.append("Enter the API key ID") }
            if !AppleIDs.isIssuerID(issuerID) { out.append("Enter the Issuer ID") }
            if p8 == nil { out.append("Import the .p8 key") }
        }
        if includeDevID {
            if appP12 == nil { out.append("Import the Developer ID Application .p12") }
            if installerP12 == nil { out.append("Import the Developer ID Installer .p12") }
            if p12Password.isEmpty { out.append("Enter the .p12 password") }
            else if let p = p12Problem { out.append(p) }
        }
        return out
    }

    func values() -> [(SecretSpec, SecretValue)] {
        var v: [(SecretSpec, SecretValue)] = []
        if includeAndroid {
            switch androidMode {
            case .create:
                if let u = newKeystoreURL {
                    v += [(SecretCatalog.androidKeystore, .file(u)), (SecretCatalog.androidStorePassword, .text(androidPassword)),
                          (SecretCatalog.androidAlias, .text(alias)), (SecretCatalog.androidKeyPassword, .text(androidPassword))]
                }
            case .existing:
                if let u = existingKeystore {
                    let kp = existingKeyPassword.isEmpty ? existingStorePassword : existingKeyPassword
                    v += [(SecretCatalog.androidKeystore, .file(u)), (SecretCatalog.androidStorePassword, .text(existingStorePassword)),
                          (SecretCatalog.androidAlias, .text(existingAlias)), (SecretCatalog.androidKeyPassword, .text(kp))]
                }
            }
        }
        if includeASC, let p8 {
            v += [(SecretCatalog.appleTeamID, .text(teamID)), (SecretCatalog.appleKeyID, .text(keyID)),
                  (SecretCatalog.appleIssuerID, .text(issuerID.lowercased())), (SecretCatalog.appleKeyP8, .file(p8))]
        }
        if includeDevID, let a = appP12, let i = installerP12 {
            v += [(SecretCatalog.devIDApp, .file(a)), (SecretCatalog.devIDInstaller, .file(i)),
                  (SecretCatalog.devIDPassword, .text(p12Password))]
        }
        return v
    }

    func startReview() {
        guard problems.isEmpty, let repo else { return }
        var r = Review(repo: repo, secrets: GH.plan(values: values(), existing: remoteSecrets))
        if includeAndroid && androidMode == .create { r.newKeystore = newKeystoreURL }
        for s in r.secrets { r.states[s.spec.name] = .waiting }
        review = r
    }

    // MARK: - Run

    func runReview() async {
        guard var r = review, !r.running else { return }
        r.running = true
        review = r
        if demo {
            for s in r.secrets {
                review?.states[s.spec.name] = .running
                try? await Task.sleep(for: .milliseconds(120))
                review?.states[s.spec.name] = .done
            }
            review?.keystoreState = .done
            review?.running = false
            review?.finished = true
            return
        }
        guard let gh = ghPath else { return }

        if let ks = r.newKeystore {
            review?.keystoreState = .running
            if let err = await createKeystore(at: ks, repo: r.repo) {
                review?.keystoreState = .failed(err)
                review?.error = "The keystore wasn’t made, so nothing was sent to GitHub."
                review?.running = false
                review?.finished = true
                return
            }
            review?.keystoreState = .done
        }

        for s in r.secrets {
            review?.states[s.spec.name] = .running
            let payload: Data
            do { payload = try s.value.payload() } catch {
                review?.states[s.spec.name] = .failed(error.localizedDescription)
                continue
            }
            if let res = await run(gh, GH.setSecret(name: s.spec.name, repo: r.repo, payload: payload)), res.ok {
                review?.states[s.spec.name] = .done
            } else {
                review?.states[s.spec.name] = .failed(lastError ?? "gh secret set failed")
            }
        }
        review?.running = false
        review?.finished = true

        if includeAndroid && androidMode == .existing, let ks = existingKeystore, review?.failures == 0 {
            AndroidRecord(path: ks.path, alias: existingAlias, storePassword: existingStorePassword,
                          keyPassword: existingKeyPassword.isEmpty ? existingStorePassword : existingKeyPassword,
                          created: record?.created).save(repo: r.repo)
        }
        if (includeASC || includeDevID), appleFolder != nil { saveAppleCopies(quiet: true) }
        await loadRepo()
        if includeAndroid { applyRepoDefaults(r.repo) }
    }

    /// Makes the keystore, writes the notes file beside it, and remembers it for this repo.
    private func createKeystore(at url: URL, repo: String) async -> String? {
        guard let keytool = keytoolPath else { return BittingError.keytoolNotFound.errorDescription }
        if FileManager.default.fileExists(atPath: url.path) { return "\(url.lastPathComponent) is already there; Bitting never overwrites a keystore." }
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        let key = Keytool.NewKey(output: url, alias: alias, password: androidPassword, commonName: commonName, organization: organization)
        guard let res = await run(keytool, Keytool.generate(key)) else { return lastError }
        guard res.ok, FileManager.default.fileExists(atPath: url.path) else { return res.message }
        try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: url.path)
        let now = Date()
        if saveNotes {
            let notes = url.deletingPathExtension().appendingPathExtension("txt")
            try? Keytool.notes(repo: repo, keystoreFile: url.lastPathComponent, alias: alias, password: androidPassword, created: now)
                .write(to: notes, atomically: true, encoding: .utf8)
            try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: notes.path)
        }
        AndroidRecord(path: url.path, alias: alias, storePassword: androidPassword, keyPassword: androidPassword, created: now).save(repo: repo)
        return nil
    }

    // MARK: - Helpers

    private var lastError: String?

    /// Runs a command off the main thread. Returns nil (with `lastError` set) if it couldn't start.
    private func run(_ exe: String, _ cmd: Command) async -> RunResult? {
        let result = await Task.detached { () -> Result<RunResult, Error> in
            do { return .success(try Runner.run(exe, cmd)) } catch { return .failure(error) }
        }.value
        switch result {
        case .success(let r):
            lastError = r.ok ? nil : r.message
            return r
        case .failure(let e):
            lastError = e.localizedDescription
            return nil
        }
    }

    // MARK: - Demo (screenshots)

    private func loadDemo() {
        ghPath = "/opt/homebrew/bin/gh"
        ghUser = "au12"
        keytoolPath = "/usr/bin/keytool"
        checkingTools = false
        repos = ["au12/Siphon", "au12/Tidepool", "au12/DogEar", "au12/Fond"]
        repo = "au12/Siphon"
        let old = Date().addingTimeInterval(-86400 * 3)
        remoteSecrets = [.init(name: "APPLE_TEAM_ID", updatedAt: old), .init(name: "APPLE_API_KEY_ID", updatedAt: old)]
        alias = "siphon"
        commonName = "Siphon"
        organization = "au12"
        androidPassword = "Rk7mQx2VhTn9pWc4ZsLb8YdFgJ3e"
        androidFolder = URL(fileURLWithPath: NSHomeDirectory() + "/Documents/Signing/Android", isDirectory: true)
        appleFolder = URL(fileURLWithPath: NSHomeDirectory() + "/Documents/Signing/Apple", isDirectory: true)
        teamID = "ABCDE12345"
        keyID = "2X9R4HXF34"
        issuerID = "69a6de7e-1a2b-47e3-e053-5b8c7c11a4d1"
        p8 = URL(fileURLWithPath: "/demo/AuthKey_2X9R4HXF34.p8")
        appP12 = URL(fileURLWithPath: "/demo/DeveloperID-Application.p12")
        installerP12 = URL(fileURLWithPath: "/demo/DeveloperID-Installer.p12")
        p12Password = "demo-password"
        appP12Name = "Developer ID Application: Example Dev (ABCDE12345)"
        installerP12Name = "Developer ID Installer: Example Dev (ABCDE12345)"
        appleSaveNote = "Saved 3 files and notes to ~/Documents/Signing/Apple."
    }
}
