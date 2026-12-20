import AppKit
import SwiftUI

@main
struct BittingApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var model = AppModel(demo: Launch.demo)

    var body: some Scene {
        Window("Bitting", id: "main") {
            ContentView(model: model)
                .task {
                    // CI screenshots: open the review sheet if asked, then tell the script which window to capture.
                    if Launch.has("--review") { model.startReview() }
                    if Launch.demo {
                        try? await Task.sleep(for: .seconds(1))
                        if let w = NSApp.windows.first(where: { $0.isVisible && $0.canBecomeMain }) {
                            let path = ProcessInfo.processInfo.environment["BITTING_WINDOW_ID_FILE"] ?? "/tmp/bitting-window-id"
                            try? String(w.windowNumber).write(toFile: path, atomically: true, encoding: .utf8)
                        }
                    }
                }
        }
        .windowResizability(.contentMinSize)
        .defaultSize(width: 700, height: 860)
        .commands {
            CommandGroup(replacing: .newItem) {}
            CommandGroup(replacing: .help) {
                Link("Bitting on GitHub", destination: URL(string: "https://github.com/au12/bitting")!)
            }
        }
    }
}

final class AppDelegate: NSObject, NSApplicationDelegate {
    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.setActivationPolicy(.regular)
        NSApp.activate()
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }
}

enum Launch {
    static func has(_ flag: String) -> Bool { CommandLine.arguments.contains(flag) }
    /// `--demo` fills in made-up values and never calls gh or keytool (screenshots).
    static let demo = has("--demo")
}
