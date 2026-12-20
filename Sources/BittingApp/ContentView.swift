import AppKit
import BittingCore
import SwiftUI

struct ContentView: View {
    @Bindable var model: AppModel

    var body: some View {
        VStack(spacing: 0) {
            Form {
                RepoSection(model: model)
                AndroidSection(model: model)
                AppStoreSection(model: model)
                DeveloperIDSection(model: model)
                if model.includeASC || model.includeDevID { AppleBackupSection(model: model) }
            }
            .formStyle(.grouped)
            Divider()
            BottomBar(model: model)
        }
        .frame(minWidth: 620, idealWidth: 700, minHeight: 560, idealHeight: 860)
        .navigationTitle(model.repo ?? "Bitting")
        .sheet(item: $model.review) { _ in ReviewSheet(model: model) }
        .alert("\(model.missingRepo ?? "That repo") isn’t on GitHub yet", isPresented: $model.showCreateRepo) {
            Button("Create Public Repo") { Task { await model.createRepo(private: false) } }
            Button("Create Private Repo") { Task { await model.createRepo(private: true) } }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Bitting can create it as an empty repository (no README), ready for its secrets.")
        }
        .overlay(alignment: .top) { Toast(text: $model.banner) }
    }
}

// MARK: - Repo

struct RepoSection: View {
    @Bindable var model: AppModel

    var body: some View {
        Section {
            LabeledContent("Repository") {
                HStack(spacing: 6) {
                    TextField("Repository", text: $model.repoText, prompt: Text("owner/name"))
                        .labelsHidden()
                        .textFieldStyle(.roundedBorder)
                        .onSubmit { Task { await model.loadRepo() } }
                    Menu {
                        if model.repos.isEmpty { Text("No repos loaded") }
                        ForEach(model.repos.prefix(40), id: \.self) { r in
                            Button(r) { model.repoText = r; Task { await model.loadRepo() } }
                        }
                    } label: { Image(systemName: "chevron.down") }
                        .menuStyle(.borderlessButton)
                        .menuIndicator(.hidden)
                        .fixedSize()
                        .help("Your repos, most recently pushed first")
                    Button { Task { await model.loadRepo() } } label: {
                        if model.loadingRepo { ProgressView().controlSize(.small) } else { Image(systemName: "arrow.clockwise") }
                    }
                    .help("Load this repo’s secrets")
                }
            }
            StatusLine(model: model)
        } header: {
            Text("GitHub")
        }
    }
}

struct StatusLine: View {
    let model: AppModel

    var body: some View {
        HStack(spacing: 6) {
            if model.checkingTools {
                ProgressView().controlSize(.small)
                Text("Looking for GitHub CLI…").foregroundStyle(.secondary)
            } else if let p = model.ghProblem {
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange)
                Text(p).textSelection(.enabled)
                Spacer()
                Button("Check Again") { Task { await model.checkTools() } }
            } else if let e = model.repoError {
                Image(systemName: model.missingRepo == nil ? "xmark.octagon.fill" : "questionmark.folder.fill")
                    .foregroundStyle(model.missingRepo == nil ? .red : .orange)
                Text(e).textSelection(.enabled)
                if model.missingRepo != nil {
                    Spacer()
                    if model.creatingRepo { ProgressView().controlSize(.small) }
                    Button("Create on GitHub…") { model.showCreateRepo = true }.disabled(model.creatingRepo)
                }
            } else if let repo = model.repo {
                Image(systemName: "checkmark.seal.fill").foregroundStyle(.green)
                let n = SecretCatalog.all.filter { model.remote($0.name) != nil }.count
                Text("\(model.ghUser.map { "Signed in as \($0) · " } ?? "")\(repo) has \(n) of \(SecretCatalog.all.count) signing secrets")
                Spacer()
                Link("Open on GitHub", destination: URL(string: "https://github.com/\(repo)/settings/secrets/actions")!)
            } else {
                Image(systemName: "person.crop.circle.badge.checkmark").foregroundStyle(.secondary)
                Text("Signed in as \(model.ghUser ?? "you"). Pick a repo.").foregroundStyle(.secondary)
            }
        }
        .font(.callout)
    }
}

/// A section's on/off switch with a title, a line of explanation and which of its secrets the repo already has.
struct GroupHeader: View {
    let group: SecretGroup
    @Binding var isOn: Bool
    let model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Toggle(isOn: $isOn.animation(.snappy)) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(group.title).font(.headline)
                    Text(group.subtitle).font(.callout).foregroundStyle(.secondary)
                }
            }
            .toggleStyle(.switch)
            if model.repo != nil {
                SecretChips(specs: SecretCatalog.specs(in: group), model: model)
            }
        }
        .padding(.vertical, 2)
    }
}

struct SecretChips: View {
    let specs: [SecretSpec]
    let model: AppModel

    var body: some View {
        FlowRow(spacing: 6) {
            ForEach(specs, id: \.name) { s in
                let r = model.remote(s.name)
                HStack(spacing: 4) {
                    Image(systemName: r == nil ? "circle" : "checkmark.circle.fill")
                        .foregroundStyle(r == nil ? Color.secondary : Color.green)
                    Text(s.name).font(.system(.caption, design: .monospaced))
                }
                .padding(.horizontal, 7).padding(.vertical, 3)
                .background(.quaternary.opacity(0.6), in: Capsule())
                .help(r.map { "On GitHub, updated \(($0.updatedAt ?? .distantPast).formatted(date: .abbreviated, time: .shortened))" } ?? "Not set on this repo yet")
            }
        }
    }
}

// MARK: - Android

struct AndroidSection: View {
    @Bindable var model: AppModel

    var body: some View {
        Section {
            GroupHeader(group: .android, isOn: $model.includeAndroid, model: model)
            if model.includeAndroid {
                Picker("Keystore", selection: $model.androidMode) {
                    Text("Create a new one").tag(AndroidMode.create)
                    Text("Use one I have").tag(AndroidMode.existing)
                }
                .pickerStyle(.segmented)
                if model.androidMode == .create { create } else { existing }
            }
        }
    }

    @ViewBuilder private var create: some View {
        if model.wouldReplaceKeystore {
            Label("\(model.repo ?? "This repo") already has a keystore on GitHub. A new one signs with a different key, so installed copies won’t update to builds made with it. Only make a new one for a new app.", systemImage: "exclamationmark.octagon.fill")
                .foregroundStyle(.red)
                .font(.callout)
        }
        FolderRow(title: "Save to", url: model.androidFolder, placeholder: "Choose a folder for keystores") { model.chooseAndroidFolder() }
        TextField("Key alias", text: $model.alias, prompt: Text("release"))
        LabeledContent("Password") {
            HStack(spacing: 6) {
                Group {
                    if model.showAndroidPassword { TextField("", text: $model.androidPassword) }
                    else { SecureField("", text: $model.androidPassword) }
                }
                .labelsHidden()
                .font(.system(.body, design: .monospaced))
                IconButton("eye\(model.showAndroidPassword ? ".slash" : "")", help: "Show or hide") { model.showAndroidPassword.toggle() }
                IconButton("arrow.triangle.2.circlepath", help: "New random password") { model.androidPassword = Password.generate() }
                IconButton("doc.on.doc", help: "Copy") { model.copyAndroidPassword() }
            }
        }
        TextField("Name on certificate", text: $model.commonName, prompt: Text(model.repo.map(Repo.shortName) ?? "App name"))
        TextField("Organization", text: $model.organization, prompt: Text("Optional"))
        Toggle("Save a notes file with the alias and password next to it", isOn: $model.saveNotes)
        if model.newKeystoreExists {
            HStack {
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange)
                Text("\(model.newKeystoreURL?.lastPathComponent ?? "") is already in that folder. Bitting won’t overwrite it.")
                Spacer()
                Button("Use That One") { model.useKeystoreAtSaveLocation() }
            }
            .font(.callout)
        } else if let u = model.newKeystoreURL {
            Text("Makes **\(u.lastPathComponent)** (RSA 4096, PKCS12, valid 27 years) when you add the secrets. Keep it: every future update must be signed with it.")
                .font(.callout).foregroundStyle(.secondary)
        }
    }

    @ViewBuilder private var existing: some View {
        FileRow(title: "Keystore", url: model.existingKeystore, placeholder: "Choose a .jks or .keystore") { model.chooseExistingKeystore() }
        if let n = model.notesUsed {
            Label("Alias and passwords filled in from \(n)", systemImage: "doc.text").font(.callout).foregroundStyle(.secondary)
        }
        LabeledContent("Keystore password") {
            HStack(spacing: 6) {
                SecureField("", text: $model.existingStorePassword).labelsHidden()
                    .onSubmit { Task { await model.checkExistingKeystore() } }
                Button("Check") { Task { await model.checkExistingKeystore() } }
                    .disabled(model.existingKeystore == nil || model.existingStorePassword.isEmpty)
            }
        }
        if model.existingAliases.count > 1 {
            Picker("Key alias", selection: $model.existingAlias) {
                ForEach(model.existingAliases, id: \.self) { Text($0).tag($0) }
            }
        } else {
            TextField("Key alias", text: $model.existingAlias, prompt: Text("Filled in by Check"))
        }
        LabeledContent("Key password") {
            SecureField("", text: $model.existingKeyPassword, prompt: Text("Same as the keystore password")).labelsHidden()
        }
        if let c = model.existingCheck {
            Label(c, systemImage: model.existingCheckOK ? "checkmark.circle.fill" : "info.circle")
                .foregroundStyle(model.existingCheckOK ? Color.green : Color.secondary)
                .font(.callout)
        }
    }
}

// MARK: - Apple

struct AppStoreSection: View {
    @Bindable var model: AppModel

    var body: some View {
        Section {
            GroupHeader(group: .appStoreConnect, isOn: $model.includeASC, model: model)
            if model.includeASC {
                CheckedField(title: "Team ID", text: $model.teamID, prompt: "ABCDE12345", ok: AppleIDs.isTeamID(model.teamID))
                CheckedField(title: "API key ID", text: $model.keyID, prompt: "From the key’s file name", ok: AppleIDs.isKeyID(model.keyID))
                CheckedField(title: "Issuer ID", text: $model.issuerID, prompt: "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx", ok: AppleIDs.isIssuerID(model.issuerID))
                StoredFileRow(kind: .p8, url: model.p8, model: model)
                HStack {
                    Text("The key needs the **Admin** role, or TestFlight signing fails.").font(.callout).foregroundStyle(.secondary)
                    Spacer()
                    Link("App Store Connect Keys", destination: URL(string: "https://appstoreconnect.apple.com/access/integrations/api")!)
                        .font(.callout)
                }
            }
        }
    }
}

struct DeveloperIDSection: View {
    @Bindable var model: AppModel

    var body: some View {
        Section {
            GroupHeader(group: .developerID, isOn: $model.includeDevID, model: model)
            if model.includeDevID {
                StoredFileRow(kind: .appP12, url: model.appP12, model: model, detail: model.appP12Name)
                StoredFileRow(kind: .installerP12, url: model.installerP12, model: model, detail: model.installerP12Name)
                LabeledContent(".p12 password") {
                    SecureField("", text: $model.p12Password, prompt: Text("Set when you exported them")).labelsHidden()
                        .onSubmit { model.inspectP12s() }
                        .onChange(of: model.p12Password) { model.inspectP12s() }
                }
                if let p = model.p12Problem {
                    Label(p, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.orange).font(.callout)
                } else if model.appP12Name != nil || model.installerP12Name != nil {
                    Label("Both certificates open with this password. It’s kept in your Keychain.", systemImage: "checkmark.circle.fill")
                        .foregroundStyle(.green).font(.callout)
                }
                Text("Export each from Keychain Access (My Certificates → right-click → Export) as a .p12, both with the same password.")
                    .font(.callout).foregroundStyle(.secondary)
            }
        }
    }
}

struct AppleBackupSection: View {
    @Bindable var model: AppModel

    var body: some View {
        Section {
            FolderRow(title: "Keep copies in", url: model.appleFolder, placeholder: "Choose a backup folder") { model.chooseAppleFolder() }
            HStack {
                Text(model.appleSaveNote ?? "Bitting copies the .p8 and .p12 files and a notes file (IDs, no password) here whenever they change.")
                    .font(.callout).foregroundStyle(.secondary)
                Spacer()
                Button("Save Now") { model.saveAppleCopies(quiet: false) }.disabled(model.appleFolder == nil)
            }
            LabeledContent("Imported files") {
                Button("Show in Finder") {
                    try? CredentialStore.ensureFolder()
                    NSWorkspace.shared.activateFileViewerSelecting([CredentialStore.folder])
                }
                .buttonStyle(.link)
            }
        } header: {
            Text("Apple file backup")
        }
    }
}

// MARK: - Rows

struct StoredFileRow: View {
    let kind: CredentialStore.Kind
    let url: URL?
    let model: AppModel
    var detail: String? = nil

    var body: some View {
        LabeledContent(kind.label) {
            HStack(spacing: 8) {
                if let url {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(url.lastPathComponent).lineLimit(1).truncationMode(.middle)
                        if let detail { Text(detail).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
                    }
                } else {
                    Text("Not imported").foregroundStyle(.secondary)
                }
                Spacer()
                Button(url == nil ? "Import…" : "Replace…") { model.importApple(kind) }
                if url != nil {
                    Menu {
                        Button("Forget This File", role: .destructive) { model.forgetApple(kind) }
                    } label: { Image(systemName: "ellipsis") }
                        .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
                }
            }
        }
    }
}

struct FolderRow: View {
    let title: String
    let url: URL?
    let placeholder: String
    let choose: () -> Void

    var body: some View {
        LabeledContent(title) {
            HStack(spacing: 8) {
                Image(systemName: "folder").foregroundStyle(url == nil ? Color.secondary : Color.accentColor)
                Text(url?.tildePath ?? placeholder)
                    .foregroundStyle(url == nil ? .secondary : .primary)
                    .lineLimit(1).truncationMode(.head)
                Spacer()
                if let url {
                    IconButton("arrow.right.circle", help: "Show in Finder") { NSWorkspace.shared.activateFileViewerSelecting([url]) }
                }
                Button(url == nil ? "Choose…" : "Change…", action: choose)
            }
        }
    }
}

struct FileRow: View {
    let title: String
    let url: URL?
    let placeholder: String
    let choose: () -> Void

    var body: some View {
        LabeledContent(title) {
            HStack(spacing: 8) {
                Image(systemName: "key").foregroundStyle(url == nil ? Color.secondary : Color.accentColor)
                Text(url?.tildePath ?? placeholder)
                    .foregroundStyle(url == nil ? .secondary : .primary)
                    .lineLimit(1).truncationMode(.head)
                Spacer()
                Button(url == nil ? "Choose…" : "Change…", action: choose)
            }
        }
    }
}

struct CheckedField: View {
    let title: String
    @Binding var text: String
    let prompt: String
    let ok: Bool

    var body: some View {
        LabeledContent(title) {
            HStack(spacing: 6) {
                TextField("", text: $text, prompt: Text(prompt)).labelsHidden()
                    .font(.system(.body, design: .monospaced))
                    .onChange(of: text) {
                        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
                        if t != text { text = t }
                    }
                Image(systemName: ok ? "checkmark.circle.fill" : (text.isEmpty ? "circle" : "exclamationmark.circle.fill"))
                    .foregroundStyle(ok ? Color.green : (text.isEmpty ? Color.secondary : Color.orange))
                    .help(ok ? "Looks right" : "Doesn’t look like a valid \(title)")
            }
        }
    }
}

struct IconButton: View {
    let symbol: String
    let help: String
    let action: () -> Void
    init(_ symbol: String, help: String, action: @escaping () -> Void) { self.symbol = symbol; self.help = help; self.action = action }

    var body: some View {
        Button(action: action) { Image(systemName: symbol) }
            .buttonStyle(.borderless)
            .help(help)
    }
}

// MARK: - Bottom bar

struct BottomBar: View {
    let model: AppModel

    var body: some View {
        let problems = model.problems
        HStack(spacing: 12) {
            if let first = problems.first {
                Image(systemName: "list.bullet.circle").foregroundStyle(.secondary)
                Text(problems.count == 1 ? first : "\(first) (+\(problems.count - 1) more)")
                    .foregroundStyle(.secondary).lineLimit(1)
                    .help(problems.joined(separator: "\n"))
            } else {
                let plan = GH.plan(values: model.values(), existing: model.remoteSecrets)
                let replace = plan.filter(\.replacesExisting).count
                Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                Text("Ready: \(plan.count) secrets for \(model.repo ?? "")\(replace > 0 ? ", \(replace) replacing existing" : "")")
                    .lineLimit(1)
            }
            Spacer()
            Button("Review & Add…") { model.startReview() }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .keyboardShortcut(.return, modifiers: .command)
                .disabled(!problems.isEmpty)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 12)
        .background(.bar)
    }
}

// MARK: - Toast

struct Toast: View {
    @Binding var text: String?

    var body: some View {
        if let t = text {
            Text(t)
                .font(.callout)
                .padding(.horizontal, 14).padding(.vertical, 8)
                .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 8))
                .overlay(RoundedRectangle(cornerRadius: 8).stroke(.separator))
                .padding(.top, 10)
                .transition(.move(edge: .top).combined(with: .opacity))
                .task(id: t) {
                    try? await Task.sleep(for: .seconds(4))
                    withAnimation { text = nil }
                }
                .onTapGesture { withAnimation { text = nil } }
        }
    }
}

// MARK: - Flow layout

/// Lays children out left to right and wraps to new lines.
struct FlowRow: Layout {
    var spacing: CGFloat = 6

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 600
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, maxX: CGFloat = 0
        for s in subviews {
            let size = s.sizeThatFits(.unspecified)
            if x > 0 && x + size.width > width { x = 0; y += line + spacing; line = 0 }
            x += size.width + spacing
            maxX = max(maxX, x - spacing)
            line = max(line, size.height)
        }
        return CGSize(width: min(maxX, width), height: y + line)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, line: CGFloat = 0
        for s in subviews {
            let size = s.sizeThatFits(.unspecified)
            if x > bounds.minX && x + size.width > bounds.maxX { x = bounds.minX; y += line + spacing; line = 0 }
            s.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            line = max(line, size.height)
        }
    }
}
