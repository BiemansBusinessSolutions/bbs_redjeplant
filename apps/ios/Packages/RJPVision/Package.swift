// swift-tools-version: 6.2
import PackageDescription

// The two models that run on the phone: recognising a plant, and cutting it out of its photo. ONNX Runtime stays at 1.23:
// later versions report usage to Microsoft (ADR 0018). `Sources/COnnxRuntime` is the little of its C API that we need.
//
// On Linux the package is only built to test it. That needs the library of the same version:
//   swift test -Xlinker -L<onnxruntime-linux-x64-1.23.0>/lib      with LD_LIBRARY_PATH set to the same folder
#if os(Linux)
let runtime: [Target.Dependency] = []
let binary: [Target] = []
let link: [LinkerSetting] = [.linkedLibrary("onnxruntime")]
#else
let runtime: [Target.Dependency] = [.target(name: "onnxruntime")]
// The archive that Microsoft makes for CocoaPods; the checksum pins it.
let binary: [Target] = [
    .binaryTarget(
        name: "onnxruntime", url: "https://download.onnxruntime.ai/pod-archive-onnxruntime-c-1.23.0.zip",
        checksum: "0000000000000000000000000000000000000000000000000000000000000000",
    ),
]
let link: [LinkerSetting] = [.linkedLibrary("c++"), .linkedFramework("Foundation"), .linkedFramework("CoreML")]
#endif

let package = Package(
    name: "RJPVision",
    platforms: [.iOS(.v26), .macOS(.v26)],
    products: [.library(name: "RJPVision", targets: ["RJPVision"])],
    dependencies: [.package(path: "../RJPCore")],
    targets: binary + [
        .target(name: "COnnxRuntime", dependencies: runtime, exclude: ["vendor/LICENSE"], cSettings: [.headerSearchPath("vendor")], linkerSettings: link),
        .target(name: "RJPVision", dependencies: ["COnnxRuntime", "RJPCore"]),
        .testTarget(name: "RJPVisionTests", dependencies: ["RJPVision"]),
    ],
)
