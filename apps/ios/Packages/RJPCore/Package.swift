// swift-tools-version: 6.2
import PackageDescription

// The part of the iPhone app without a screen. It also builds on Linux, so its tests run there in seconds; that needs
// libsqlite3-dev and libsodium-dev. On Apple's systems it depends on the system and libsodium only: swift-crypto (CryptoKit's
// API) is only there for Linux.
let package = Package(
    name: "RJPCore",
    platforms: [.iOS(.v26), .macOS(.v26)],
    products: [.library(name: "RJPCore", targets: ["RJPCore"])],
    dependencies: [
        .package(url: "https://github.com/apple/swift-crypto.git", from: "4.5.2"),
        .package(url: "https://github.com/jedisct1/swift-sodium.git", exact: "0.12.0"),
    ],
    targets: [
        .systemLibrary(name: "CSQLite", providers: [.apt(["libsqlite3-dev"])]),
        .target(
            name: "RJPCore",
            dependencies: [
                .target(name: "CSQLite", condition: .when(platforms: [.linux])),
                .product(name: "Crypto", package: "swift-crypto", condition: .when(platforms: [.linux])),
                .product(name: "Clibsodium", package: "swift-sodium"),
            ],
        ),
        .testTarget(name: "RJPCoreTests", dependencies: ["RJPCore"], resources: [.copy("Resources")]),
    ],
)
