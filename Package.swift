// swift-tools-version:6.0
import PackageDescription

// BittingCore is plain Foundation and builds and tests on Linux too.
// The SwiftUI app target only exists on macOS.
var products: [Product] = []
var targets: [Target] = [
    .target(name: "BittingCore"),
    .testTarget(name: "BittingCoreTests", dependencies: ["BittingCore"]),
]
#if os(macOS)
products.append(.executable(name: "BittingApp", targets: ["BittingApp"]))
targets.append(.executableTarget(name: "BittingApp", dependencies: ["BittingCore"]))
#endif

let package = Package(
    name: "Bitting",
    platforms: [.macOS(.v15)],
    products: products,
    targets: targets,
    swiftLanguageModes: [.v5]
)
