import Foundation

public struct RunResult: Sendable {
    public let status: Int32
    public let stdout: Data
    public let stderr: Data

    public var ok: Bool { status == 0 }
    public var out: String { String(decoding: stdout, as: UTF8.self) }
    public var err: String { String(decoding: stderr, as: UTF8.self) }

    /// The most useful line to show someone when it failed.
    public var message: String {
        let e = err.trimmingCharacters(in: .whitespacesAndNewlines)
        let o = out.trimmingCharacters(in: .whitespacesAndNewlines)
        return e.isEmpty ? (o.isEmpty ? "exited with status \(status)" : o) : e
    }
}

/// Runs a `Command` with a given executable. Blocking; call it off the main thread.
public enum Runner {
    public static func run(_ executable: String, _ command: Command, timeout: TimeInterval = 120) throws -> RunResult {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: executable)
        p.arguments = command.arguments
        var env = ProcessInfo.processInfo.environment
        let path = env["PATH"].map { "\(GH.extraPATH):\($0)" } ?? GH.extraPATH
        env["PATH"] = path
        env["GH_PROMPT_DISABLED"] = "1"
        env["NO_COLOR"] = "1"
        env["GH_NO_UPDATE_NOTIFIER"] = "1"
        for (k, v) in command.environment { env[k] = v }
        p.environment = env

        let outPipe = Pipe(), errPipe = Pipe(), inPipe = Pipe()
        p.standardOutput = outPipe
        p.standardError = errPipe
        p.standardInput = inPipe

        // Read both pipes while the process runs so a chatty command can't fill a pipe and stall.
        var outData = Data(), errData = Data()
        let group = DispatchGroup()
        group.enter()
        DispatchQueue.global().async { outData = outPipe.fileHandleForReading.readDataToEndOfFile(); group.leave() }
        group.enter()
        DispatchQueue.global().async { errData = errPipe.fileHandleForReading.readDataToEndOfFile(); group.leave() }

        try p.run()
        if let input = command.stdin { inPipe.fileHandleForWriting.write(input) }
        try? inPipe.fileHandleForWriting.close()

        let deadline = Date().addingTimeInterval(timeout)
        while p.isRunning {
            if Date() > deadline { p.terminate(); break }
            Thread.sleep(forTimeInterval: 0.02)
        }
        p.waitUntilExit()
        group.wait()
        return RunResult(status: p.terminationStatus, stdout: outData, stderr: errData)
    }

    /// The first candidate path that exists and can be run.
    public static func firstExecutable(_ candidates: [String]) -> String? {
        candidates.first { FileManager.default.isExecutableFile(atPath: $0) }
    }
}
