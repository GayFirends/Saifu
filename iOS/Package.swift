// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "SaifuCore",
    platforms: [
        .iOS(.v17),
        .macOS(.v14)
    ],
    products: [
        .library(
            name: "SaifuCore",
            targets: ["SaifuCore"]
        )
    ],
    targets: [
        .target(
            name: "SaifuCore",
            path: "Sources/SaifuCore"
        ),
        .testTarget(
            name: "SaifuCoreTests",
            dependencies: ["SaifuCore"],
            path: "Tests/SaifuCoreTests"
        )
    ]
)
