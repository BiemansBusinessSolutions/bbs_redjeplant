// swift-tools-version: 6.2
import PackageDescription

// The part of the iPhone app without a screen. It also builds on Linux, so its tests run there in seconds. On Apple's
// systems it depends on nothing but the system: swift-crypto (CryptoKit's API) is only there for Linux.
let package = Package(
    name: "RJPCore",
    platforms: [.iOS(.v26), .macOS(.v26)],
    products: [.library(name: "RJPCore", targets: ["RJPCore"])],
    dependencies: [.package(url: "https://github.com/apple/swift-crypto.git", from: "4.5.2")],
    targets: [
        .systemLibrary(name: "CSQLite", providers: [.apt(["libsqlite3-dev"])]),
        .target(
            name: "RJPCore",
            dependencies: [
                .target(name: "CSQLite", condition: .when(platforms: [.linux])),
                .product(name: "Crypto", package: "swift-crypto", condition: .when(platforms: [.linux])),
            ],
        ),
        .testTarget(name: "RJPCoreTests", dependencies: ["RJPCore"], resources: [.copy("Resources")]),
    ],
)
