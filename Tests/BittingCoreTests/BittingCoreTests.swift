import XCTest
@testable import BittingCore

final class RepoTests: XCTestCase {
    func testNormalize() throws {
        XCTAssertEqual(try Repo.normalize("au12/Siphon"), "au12/Siphon")
        XCTAssertEqual(try Repo.normalize("  au12/Siphon \n"), "au12/Siphon")
        XCTAssertEqual(try Repo.normalize("https://github.com/au12/Siphon"), "au12/Siphon")
        XCTAssertEqual(try Repo.normalize("https://github.com/au12/Siphon.git"), "au12/Siphon")
        XCTAssertEqual(try Repo.normalize("https://www.github.com/au12/Siphon/actions/workflows"), "au12/Siphon")
        XCTAssertEqual(try Repo.normalize("git@github.com:au12/Siphon.git"), "au12/Siphon")
        XCTAssertEqual(try Repo.normalize("github.com/au12/my.repo_2"), "au12/my.repo_2")
    }

    func testNormalizeRejects() {
        for bad in ["", "Siphon", "au12/", "/Siphon", "au12/Sip hon", "au12/..", "au12/$(rm -rf)", "au12/a;b"] {
            XCTAssertThrowsError(try Repo.normalize(bad), bad)
        }
    }

    func testShortName() {
        XCTAssertEqual(Repo.shortName("au12/Siphon"), "Siphon")
    }
}

final class CatalogTests: XCTestCase {
    func testNamesMatchTheWorkflows() {
        XCTAssertEqual(SecretCatalog.all.map(\.name), [
            "ANDROID_KEYSTORE_BASE64", "ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD",
            "APPLE_TEAM_ID", "APPLE_API_KEY_ID", "APPLE_API_ISSUER_ID", "APPLE_API_KEY_P8",
            "DEVELOPER_ID_APP_P12", "DEVELOPER_ID_INSTALLER_P12", "DEVELOPER_ID_P12_PASSWORD",
        ])
        XCTAssertEqual(Set(SecretCatalog.all.map(\.name)).count, SecretCatalog.all.count)
        XCTAssertEqual(SecretCatalog.specs(in: .android).count, 4)
        XCTAssertEqual(SecretCatalog.specs(in: .appStoreConnect).count, 4)
        XCTAssertEqual(SecretCatalog.specs(in: .developerID).count, 3)
    }

    func testFilePayloadIsOneLineBase64() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("bitting-\(UUID()).bin")
        let bytes = Data((0..<2000).map { UInt8($0 % 256) })
        try bytes.write(to: url)
        defer { try? FileManager.default.removeItem(at: url) }
        let payload = try SecretValue.file(url).payload()
        let s = String(decoding: payload, as: UTF8.self)
        XCTAssertFalse(s.contains("\n"))
        XCTAssertEqual(Data(base64Encoded: s), bytes)
    }

    func testEmptyFileIsAnError() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("bitting-\(UUID()).bin")
        try Data().write(to: url)
        defer { try? FileManager.default.removeItem(at: url) }
        XCTAssertThrowsError(try SecretValue.file(url).payload())
    }

    func testTextPayloadIsExact() throws {
        XCTAssertEqual(try SecretValue.text("p@ss word\n").payload(), Data("p@ss word\n".utf8))
    }
}

final class GHTests: XCTestCase {
    func testSecretValueNeverInArguments() {
        let c = GH.setSecret(name: "ANDROID_KEY_PASSWORD", repo: "au12/Siphon", payload: Data("hunter2".utf8))
        XCTAssertEqual(c.arguments, ["secret", "set", "ANDROID_KEY_PASSWORD", "--repo", "au12/Siphon", "--app", "actions"])
        XCTAssertFalse(c.arguments.joined().contains("hunter2"))
        XCTAssertEqual(c.stdin, Data("hunter2".utf8))
    }

    func testRepoCommands() {
        XCTAssertEqual(GH.viewRepo("au12/New").arguments, ["api", "repos/au12/New", "--jq", ".full_name"])
        XCTAssertEqual(GH.createRepo("au12/New", private: false).arguments, ["repo", "create", "au12/New", "--public"])
        XCTAssertEqual(GH.createRepo("au12/New", private: true).arguments, ["repo", "create", "au12/New", "--private"])
        XCTAssertTrue(GH.isNotFound("gh: Not Found (HTTP 404)"))
        XCTAssertFalse(GH.isNotFound("HTTP 403: Resource not accessible"))
    }

    func testParseSecretList() throws {
        let json = #"[{"name":"APPLE_TEAM_ID","updatedAt":"2026-12-18T05:11:31Z"},{"name":"OTHER","updatedAt":"2026-12-01T01:02:03.123Z"}]"#
        let list = try GH.parseSecretList(Data(json.utf8))
        XCTAssertEqual(list.map(\.name), ["APPLE_TEAM_ID", "OTHER"])
        XCTAssertNotNil(list[0].updatedAt)
        XCTAssertNotNil(list[1].updatedAt)
        XCTAssertEqual(try GH.parseSecretList(Data("[]".utf8)).count, 0)
    }

    func testParseRepoListNewestFirst() throws {
        let json = #"[{"nameWithOwner":"au12/Old","pushedAt":"2025-01-01T00:00:00Z"},{"nameWithOwner":"au12/Siphon","pushedAt":"2026-12-20T03:03:19Z"}]"#
        XCTAssertEqual(try GH.parseRepoList(Data(json.utf8)).map(\.nameWithOwner), ["au12/Siphon", "au12/Old"])
    }

    func testPlanMarksReplacements() {
        let existing = [GH.RemoteSecret(name: "APPLE_TEAM_ID", updatedAt: Date(timeIntervalSince1970: 100))]
        let plan = GH.plan(values: [(SecretCatalog.appleTeamID, .text("ABCDE12345")), (SecretCatalog.appleKeyID, .text("K"))], existing: existing)
        XCTAssertTrue(plan[0].replacesExisting)
        XCTAssertFalse(plan[1].replacesExisting)
    }

    /// Runs a stand-in for gh that records its arguments and stdin, to prove the secret arrives on stdin intact.
    func testRunnerPassesStdin() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("bitting-\(UUID())")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let fake = dir.appendingPathComponent("gh")
        try "#!/bin/sh\nprintf '%s ' \"$@\" > \"$(dirname \"$0\")/args\"\ncat > \"$(dirname \"$0\")/stdin\"\necho done\n".write(to: fake, atomically: true, encoding: .utf8)
        try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: fake.path)
        let payload = Data("line one\nline two with spaces & $dollars".utf8)
        let r = try Runner.run(fake.path, GH.setSecret(name: "X", repo: "a/b", payload: payload))
        XCTAssertTrue(r.ok)
        XCTAssertEqual(r.out, "done\n")
        XCTAssertEqual(try Data(contentsOf: dir.appendingPathComponent("stdin")), payload)
        XCTAssertEqual(try String(contentsOf: dir.appendingPathComponent("args"), encoding: .utf8), "secret set X --repo a/b --app actions ")
    }

    func testRunnerReportsFailure() throws {
        let r = try Runner.run("/bin/sh", Command(arguments: ["-c", "echo nope >&2; exit 3"]))
        XCTAssertFalse(r.ok)
        XCTAssertEqual(r.status, 3)
        XCTAssertEqual(r.message, "nope")
    }
}

final class KeytoolTests: XCTestCase {
    func testPasswordsStayOutOfArguments() {
        let key = Keytool.NewKey(output: URL(fileURLWithPath: "/tmp/Siphon-release.jks"), alias: "siphon", password: "s3cretPW",
                                 commonName: "Siphon", organization: "au12")
        let c = Keytool.generate(key)
        XCTAssertFalse(c.arguments.joined(separator: " ").contains("s3cretPW"))
        XCTAssertEqual(c.environment["BITTING_STOREPASS"], "s3cretPW")
        XCTAssertEqual(c.environment["BITTING_KEYPASS"], "s3cretPW")
        XCTAssertTrue(c.arguments.contains("PKCS12"))
        let dn = c.arguments[c.arguments.firstIndex(of: "-dname")! + 1]
        XCTAssertEqual(dn, "CN=Siphon, O=au12")
    }

    func testDNEscaping() {
        let key = Keytool.NewKey(output: URL(fileURLWithPath: "/tmp/x.jks"), alias: "a", password: "p", commonName: "Doe, Jane", organization: "A+B")
        XCTAssertEqual(key.distinguishedName, #"CN=Doe\, Jane, O=A\+B"#)
    }

    func testParseAliases() {
        let out = """
        Keystore type: PKCS12
        Keystore provider: SUN

        Your keystore contains 2 entries

        siphon, Dec 19, 2026, PrivateKeyEntry,
        Certificate fingerprint (SHA-256): AB:CD
        my, odd alias, Jan 2, 2025, PrivateKeyEntry,
        trusted, Jan 2, 2025, trustedCertEntry,
        """
        XCTAssertEqual(Keytool.parseAliases(out), ["siphon", "my, odd alias"])
    }

    func testDefaults() {
        XCTAssertEqual(Keytool.defaultAlias(for: "au12/Siphon"), "siphon")
        XCTAssertEqual(Keytool.defaultAlias(for: "au12/nanosaur-mobile"), "nanosaurmobile")
        XCTAssertEqual(Keytool.defaultFileName(for: "au12/Siphon"), "Siphon-release.jks")
    }

    func testPassword() {
        let a = Password.generate(), b = Password.generate()
        XCTAssertEqual(a.count, 28)
        XCTAssertNotEqual(a, b)
        XCTAssertTrue(a.allSatisfy { $0.isLetter || $0.isNumber })
    }

    func testNotesRoundTripAndAndroidFormat() {
        let n = Keytool.notes(repo: "au12/Siphon", keystoreFile: "Siphon-release.jks", alias: "siphon", password: "PW123abc", created: Date())
        XCTAssertEqual(Keytool.parseNotes(n), .init(alias: "siphon", storePassword: "PW123abc", keyPassword: "PW123abc"))
        // What the Android app writes (apps/android core/Notes.kt), with a different key password for good measure.
        let android = "Android release keystore for au12/Tidepool\nCreated by Bitting on 2026-12-20\n\nFile:            Tidepool-release.jks\nKey alias:       tidepool\nStore password:  Abc123\nKey password:    Xyz789\n"
        XCTAssertEqual(Keytool.parseNotes(android), .init(alias: "tidepool", storePassword: "Abc123", keyPassword: "Xyz789"))
        XCTAssertNil(Keytool.parseNotes("nothing here"))
        XCTAssertEqual(Keytool.notesFileName(for: "Siphon-release.jks"), "Siphon-release.txt")
    }

    func testNotesHaveEverything() {
        let n = Keytool.notes(repo: "au12/Siphon", keystoreFile: "Siphon-release.jks", alias: "siphon", password: "PW123", created: Date())
        for s in ["au12/Siphon", "Siphon-release.jks", "siphon", "PW123", "ANDROID_KEYSTORE_BASE64"] { XCTAssertTrue(n.contains(s), s) }
    }

    /// If a real keytool is around (CI has a JDK), make a keystore and read it back.
    func testRealKeytoolRoundTrip() throws {
        let javaHome = ProcessInfo.processInfo.environment["JAVA_HOME"]
        guard let keytool = Runner.firstExecutable(Keytool.candidatePaths(javaHome: javaHome).filter { $0 != "/usr/bin/keytool" }) else {
            throw XCTSkip("no keytool here")
        }
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("bitting-\(UUID())")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let ks = dir.appendingPathComponent("Test-release.jks")
        let pw = Password.generate()
        let made = try Runner.run(keytool, Keytool.generate(.init(output: ks, alias: "test", password: pw, commonName: "Test", organization: "au12")))
        XCTAssertTrue(made.ok, made.message)
        let listed = try Runner.run(keytool, Keytool.list(keystore: ks, password: pw))
        XCTAssertTrue(listed.ok, listed.message)
        XCTAssertEqual(Keytool.parseAliases(listed.out), ["test"])
        let wrong = try Runner.run(keytool, Keytool.list(keystore: ks, password: "wrong"))
        XCTAssertFalse(wrong.ok)
    }
}

final class AppleTests: XCTestCase {
    func testIDs() {
        XCTAssertTrue(AppleIDs.isTeamID("ABCDE12345"))
        XCTAssertFalse(AppleIDs.isTeamID("abcde12345"))
        XCTAssertFalse(AppleIDs.isTeamID("ABCDE1234"))
        XCTAssertTrue(AppleIDs.isIssuerID("69a6de7e-1234-47e3-e053-5b8c7c11a4d1"))
        XCTAssertFalse(AppleIDs.isIssuerID("nope"))
    }

    func testKeyIDFromFileName() {
        XCTAssertEqual(AppleIDs.keyID(fromFileName: "AuthKey_2X9R4HXF34.p8"), "2X9R4HXF34")
        XCTAssertNil(AppleIDs.keyID(fromFileName: "AuthKey_short.p8"))
        XCTAssertNil(AppleIDs.keyID(fromFileName: "mykey.p8"))
    }

    func testLooksLikeP8() {
        XCTAssertTrue(AppleIDs.looksLikeP8(Data("-----BEGIN PRIVATE KEY-----\nMIGT\n-----END PRIVATE KEY-----\n".utf8)))
        XCTAssertFalse(AppleIDs.looksLikeP8(Data("hello".utf8)))
    }

    func testDeveloperIDName() {
        let a = AppleIDs.parseDeveloperIDName("Developer ID Application: Jane Doe (ABCDE12345)")
        XCTAssertEqual(a?.kind, "Application")
        XCTAssertEqual(a?.teamID, "ABCDE12345")
        XCTAssertEqual(AppleIDs.parseDeveloperIDName("Developer ID Installer: Jane (Q) Doe (ABCDE12345)")?.kind, "Installer")
        XCTAssertNil(AppleIDs.parseDeveloperIDName("Apple Development: Jane Doe (ABCDE12345)"))
    }

    func testNotesLeaveOutPassword() {
        let t = AppleNotes.text(teamID: "ABCDE12345", keyID: "2X9R4HXF34", issuerID: "x", files: ["AuthKey_2X9R4HXF34.p8"], created: Date())
        XCTAssertTrue(t.contains("ABCDE12345"))
        XCTAssertTrue(t.contains("AuthKey_2X9R4HXF34.p8"))
        XCTAssertTrue(t.contains("Keychain"))
    }
}
