// swift-tools-version: 6.0
import PackageDescription

// Everything that needs no Apple framework, so that it can be tested on Linux.
let package = Package(
    name: "MeowerCore",
    platforms: [.iOS(.v18), .macOS(.v15)],
    products: [.library(name: "MeowerCore", targets: ["MeowerCore"])],
    targets: [
        .target(name: "MeowerCore"),
        .testTarget(name: "MeowerCoreTests", dependencies: ["MeowerCore"]),
    ]
)
