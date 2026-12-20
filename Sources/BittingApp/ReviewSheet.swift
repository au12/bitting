import BittingCore
import SwiftUI

struct ReviewSheet: View {
    let model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        if let r = model.review {
            VStack(alignment: .leading, spacing: 0) {
                header(r)
                Divider()
                List {
                    if let ks = r.newKeystore {
                        row(icon: "key.fill", tint: .accentColor, name: "Create \(ks.lastPathComponent)",
                            detail: "in \(ks.deletingLastPathComponent().tildePath)", state: r.keystoreState, mono: false)
                    }
                    ForEach(r.secrets, id: \.spec.name) { s in
                        row(icon: s.replacesExisting ? "arrow.triangle.2.circlepath" : "plus.circle.fill",
                            tint: s.replacesExisting ? .orange : .green,
                            name: s.spec.name,
                            detail: s.replacesExisting
                                ? "\(s.spec.summary) · replaces the one set \((s.existingUpdatedAt ?? .distantPast).formatted(date: .abbreviated, time: .omitted))"
                                : s.spec.summary,
                            state: r.states[s.spec.name] ?? .waiting, mono: true)
                    }
                }
                .listStyle(.inset(alternatesRowBackgrounds: true))
                Divider()
                footer(r)
            }
            .frame(width: 600, height: 520)
        }
    }

    private func header(_ r: Review) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(r.finished ? (r.failures == 0 && r.error == nil ? "Done" : "Finished with problems") : "Add \(r.secrets.count) secrets to \(r.repo)?")
                .font(.title2.weight(.semibold))
            let replacing = r.secrets.filter(\.replacesExisting).count
            Text(replacing > 0
                 ? "\(replacing) of them replace secrets the repo already has. GitHub doesn’t keep the old values."
                 : "Values go to GitHub through gh on standard input; they’re never put on a command line.")
                .foregroundStyle(.secondary)
            if r.newKeystore != nil && r.secrets.contains(where: { $0.spec == SecretCatalog.androidKeystore && $0.replacesExisting }) && !r.finished {
                Label("This replaces the repo’s Android keystore with a new one. Builds signed with it can’t update copies people already have.", systemImage: "exclamationmark.octagon.fill")
                    .foregroundStyle(.red)
            }
        }
        .padding(20)
    }

    private func row(icon: String, tint: Color, name: String, detail: String, state: RowState, mono: Bool) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon).foregroundStyle(tint).frame(width: 18)
            VStack(alignment: .leading, spacing: 2) {
                Text(name).font(mono ? .system(.body, design: .monospaced) : .body)
                Text(detail).font(.caption).foregroundStyle(.secondary)
                if case .failed(let m) = state {
                    Text(m).font(.caption).foregroundStyle(.red).textSelection(.enabled).lineLimit(3)
                }
            }
            Spacer()
            switch state {
            case .waiting: EmptyView()
            case .running: ProgressView().controlSize(.small)
            case .done: Image(systemName: "checkmark.circle.fill").foregroundStyle(.green).transition(.scale.combined(with: .opacity))
            case .failed: Image(systemName: "xmark.octagon.fill").foregroundStyle(.red)
            }
        }
        .padding(.vertical, 3)
        .animation(.snappy, value: state)
    }

    private func footer(_ r: Review) -> some View {
        HStack {
            if let e = r.error {
                Label(e, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.orange).lineLimit(2)
            } else if r.finished {
                Link("Open the repo’s secrets on GitHub", destination: URL(string: "https://github.com/\(r.repo)/settings/secrets/actions")!)
            }
            Spacer()
            if r.finished {
                Button("Done") { model.review = nil }
                    .keyboardShortcut(.defaultAction)
                    .buttonStyle(.borderedProminent)
            } else {
                Button("Cancel") { model.review = nil }
                    .keyboardShortcut(.cancelAction)
                    .disabled(r.running)
                Button(r.running ? "Adding…" : "Add Secrets") { Task { await model.runReview() } }
                    .keyboardShortcut(.defaultAction)
                    .buttonStyle(.borderedProminent)
                    .disabled(r.running)
            }
        }
        .padding(20)
    }
}
